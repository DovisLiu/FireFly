package com.firefly.tv.utils;

import android.os.Handler;
import android.os.Looper;

import com.firefly.tv.bean.DetailLog;
import com.firefly.tv.setting.Setting;
import com.github.catvod.utils.Prefers;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.OkHttpClient;

/**
 * 2.2.0-B1（SRS §5.1）：TV 详情页横版背景发现器 —— TMDB/豆瓣双源级联的调度、缓存与代际管理。
 * <p>
 * 纪律（SRS §0）：CatTV 为 AGPL-3.0，本类只借机制与参数、逐行 Java 自行实现，不含其 Kotlin 源码。
 * <p>
 * 关键口径：
 * · 模式唯一决定顺序：tmdb→[tmdb,douban]、douban→[douban,tmdb]、off→[]（整条外部链不执行）；
 * · 发现层独立 OkHttpClient（connect 1000ms／read 1500ms，不挂 catvod 拦截器）；图片不走本 client（Glide 层不改）；
 * · API 总预算 3000ms、TMDB 单源 ≤1800ms、豆瓣 ≤800ms；图片 4s watchdog 在 DetailActivity 侧；
 * · 正缓存 {@code backdrop_cache_*}（TTL 180 天，过期以 stale 返回）、负缓存 {@code backdrop_neg_*}（7 天）；
 *   键＝md5(normalize(name))（R89·R4-① 年份归一：year 只做检索排序不入键；旧 |year 双键分叉＝污染源，
 *   改键天然失效历史负缓存＝规格授权重查路径），不含模式/层号/尺寸；含 sa_ct 的签名 URL 禁止入缓存；
 * · 配置变更 {@link #notifyConfigChanged()}：epoch++、清内存 LRU／负缓存／inflight、重置 429 退避，正缓存保留；
 * · 每层尝试的日志（SRS §7，pass2 修复2）：{@code state=hit} **只由 DetailActivity 在 Glide 合格应用后打**
 *   （cache 层 ms=0、发现层 ms=图片段耗时），API 阶段只留 {@code miss}／{@code error}／{@code timeout}；
 *   图片失败/超时由 {@link #onImageFailed} 补一行 {@code state=timeout}；层跳过（无 Key／429 退避）不打 error；
 *   终态全失败再补一行 {@code src=none state=miss|timeout}。
 * · pass2（A 补修令 1-8）：会话锁只包状态读写，网络与 permits 等待全部移出 {@code synchronized}（阻塞4）；
 *   每请求带剩余预算 callTimeout 且 find 内每请求前查剩余（阻塞3）；新 waiter 并入 pendingImage 会话时
 *   回放当前层候选（阻塞5）；10s 守卫按「层号＋pendingSince」自校验，误层守卫触发即 no-op（阻塞7）。
 */
public final class BackdropDiscovery {

    public static final String SRC_CACHE = "cache";
    public static final String SRC_TMDB = "tmdb";
    public static final String SRC_DOUBAN = "douban";
    public static final String SRC_NONE = "none";
    public static final String MODE_OFF = "off";
    public static final String MODE_TMDB = "tmdb";
    public static final String MODE_DOUBAN = "douban";
    public static final String SIZE_TV = "w1280";
    public static final String SIZE_PHONE = "w780";

    private static final long TOTAL_BUDGET_MS = 3000L;
    private static final long TMDB_BUDGET_MS = 1800L;
    private static final long DOUBAN_BUDGET_MS = 800L;
    private static final long POS_TTL_MS = 180L * 24 * 60 * 60 * 1000;
    private static final long NEG_TTL_MS = 7L * 24 * 60 * 60 * 1000;
    private static final long TMDB_BACKOFF_MS = 60_000L;
    // R37 / 问题②之一 → R37b（C round36 实测校准）：补查＝search/multi＋images 两段 HTTP，真机当前 TMDB
    // 实测延迟 ≈2.1s（用户两片＋C 三次均 1200ms timeout，host=none len=0＝卡在发现链、没进图片下载）；
    // 1800ms 仍不够 ⇒ 网络预算提到 **3000ms**（独立 EXECUTOR_LOGO 异步、不阻塞页面与背景链）；显示闸另在 DetailActivity。
    private static final long LOGO_BUDGET_MS = 3000L;
    // R39-A3（TV 计划 §2.1.1 口径）：元数据链独立预算＝总 3000ms（发现段复用 TMDB 层 1800ms 口径），
    // 独立单线程 EXECUTOR_META——不排背景/Logo 队列，不与背景链互抢 permits（元数据＝详情弹窗与元信息行的数据源）。
    private static final long META_BUDGET_MS = 3000L;
    private static final long PERSON_BUDGET_MS = 1800L;
    // R43-A5（TV 计划 beta3）：豆瓣评分链——suggest 定位＋rexxar 详情两段 HTTP，独立预算 1800ms、
    // 独立单线程 EXECUTOR_RATING（不抢背景/meta/人物队列）；模式解耦＝tmdb/douban 都取，仅 off 不取。
    private static final long DOUBAN_RATING_BUDGET_MS = 1800L;
    // 图片层兜底：Activity 侧代际丢弃时不会回调 onImageFailed；10s 后由会话自行终结，不留僵尸 inflight
    private static final long SESSION_GUARD_MS = 10_000L;
    private static final int LRU_MAX = 500;
    private static final String PREFIX_POS = "backdrop_cache_";
    // R39-A3：人物简介独立小缓存（点演员才拉，不塞进正条目——同一影片 cast 多人、按 person id 复用）
    private static final String PREFIX_PERSON = "backdrop_person_";

    /** round28（AV5）：logo 择优规则版本（bestLogo 地区秩＝2）。缓存内 logo 只在同版本时采信。 */
    // R31 追加：2→3＝logo URL /w500→/original 换代——旧缓存旧 URL 条目视 logo 空，
    // 重进自动走 logo-only 补查链取 /original（url/src/ts 照常），无需清缓存。
    static final int LOGO_RULE_VERSION = 3;
    private static final String PREFIX_NEG = "backdrop_neg_";
    // R47（TV 3.0.0-beta5 首页轮播）：轻量 name 索引——轮播取 History/Keep 数据无 year，按「归一化片名的
    // md5 → cacheKey」映射命中详情页已写的正条目；只落哈希，**片名不落盘**（同 Key 纪律）。写点＝各 put* 入口，
    // 删点＝removeCache/clearPrefersCache；notifyConfigChanged 保正缓存⇒索引同留。
    private static final String PREFIX_NAME = "backdrop_name_";

    public interface Callback {
        /**
         * rev3（新 SRS §1.2）：TMDB 命中同带 logoUrl（可 null）；豆瓣/cache 层 logo 恒 null。
         * R39-A3（TV 计划 §2.1）：TMDB 命中再带「身份三元组」id/type/posterPath（豆瓣层与无命中＝0/""/null），
         * 由 Activity 随背景写缓存一并落入同一正条目（tmdb_id/tmdb_type/poster），元数据链不再重复检索。
         */
        void onHit(int token, String url, String src, String logo, int id, String type, String posterPath);

        void onMiss(int token);
    }

    /** B2 logo-only 补查回调（新 SRS §1.2：缓存命中但 logo 为空时允许一次，失败/超时保持文字）。 */
    public interface LogoCallback {
        void onLogo(String logoUrl);
    }

    /** R39-A3：元数据补查回调。state＝hit|miss|timeout|error|skip（skip＝退避中/无可用 Key，未发起）；
     *  非 hit 时 metaJson＝null。回调在 main 线程。 */
    public interface MetaCallback {
        void onMeta(String metaJson, int id, String type, String posterPath, String state);
    }

    /** R43-A5（TV 计划 beta3）：豆瓣评分回调（0＝未取到/≤0 过滤/失败——调用侧不显示该段、不伪造）。 */
    public interface RatingCallback {
        void onRating(double rating);
    }

    /** R39-A3：人物简介回调（空串＝无 biography；null＝失败/超时）。 */
    public interface PersonCallback {
        void onPerson(String biography);
    }

    public static final class Result {
        public final String url;
        public final String src;
        public final long ts;
        public final boolean stale;
        public final String logo;   // rev3 新增：旧条目无 logo 字段则为空（向后兼容）
        // R39-A3：同条目扩展字段（旧条目缺省＝0/""，读侧不崩；meta 版本不符＝视空一次性补查）
        public final int tmdbId;
        public final String tmdbType;
        public final String poster;       // TMDB poster_path（"/xxx.jpg"），图片本体走 Glide 磁盘缓存
        public final String meta;         // 裁剪后元数据 JSON 串（§三字段表）；空＝缺失
        public final long metaTs;
        public final boolean metaStale;   // meta_ts 超 180 天（stale-while-revalidate：先渲染后静默刷新）
        // R43-A5（TV 计划 beta3，刘先生「豆瓣评分写入元数据项」）：豆瓣实时评分入同一条目
        // （rexxar 详情 rating.value；0＝未取到/≤0 过滤；TTL 180 天、缓存优先、迟到写回、RMW 在 ENTRY_LOCK 内）。
        public final double dbRating;
        public final long dbTs;
        public final boolean dbStale;
        // R97（手测3）：横版背景 16:9 证实标记＝写入侧以**解码真实像素** |iw/ih−16/9|≤0.05 判定
        //（源侧元数据可缺可假，解码尺寸才是终态）。旧条目缺字段＝false（未证实），详情侧触发一次
        // 绕缓存有界重取；后续任何一次带尺寸的 put 都会刷新本标记。
        public final boolean wide169;

        Result(String url, String src, long ts, boolean stale, String logo,
               int tmdbId, String tmdbType, String poster, String meta, long metaTs, boolean metaStale,
               double dbRating, long dbTs, boolean dbStale, boolean wide169) {
            this.url = url;
            this.src = src;
            this.ts = ts;
            this.stale = stale;
            this.logo = logo == null ? "" : logo;
            this.tmdbId = tmdbId;
            this.tmdbType = tmdbType == null ? "" : tmdbType;
            this.poster = poster == null ? "" : poster;
            this.meta = meta == null ? "" : meta;
            this.metaTs = metaTs;
            this.metaStale = metaStale;
            this.dbRating = dbRating;
            this.dbTs = dbTs;
            this.dbStale = dbStale;
            this.wide169 = wide169;
        }
    }

    private static final class Waiter {
        final int token;
        final int bindGen;
        final Callback cb;

        Waiter(int token, int bindGen, Callback cb) {
            this.token = token;
            this.bindGen = bindGen;
            this.cb = cb;
        }
    }

    /**
     * 一次发现会话：同键 inflight 合并；跨层复用同一会话；layer＝当前层，ENDED 后为 -1 且不再推进。
     * pass2（A 阻塞4）：{@code running}＝某 worker 正在锁外做网络；会话锁只保护状态字段，
     * 主线程的 {@code terminate}/{@code put}/{@code clearPrefersCache} 只短暂进锁，不再被网络阻塞。
     */
    private static final class Session {
        static final int ENDED = -1;
        final String key;
        final String name;
        final String year;
        final String size;
        final int epoch;
        final long startMs;
        final long deadlineTotal;
        final List<String> sources;
        final List<Waiter> waiters = new CopyOnWriteArrayList<>();
        int layer = -2;          // -2＝尚未开始；0..n＝当前层；ENDED(-1)＝终结。-2→-1 的过渡只存在于选层锁段内，不外泄
        // R89（β24·R4-②）：负缓存污染闸——只有「每个到达层都被真实执行且明确无结果」才允许写 7 天负缓存；
        // 任何层被跳过（TMDB 退避/无 Key）、error、超时 ⇒ 置 false＝本会话失败属瞬时，不永久化。判据收紧非放宽。
        boolean cleanMiss = true;
        boolean running;         // pass2：worker 正持本会话在锁外发请求
        boolean pendingImage;    // 已交出当前层候选，等图片结果（成功/失败）
        long pendingSince;
        String pendingUrl;       // pass2 修复5：当前层已命中候选（新 waiter 并入时回放）
        String pendingSrc;
        String pendingLogo;      // rev3（新 SRS §1.2）：TMDB 命中同带的透明标题 Logo（可 null）
        // R39-A3：TMDB 命中身份三元组随候选一起回放（豆瓣层＝0/""/null）
        int pendingId;
        String pendingType = "";
        String pendingPoster;
        Runnable guard;          // pass2 修复7：本层 10s 守卫（按 layer＋pendingSince 自校验）

        Session(String key, String name, String year, String size, int epoch) {
            this.key = key;
            this.name = name;
            this.year = year;
            this.size = size;
            this.epoch = epoch;
            this.startMs = System.currentTimeMillis();
            this.deadlineTotal = startMs + TOTAL_BUDGET_MS;
            this.sources = sourcesForMode(Setting.getBackdropMode());
        }

        synchronized void terminate() {
            layer = ENDED;
            pendingImage = false;
            pendingUrl = null;
            pendingSrc = null;
            pendingLogo = null;
            pendingId = 0;
            pendingType = "";
            pendingPoster = null;
        }
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .connectTimeout(1000, TimeUnit.MILLISECONDS)
            .readTimeout(1500, TimeUnit.MILLISECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build();
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    // C-r24-2（round25 顺手修）：logo-only 补查独立单线程——不再排在背景发现队列后面（背景链 3s 预算期间 logo 可即时出）
    private static final ExecutorService EXECUTOR_LOGO = Executors.newSingleThreadExecutor();
    // R39-A3：元数据链与人物简介各自独立单线程（不与背景/Logo 队列互抢，切演员卡即时响应）
    private static final ExecutorService EXECUTOR_META = Executors.newSingleThreadExecutor();
    private static final ExecutorService EXECUTOR_PERSON = Executors.newSingleThreadExecutor();
    // R43-A5：豆瓣评分独立单线程（豆瓣 WAF 慢失败不拖 TMDB 元数据链）
    private static final ExecutorService EXECUTOR_RATING = Executors.newSingleThreadExecutor();
    // R39-A3：切 Key 前剩余预算闸（与 TmdbBackdrop.find 同值口径）
    private static final long RETRY_MIN_REMAIN_MS = 500L;
    private static final Semaphore PERMITS = new Semaphore(2);
    private static final AtomicInteger TOKEN = new AtomicInteger();
    private static final AtomicInteger EPOCH = new AtomicInteger();
    private static final Map<String, Result> LRU = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Result> eldest) {
            return size() > LRU_MAX;
        }
    };
    private static final Map<String, Session> SESSIONS = new ConcurrentHashMap<>();
    // R41-D1（C round40 FAIL＝AV5 meta 写回被并发背景写回覆盖丢字段）：put/putMeta/putLogo/dropUrl/removeCache/
    // clear/notifyConfigChanged 都是「读磁盘现值→逐字段合并→写 Prefers→更新 LRU」，此前各方法独立读写、
    // 无同键互斥⇒并发丢更新（A 快照无 meta→B 写入 meta→A 回写把 meta 覆盖没）。现所有条目写路径共用本锁
    // 成**单一原子段**（写频低，全局锁即可；锁内不再有网络/等待，会话 terminate 一律在锁外，锁序恒为 ENTRY→LRU/会话锁）。
    // 读侧（cached 等）不需本锁：Prefers.put=apply()，内存面同进程立即可见；LRU 读写仍由 synchronized(LRU) 保护。
    private static final Object ENTRY_LOCK = new Object();
    private static final Map<Integer, Session> BY_TOKEN = new ConcurrentHashMap<>();
    private static volatile long tmdbBackoffUntil;

    private BackdropDiscovery() {
    }

    /** 发现层共享 client（图片层不使用）。BackdropDialog 的别名拉取/测试也复用这里，保持无 catvod 拦截器。 */
    public static OkHttpClient http() {
        return CLIENT;
    }

    public static int epoch() {
        return EPOCH.get();
    }

    public static List<String> sourcesForMode(String mode) {
        List<String> list = new ArrayList<>();
        if (MODE_TMDB.equals(mode)) {
            list.add(SRC_TMDB);
            list.add(SRC_DOUBAN);
        } else if (MODE_DOUBAN.equals(mode)) {
            list.add(SRC_DOUBAN);
            list.add(SRC_TMDB);
        }
        return list;
    }

    // ── 缓存（正/负） ──────────────────────────────────────────────────────

    public static String cacheKey(String name, String year) {
        // R89（β24·R4-①）：**查询键年份归一**——TMDB/豆瓣检索本身不吃年份（year 只做本地候选排序），
        // 而带年键造成同片双键分叉（C round87 实证：优汐旧条目 key=name| 落 7 天负缓存永不重试、
        // 厂长新条目 key=name|2026 独立命中）。缓存/负缓存统一按**归一化片名**单键；year 参数保留
        // 签名（检索侧继续透传做排序），改键同时天然失效历史被污染的负缓存＝规格授权的重查路径。
        // 判据修订非放宽：同名翻拍共享一条缓存条目属罕见且后写覆盖前写＝行为可解释。
        return md5(TmdbBackdrop.normalizeForMatch(name == null ? "" : name));
    }

    /** 未过期与已过期都返回（stale 标记）；无缓存返回 null。R39-A3：同条目读出 meta/poster/身份字段。 */
    public static Result cached(String name, String year) {
        return cachedByKey(cacheKey(name, year));
    }

    /** R47：按片名走轻量索引读取（无 year 场景＝首页轮播）；索引缺/指向已删条目＝null。 */
    public static Result cachedByName(String name) {
        if (name == null || name.trim().isEmpty()) return null;
        String key = Prefers.getString(nameIndexKey(name), "");
        return key == null || key.isEmpty() ? null : cachedByKey(key);
    }

    /** R47：索引键＝md5(trim+小写 归一化片名)——与 cacheKey 同族哈希口径，不打片名明文。 */
    private static String nameIndexKey(String name) {
        return PREFIX_NAME + md5(name.trim().toLowerCase(java.util.Locale.ROOT));
    }

    private static void indexName(String name, String key) {
        if (name == null || name.trim().isEmpty()) return;
        Prefers.put(nameIndexKey(name), key);
    }

    private static Result cachedByKey(String key) {
        Result stored = null;
        synchronized (LRU) {
            stored = LRU.get(key);
        }
        if (stored == null) {
            String json = Prefers.getString(PREFIX_POS + key, "");
            if (json == null || json.isEmpty()) return null;
            try {
                JSONObject obj = new JSONObject(json);
                String url = obj.optString("url");
                if (isSigned(url)) return null;
                // R39-A3：url 允许为空——「只有元数据、背景未命中」的壳条目合法（bind 侧按 url.isEmpty 分流）。
                // round28：logo 仅在 logo_v==当前规则版本时采信；旧版本/缺字段＝空串（向后兼容），
                // 由 bind 的「缓存命中无 logo→补查」链重取（AV5 旧繁体 logo 自动失效换新）。
                String cachedLogo = obj.optInt("logo_v", 0) == LOGO_RULE_VERSION ? obj.optString("logo", "") : "";
                // R39-A3：meta 同理按 meta_v 采信（版本不符/缺字段＝视空 → 一次性补查）；poster 按 poster_v。
                boolean hasMeta = obj.optInt("meta_v", 0) == TmdbMeta.META_RULE_VERSION;
                String metaJson = hasMeta ? obj.optString("meta", "") : "";
                long metaTs = obj.optLong("meta_ts", 0L);
                boolean metaStale = !metaJson.isEmpty() && System.currentTimeMillis() - metaTs > POS_TTL_MS;
                String poster = obj.optInt("poster_v", 0) == TmdbMeta.POSTER_RULE_VERSION ? obj.optString("poster", "") : "";
                // R43-A5：豆瓣评分同条目读取（0＝无；douban_ts 超 180 天＝dbStale，先渲染后静默刷新）
                double dbRating = obj.optDouble("douban_rating", 0d);
                long dbTs = obj.optLong("douban_ts", 0L);
                boolean dbStale = dbRating > 0 && System.currentTimeMillis() - dbTs > POS_TTL_MS;
                stored = new Result(url, obj.optString("src", SRC_NONE), obj.optLong("ts"), false,
                        cachedLogo, obj.optInt("tmdb_id", 0), obj.optString("tmdb_type", ""),
                        poster, metaJson, metaTs, metaStale, dbRating, dbTs, dbStale,
                        obj.optInt("w169", 0) == 1);   // R97：缺字段＝false＝未证实
                Result old = stored;
                synchronized (LRU) {
                    LRU.put(key, old);
                }
            } catch (Exception e) {
                return null;
            }
        }
        boolean stale = System.currentTimeMillis() - stored.ts > POS_TTL_MS;
        return stale || stored.metaStale || stored.dbStale ? new Result(stored.url, stored.src, stored.ts, stale,
                stored.logo, stored.tmdbId, stored.tmdbType, stored.poster, stored.meta,
                stored.metaTs, stored.metaStale, stored.dbRating, stored.dbTs, stored.dbStale,
                stored.wide169) : stored;
    }

    /** 正缓存写入（仅非签名 URL，SRS §5.1）；同时终结同键在途会话（图已成功，无需再推层）。rev3 值扩展 logo 字段。 */
    public static void put(String name, String year, String url, String src, String logo) {
        put(name, year, url, src, logo, 0, null, null, 0, 0);
    }

    /**
     * R39-A3（TV 计划 §三.2）：正缓存统一为**读改写**——同一 key 只存一份 JSON，写背景时
     * **保留既有的 meta/meta_v/meta_ts/tmdb_id/tmdb_type/poster 字段**（旧实现整对象重建会把已取回的
     * 元数据覆盖没）；传入非空身份（TMDB 发现的 id/type/poster_path）才写对应字段，空值不覆盖已有字段。
     */
    public static void put(String name, String year, String url, String src, String logo,
                           int tmdbId, String tmdbType, String posterPath) {
        put(name, year, url, src, logo, tmdbId, tmdbType, posterPath, 0, 0);
    }

    /**
     * R97（手测3）：背景写回扩**解码尺寸**入参（iw/ih＝Glide 解码真实像素，0＝未知）——16:9 证实标记
     * 由此判定并持久化（w169/iw/ih 随条目读改写）；尺寸未知＝沿用既有 w169 不反证。其余语义与原 8 参逐字一致。
     */
    public static void put(String name, String year, String url, String src, String logo,
                           int tmdbId, String tmdbType, String posterPath, int iw, int ih) {
        if (url == null || url.isEmpty() || isSigned(url)) return;
        String key = cacheKey(name, year);
        indexName(name, key);   // R47：背景正条目登记 name 索引
        long ts = System.currentTimeMillis();
        // R37 / 问题②之二：logo 传空**不再把旧条目已有 logo 覆盖没**（读改写：先磁盘后内存）；
        // 旧 logo 的 logo_v 若已不匹配，读侧本就视空走补查，保留无脏显风险。
        // R41-D1：读盘→合并→写盘→LRU 更新并入 ENTRY_LOCK 原子段（终结会话在锁外，锁序不变）。
        synchronized (ENTRY_LOCK) {
            String effLogo = logo;
            JSONObject obj = new JSONObject();
            String prevJson = Prefers.getString(PREFIX_POS + key, "");
            try {
                JSONObject prev = new JSONObject(prevJson == null || prevJson.isEmpty() ? "{}" : prevJson);
                if (effLogo == null || effLogo.isEmpty()) {
                    String prevLogo = prev.optString("logo", "");
                    if (prevLogo.isEmpty()) {
                        Result mem;
                        synchronized (LRU) {
                            mem = LRU.get(key);
                        }
                        if (mem != null && mem.logo != null && !mem.logo.isEmpty()) effLogo = mem.logo;
                    } else {
                        effLogo = prevLogo;
                    }
                }
                // R39-A3：既有元数据面字段**逐字搬移**（磁盘为准；内存条目仅补 logo 的旧路径已覆盖）
                copyIfPresent(prev, obj, "meta");
                copyIfPresent(prev, obj, "meta_v");
                copyIfPresent(prev, obj, "meta_ts");
                copyIfPresent(prev, obj, "tmdb_id");
                copyIfPresent(prev, obj, "tmdb_type");
                copyIfPresent(prev, obj, "poster");
                copyIfPresent(prev, obj, "poster_v");
                copyIfPresent(prev, obj, "douban_rating");   // R43-A5：豆瓣评分面同样不随背景写丢
                copyIfPresent(prev, obj, "douban_ts");
                copyIfPresent(prev, obj, "w169");            // R97：16:9 证实面随读改写携带
                copyIfPresent(prev, obj, "iw");
                copyIfPresent(prev, obj, "ih");
            } catch (Exception ignored) {
            }
            // R97：16:9 判定＝解码像素优先；尺寸未知＝沿用 carried w169（不反证）
            boolean w169 = iw > 0 && ih > 0
                    ? Math.abs(iw / (double) ih - 16.0 / 9.0) <= 0.05
                    : obj.optInt("w169", 0) == 1;
            Result r = new Result(url, src, ts, false, effLogo,
                    tmdbId > 0 ? tmdbId : obj.optInt("tmdb_id", 0),
                    tmdbType != null && !tmdbType.isEmpty() ? tmdbType : obj.optString("tmdb_type", ""),
                    posterPath != null && !posterPath.isEmpty() ? posterPath : obj.optString("poster", ""),
                    obj.optString("meta", ""), obj.optLong("meta_ts", 0L),
                    obj.optLong("meta_ts", 0L) > 0 && ts - obj.optLong("meta_ts", 0L) > POS_TTL_MS,
                    obj.optDouble("douban_rating", 0d), obj.optLong("douban_ts", 0L),
                    obj.optDouble("douban_rating", 0d) > 0 && obj.optLong("douban_ts", 0L) > 0
                            && ts - obj.optLong("douban_ts", 0L) > POS_TTL_MS,
                    w169);
            synchronized (LRU) {
                LRU.put(key, r);
            }
            try {
                obj.put("url", url);
                obj.put("src", src);
                obj.put("ts", ts);
                // round28（AV5 定案）：logo 择优规则版本化——**地区秩修复后规则＝2**。旧条目
                // （无 logo_v 或非当前值）读侧视 logo 为空 ⇒ 走「缓存无 logo→logo-only 补查」既有链自动换新；
                // backdrop url 照常复用。重置缓存仍整条清。
                if (effLogo != null && !effLogo.isEmpty()) {
                    obj.put("logo", effLogo);
                    obj.put("logo_v", LOGO_RULE_VERSION);
                }
                if (tmdbId > 0) obj.put("tmdb_id", tmdbId);
                if (tmdbType != null && !tmdbType.isEmpty()) obj.put("tmdb_type", tmdbType);
                if (posterPath != null && !posterPath.isEmpty()) {
                    obj.put("poster", posterPath);
                    obj.put("poster_v", TmdbMeta.POSTER_RULE_VERSION);
                }
                // R97（手测③）：16:9 证实面随写盘落字段（同 JSONException 收纳段＝判定 w169 已在锁内算好，
                // 此处只写不判；尺寸未知仍写 carried 值＝归一 0/1，读侧语义不变）。
                if (iw > 0 && ih > 0) {
                    obj.put("iw", iw);
                    obj.put("ih", ih);
                }
                obj.put("w169", w169 ? 1 : 0);
                Prefers.put(PREFIX_POS + key, obj.toString());
            } catch (Exception e) {
                // 落盘失败不影响内存命中
            }
        }
        Session s = SESSIONS.get(key);
        if (s != null) terminate(s, false);
    }

    private static void copyIfPresent(JSONObject from, JSONObject to, String field) {
        Object v = from.opt(field);
        if (v != null && to != null) {
            try {
                to.put(field, v);
            } catch (Exception ignored) {
            }
        }
    }

    /**
     * R39-A3（TV 计划 §2.1.4 缓存优先）：元数据链回写正条目——只动 tmdb_id/tmdb_type/poster(带版本)/
     * meta/meta_v/meta_ts，url/src/ts/logo **逐字保留**；无任何既有条目时**允许建壳**（url 空，
     * 下次 bind 读侧按 url.isEmpty 分流＝背景链照走、元数据直出）。空串参数不覆盖已有字段。
     * 与 putLogo 同纪律：写回与显示解耦，**迟到也写**（调用侧在代际守卫之前）。
     */
    public static void putMeta(String name, String year, int tmdbId, String tmdbType,
                               String posterPath, String metaJson) {
        if (metaJson == null || metaJson.isEmpty()) return;
        String key = cacheKey(name, year);
        indexName(name, key);   // R47
        // R41-D1（C round40 D1）：与 put/putLogo 同一 ENTRY_LOCK 原子段——并发背景写回不再把 meta 覆盖没。
        synchronized (ENTRY_LOCK) {
            Result mem;
            synchronized (LRU) {
                mem = LRU.get(key);
            }
            JSONObject obj;
            try {
                String json = Prefers.getString(PREFIX_POS + key, "");
                obj = new JSONObject(json == null || json.isEmpty() ? "{}" : json);
                if (mem != null) {   // 内存有、磁盘缺（旧 put 落盘失败路径）：先补基础面
                    if (obj.optString("url", "").isEmpty() && !mem.url.isEmpty() && !isSigned(mem.url)) {
                        obj.put("url", mem.url);
                        obj.put("src", mem.src);
                        obj.put("ts", mem.ts);
                    }
                    if (obj.optInt("logo_v", 0) != LOGO_RULE_VERSION && !mem.logo.isEmpty()) {
                        obj.put("logo", mem.logo);
                        obj.put("logo_v", LOGO_RULE_VERSION);
                    }
                    if (obj.optDouble("douban_rating", 0d) <= 0 && mem.dbRating > 0) {   // R43-A5
                        obj.put("douban_rating", mem.dbRating);
                        obj.put("douban_ts", mem.dbTs);
                    }
                }
                if (tmdbId > 0) obj.put("tmdb_id", tmdbId);
                if (tmdbType != null && !tmdbType.isEmpty()) obj.put("tmdb_type", tmdbType);
                if (posterPath != null && !posterPath.isEmpty()) {
                    obj.put("poster", posterPath);
                    obj.put("poster_v", TmdbMeta.POSTER_RULE_VERSION);
                }
                obj.put("meta", new JSONObject(metaJson));   // 以 JSON 对象入库（读回 optString 时 toString）
                obj.put("meta_v", TmdbMeta.META_RULE_VERSION);
                obj.put("meta_ts", System.currentTimeMillis());
                Prefers.put(PREFIX_POS + key, obj.toString());
            } catch (Exception ignored) {
                return;   // 回写失败＝下次进入照补查，不影响本次显示
            }
            try {
                Result r = new Result(obj.optString("url"), obj.optString("src", SRC_NONE),
                        obj.optLong("ts"), false,
                        obj.optInt("logo_v", 0) == LOGO_RULE_VERSION ? obj.optString("logo", "") : "",
                        obj.optInt("tmdb_id", 0), obj.optString("tmdb_type", ""),
                        obj.optInt("poster_v", 0) == TmdbMeta.POSTER_RULE_VERSION ? obj.optString("poster", "") : "",
                        obj.optJSONObject("meta") == null ? "" : obj.optJSONObject("meta").toString(),
                        obj.optLong("meta_ts"), false,
                        obj.optDouble("douban_rating", 0d), obj.optLong("douban_ts", 0L), false,
                        obj.optInt("w169", 0) == 1);
                synchronized (LRU) {
                    LRU.put(key, r);
                }
            } catch (Exception ignored) {
            }
        }
    }

    /**
     * R43-A5（TV 计划 beta3）：豆瓣评分回写正条目——只动 douban_rating/douban_ts，其余字段**逐字保留**
     * （读改写在 ENTRY_LOCK 内，同 R41-D1 纪律）；无既有条目＝可建壳。与 meta/logo 同「迟到也写」。
     */
    public static void putDoubanRating(String name, String year, double rating) {
        if (rating <= 0) return;
        String key = cacheKey(name, year);
        indexName(name, key);   // R47
        synchronized (ENTRY_LOCK) {
            Result mem;
            synchronized (LRU) {
                mem = LRU.get(key);
            }
            JSONObject obj;
            try {
                String json = Prefers.getString(PREFIX_POS + key, "");
                obj = new JSONObject(json == null || json.isEmpty() ? "{}" : json);
                if (mem != null) {   // 内存有、磁盘缺：补基础面＋元数据面（与 putMeta 同款回填）
                    if (obj.optString("url", "").isEmpty() && !mem.url.isEmpty() && !isSigned(mem.url)) {
                        obj.put("url", mem.url);
                        obj.put("src", mem.src);
                        obj.put("ts", mem.ts);
                    }
                    if (obj.optInt("logo_v", 0) != LOGO_RULE_VERSION && !mem.logo.isEmpty()) {
                        obj.put("logo", mem.logo);
                        obj.put("logo_v", LOGO_RULE_VERSION);
                    }
                    if (obj.optString("meta", "").isEmpty() && !mem.meta.isEmpty()) {
                        obj.put("meta", new JSONObject(mem.meta));
                        obj.put("meta_v", TmdbMeta.META_RULE_VERSION);
                        obj.put("meta_ts", mem.metaTs);
                    }
                    if (!obj.has("tmdb_id") && mem.tmdbId > 0) obj.put("tmdb_id", mem.tmdbId);
                    if (!obj.has("tmdb_type") && !mem.tmdbType.isEmpty()) obj.put("tmdb_type", mem.tmdbType);
                    if (obj.optString("poster", "").isEmpty() && !mem.poster.isEmpty()) {
                        obj.put("poster", mem.poster);
                        obj.put("poster_v", TmdbMeta.POSTER_RULE_VERSION);
                    }
                }
                obj.put("douban_rating", Math.round(rating * 10) / 10.0);
                obj.put("douban_ts", System.currentTimeMillis());
                Prefers.put(PREFIX_POS + key, obj.toString());
            } catch (Exception ignored) {
                return;   // 回写失败＝下次进入照补查，不影响本次显示
            }
            try {
                Result r = new Result(obj.optString("url"), obj.optString("src", SRC_NONE),
                        obj.optLong("ts"), false,
                        obj.optInt("logo_v", 0) == LOGO_RULE_VERSION ? obj.optString("logo", "") : "",
                        obj.optInt("tmdb_id", 0), obj.optString("tmdb_type", ""),
                        obj.optInt("poster_v", 0) == TmdbMeta.POSTER_RULE_VERSION ? obj.optString("poster", "") : "",
                        obj.optJSONObject("meta") == null ? "" : obj.optJSONObject("meta").toString(),
                        obj.optLong("meta_ts"), false,
                        obj.optDouble("douban_rating", 0d), obj.optLong("douban_ts", 0L), false,
                        obj.optInt("w169", 0) == 1);
                synchronized (LRU) {
                    LRU.put(key, r);
                }
            } catch (Exception ignored) {
            }
        }
    }

    /**
     * R39-A3（TV 计划 §2.1.1）：元数据补查（缓存缺失/版本不符时一次性）。独立单线程＋3000ms 总预算：
     * 条目已有 tmdb_id/type＝直接 {@code /3/{type}/{id}}；否则先走一次共享发现检索（复用 TmdbBackdrop.find，
     * 同 Key 池/同 ≥500ms 切换闸/不二试）拿身份再取详情。**回调在 main 线程**；metaJson 可 null（miss/timeout），
     * 失败不写负缓存（元数据＝增强项，不进背景负缓存语义）。
     */
    public static void fetchMeta(String name, String year, int knownId, String knownType, MetaCallback cb) {
        EXECUTOR_META.submit(() -> {
            String meta = null;
            int id = knownId;
            String type = knownType == null ? "" : knownType;
            String poster = null;
            String state = "miss";
            long deadline = System.currentTimeMillis() + META_BUDGET_MS;
            try {
                if (System.currentTimeMillis() < tmdbBackoffUntil || TmdbKeyPool.candidates().isEmpty()) {
                    // 全局退避/无可用 Key＝不发起（计划 §2.1.4：TMDB 不可用逐字段回落现有源）
                    state = "skip";
                } else {
                    if (id <= 0 || (!"movie".equals(type) && !"tv".equals(type))) {
                        long findDeadline = Math.min(System.currentTimeMillis() + TMDB_BUDGET_MS, deadline);
                        TmdbBackdrop.Found f = TmdbBackdrop.find(CLIENT, name, year, null, findDeadline);
                        if (f != null && f.tmdbId > 0) {
                            id = f.tmdbId;
                            type = f.tmdbType;
                            poster = f.posterPath;
                        }
                    }
                    if (id <= 0) {
                        state = "miss";   // 检索无命中身份＝无从取详情（不是错误，不重试）
                    } else if (System.currentTimeMillis() + RETRY_MIN_REMAIN_MS >= deadline) {
                        state = "timeout";   // 发现段已吃光预算＝不再发起详情请求
                    } else {
                        meta = TmdbMeta.fetchDetail(CLIENT, type, id, deadline);
                        state = meta == null || meta.isEmpty() ? "miss" : "hit";
                    }
                }
            } catch (java.io.InterruptedIOException e) {
                // 预算耗尽/permit 超时＝timeout；其余 IO＝error（meta 是增强项，调用侧一律回落现有源）
                state = "timeout";
                meta = null;
            } catch (TmdbBackdrop.HttpStatusException e) {
                state = "error";
                meta = null;
            } catch (Exception e) {
                state = e instanceof java.net.SocketTimeoutException ? "timeout" : "error";
                meta = null;
            }
            final String m = "hit".equals(state) ? meta : null;
            final int mid = id;
            final String mt = type;
            final String mp = poster;
            final String ms = state;
            MAIN.post(() -> cb.onMeta(m, mid, mt, mp, ms));
        });
    }

    /**
     * R39-A3（计划 §2.1.3 点演员）：人物简介——磁盘缓存 180 天（{@code backdrop_person_<id>}），
     * 命中即回（main 线程）；未命中走同 Key 池/1800ms 预算取 biography 并回写。失败回 null（仅保留姓名/角色）。
     */
    public static void fetchPerson(int personId, PersonCallback cb) {
        if (personId <= 0) {
            MAIN.post(() -> cb.onPerson(null));
            return;
        }
        try {
            String json = Prefers.getString(PREFIX_PERSON + personId, "");
            if (json != null && !json.isEmpty()) {
                JSONObject obj = new JSONObject(json);
                if (System.currentTimeMillis() - obj.optLong("ts") < POS_TTL_MS) {
                    final String bio = obj.optString("bio", "");
                    MAIN.post(() -> cb.onPerson(bio));
                    return;
                }
            }
        } catch (Exception ignored) {
        }
        EXECUTOR_PERSON.submit(() -> {
            String bio = null;
            try {
                bio = TmdbMeta.fetchPersonBio(CLIENT, personId,
                        System.currentTimeMillis() + PERSON_BUDGET_MS);
                if (bio != null) {
                    JSONObject obj = new JSONObject();
                    obj.put("bio", bio);
                    obj.put("ts", System.currentTimeMillis());
                    Prefers.put(PREFIX_PERSON + personId, obj.toString());
                }
            } catch (Exception ignored) {
                bio = null;
            }
            final String b = bio;
            MAIN.post(() -> cb.onPerson(b));
        });
    }

    /**
     * R43-A5（TV 计划 beta3）：豆瓣评分补查——{@link DoubanBackdrop#fetchRating}（suggest 定位＋rexxar 详情
     * rating.value，≤0 过滤）。独立单线程＋1800ms 预算；**回调 main 线程**，失败/超时＝0（静默、不写负缓存、
     * 不伪造）。日志只报 state/ms（{@code meta douban state=}），不打片名/URL/Key。
     */
    /**
     * R93（手测⑦）：评分是否已有缓存面（只读判缺，不发网）＝豆瓣 dbRating>0 或 meta.rating>0。
     * RatingWatch 停顿扫描用它决定补查项；scoreText 四级回退的源侧档不在本判（源侧有分≠无需补查）。
     */
    public static boolean hasRating(String name) {
        Result r = name == null || name.isEmpty() ? null : cachedByName(name);
        if (r == null) return false;
        if (r.dbRating > 0) return true;
        try {
            if (r.meta != null && !r.meta.isEmpty() && new org.json.JSONObject(r.meta).optDouble("rating", 0d) > 0) return true;
        } catch (Exception ignored) {
        }
        return false;
    }

    public static void fetchDoubanRating(String name, String year, RatingCallback cb) {
        EXECUTOR_RATING.submit(() -> {
            double rating = 0d;
            String state = "miss";
            long start = System.currentTimeMillis();
            try {
                rating = DoubanBackdrop.fetchRating(CLIENT, name, year,
                        System.currentTimeMillis() + DOUBAN_RATING_BUDGET_MS);
                state = rating > 0 ? "hit" : "miss";
            } catch (java.io.InterruptedIOException e) {
                state = "timeout";
            } catch (Exception e) {
                state = e instanceof java.net.SocketTimeoutException ? "timeout" : "error";
            }
            DetailLog.doubanRating(state, System.currentTimeMillis() - start);
            final double r = rating;
            MAIN.post(() -> cb.onRating(r));
        });
    }

    /**
     * R37 / 问题②之二：logo-only 补查成功后回写正缓存——只动 logo+logo_v，url/src/ts 逐字保留；
     * 无既有正条目不新建壳（logo 依附背景缓存，url 缺失回写无意义）。下次进入＝cached 直接带 logo，不再补查。
     * R39-A3：同条目已有 meta/poster/身份字段**逐字保留**（磁盘缺、内存有时回填，不再被 logo 回写覆盖没）。
     */
    public static void putLogo(String name, String year, String logo) {
        if (logo == null || logo.isEmpty() || isSigned(logo)) return;
        String key = cacheKey(name, year);
        indexName(name, key);   // R47
        // R41-D1：与 put/putMeta 同一 ENTRY_LOCK 原子段（读盘/内存回填→合并→写盘→LRU，整段互斥）。
        synchronized (ENTRY_LOCK) {
            String json = Prefers.getString(PREFIX_POS + key, "");
            Result mem;
            synchronized (LRU) {
                mem = LRU.get(key);
            }
            boolean hasDisk = json != null && !json.isEmpty();
            if (!hasDisk && mem == null) return;
            try {
                JSONObject obj = new JSONObject(hasDisk ? json : "{}");
                if (obj.optString("url", "").isEmpty()) {
                    if (mem == null || mem.url == null || mem.url.isEmpty() || isSigned(mem.url)) return;
                    obj.put("url", mem.url);
                }
                if (!obj.has("src")) obj.put("src", mem != null ? mem.src : SRC_NONE);
                if (!obj.has("ts")) obj.put("ts", mem != null ? mem.ts : System.currentTimeMillis());
                if (mem != null) {   // 磁盘缺而内存有：回填元数据面（读改写不丢字段）
                    if (obj.optString("meta", "").isEmpty() && !mem.meta.isEmpty()) {
                        obj.put("meta", new JSONObject(mem.meta));
                        obj.put("meta_v", TmdbMeta.META_RULE_VERSION);
                        obj.put("meta_ts", mem.metaTs);
                    }
                    if (!obj.has("tmdb_id") && mem.tmdbId > 0) obj.put("tmdb_id", mem.tmdbId);
                    if (!obj.has("tmdb_type") && !mem.tmdbType.isEmpty()) obj.put("tmdb_type", mem.tmdbType);
                    if (obj.optString("poster", "").isEmpty() && !mem.poster.isEmpty()) {
                        obj.put("poster", mem.poster);
                        obj.put("poster_v", TmdbMeta.POSTER_RULE_VERSION);
                    }
                    if (obj.optDouble("douban_rating", 0d) <= 0 && mem.dbRating > 0) {   // R43-A5
                        obj.put("douban_rating", mem.dbRating);
                        obj.put("douban_ts", mem.dbTs);
                    }
                }
                obj.put("logo", logo);
                obj.put("logo_v", LOGO_RULE_VERSION);
                Prefers.put(PREFIX_POS + key, obj.toString());
                synchronized (LRU) {
                    LRU.put(key, new Result(obj.optString("url"), obj.optString("src", SRC_NONE),
                            obj.optLong("ts"), false, logo,
                            obj.optInt("tmdb_id", 0), obj.optString("tmdb_type", ""),
                            obj.optInt("poster_v", 0) == TmdbMeta.POSTER_RULE_VERSION ? obj.optString("poster", "") : "",
                            obj.optJSONObject("meta") == null ? "" : obj.optJSONObject("meta").toString(),
                            obj.optLong("meta_ts", 0L), false,
                            obj.optDouble("douban_rating", 0d), obj.optLong("douban_ts", 0L), false,
                            obj.optInt("w169", 0) == 1));
                }
            } catch (Exception ignored) {
                // 回写失败不影响本次显示，下次进入走补查
            }
        }
    }

    public static void removeCache(String name, String year) {
        String key = cacheKey(name, year);
        if (name != null && !name.trim().isEmpty()) Prefers.remove(nameIndexKey(name));   // R47：整键清除连索引一起摘
        // R41-D1：整键清除与在写条目互斥（锁序 ENTRY→LRU）。
        synchronized (ENTRY_LOCK) {
            synchronized (LRU) {
                LRU.remove(key);
            }
            Prefers.remove(PREFIX_POS + key);
            Prefers.remove(PREFIX_NEG + key);
        }
    }

    /**
     * R39-A3（TV 计划 §三.2 读改写纪律）：**缓存图失败**只摘「背景面」——url/src 清空、负缓存补记，
     * 同条目的 meta/logo/poster/身份**逐字保留**（元数据不因背景坏图陪葬；下次 bind 走壳条目直读＋背景链重走）。
     */
    public static void dropUrl(String name, String year) {
        String key = cacheKey(name, year);
        // R41-D1：摘背景面与 put/putMeta/putLogo 互斥——壳条目回写不再与并发写互盖（保 meta 语义不变）。
        synchronized (ENTRY_LOCK) {
            String json = Prefers.getString(PREFIX_POS + key, "");
            synchronized (LRU) {
                LRU.remove(key);
            }
            if (json == null || json.isEmpty()) {
                Prefers.remove(PREFIX_NEG + key);
                return;
            }
            try {
                JSONObject obj = new JSONObject(json);
                obj.put("url", "");
                obj.put("src", SRC_NONE);
                Prefers.put(PREFIX_POS + key, obj.toString());
            } catch (Exception e) {
                Prefers.remove(PREFIX_POS + key);
            }
            Prefers.remove(PREFIX_NEG + key);
        }
    }

    /** 「重置横版缓存」＋清理缓存追加：正/负前缀全删并清内存（不动 Glide 磁盘缓存，由 FileUtil.clearCache 负责）。
     *  R39-A3：同清人物简介缓存（meta/演员头像本体走 Glide 磁盘缓存，按既有「重置缓存」口径一并清）。 */
    public static void clearPrefersCache() {
        // R41-D1：清理与条目写在写互斥（防「清—写」竞争：在写条目半成品复活）。会话终结在锁外。
        synchronized (ENTRY_LOCK) {
            List<String> doomed = new ArrayList<>();
            try {
                for (String k : Prefers.getPrefers().getAll().keySet()) {
                    if (k.startsWith(PREFIX_POS) || k.startsWith(PREFIX_NEG) || k.startsWith(PREFIX_PERSON) || k.startsWith(PREFIX_NAME)) doomed.add(k);   // R47：索引随清
                }
            } catch (Exception e) {
                return;
            }
            for (String k : doomed) Prefers.remove(k);
            synchronized (LRU) {
                LRU.clear();
            }
        }
        for (Session s : new ArrayList<>(SESSIONS.values())) terminate(s, true);
    }

    /** 配置变更（SRS §4）：epoch++、清内存 LRU／负缓存（Prefers+内存）／inflight、重置 429 退避；正缓存保留。 */
    public static void notifyConfigChanged() {
        EPOCH.incrementAndGet();
        synchronized (WIDE_INFLIGHT) {
            WIDE_INFLIGHT.clear();   // R97：配置变更＝绕缓存重取在途表清空（正缓存保留不动）
        }
        // R41-D1：内存清/负缓存清与条目写互斥（正缓存保留＝逐键 RMW 不动）；会话终结在锁外。
        synchronized (ENTRY_LOCK) {
            synchronized (LRU) {
                LRU.clear();
            }
            List<String> negs = new ArrayList<>();
            try {
                for (String k : Prefers.getPrefers().getAll().keySet()) {
                    if (k.startsWith(PREFIX_NEG)) negs.add(k);
                }
            } catch (Exception ignored) {
            }
            for (String k : negs) Prefers.remove(k);
        }
        for (Session s : new ArrayList<>(SESSIONS.values())) terminate(s, false);
        tmdbBackoffUntil = 0L;
        TmdbKeyPool.reset();   // rev3（新 SRS §0.1-3）：改 Key/配置变更清全部槽冷却并重新随机粘滞
    }

    /** TMDB 429 全局退避 60s（TmdbBackdrop 内调用）。 */
    public static void markTmdbBackoff() {
        tmdbBackoffUntil = System.currentTimeMillis() + TMDB_BACKOFF_MS;
    }

    private static boolean negativeCached(String key) {
        long ts = Prefers.getLong(PREFIX_NEG + key, 0L);
        return ts > 0 && System.currentTimeMillis() - ts < NEG_TTL_MS;
    }

    private static void markNegative(String key) {
        Prefers.put(PREFIX_NEG + key, System.currentTimeMillis());
    }

    // ── 发现会话 ────────────────────────────────────────────────────────────

    // ── R97（手测3）：非16:9 缓存横图的**绕缓存有界重取**独立入口 ──────────────
    // 与 discover 会话链分离：不查正缓存候选短路、不读不写负缓存、不动 inflight 会话表；
    // 尊重 TMDB 全局退避/Key 池空（跳层）、模式层序与单层预算；每键同时在飞 ≤1（后到静默并入）。
    private static final java.util.Set<String> WIDE_INFLIGHT = new java.util.HashSet<>();
    private static final java.util.concurrent.ExecutorService EXECUTOR_WIDE =
            java.util.concurrent.Executors.newSingleThreadExecutor();

    public interface WideCb {
        /** src/url＝候选（可为 null＝无候选/失败）；回调在 MAIN 线程。 */
        void onCandidate(String src, String url, int id, String type, String poster, String logo);
    }

    public static void refreshWide169(String name, String year, String size, WideCb cb) {
        String key = cacheKey(name, year);
        synchronized (WIDE_INFLIGHT) {
            if (!WIDE_INFLIGHT.add(key)) return;   // 同键在飞＝并入（首任务负责刷新本屏一次）
        }
        EXECUTOR_WIDE.submit(() -> {
            String url = null, src = null, type = "", poster = null, logo = null;
            int id = 0;
            try {
                for (String cand : sourcesForMode(Setting.getBackdropMode())) {
                    try {
                        if (SRC_TMDB.equals(cand)) {
                            if (System.currentTimeMillis() < tmdbBackoffUntil
                                    || TmdbKeyPool.candidates().isEmpty()) continue;   // 退避/池空＝跳层不等待
                            TmdbBackdrop.Found f = TmdbBackdrop.find(CLIENT, name, year, size,
                                    System.currentTimeMillis() + TMDB_BUDGET_MS);
                            if (f != null && f.backdropUrl != null && !f.backdropUrl.isEmpty()) {
                                url = f.backdropUrl; logo = f.logoUrl; id = f.tmdbId;
                                type = f.tmdbType; poster = f.posterPath; src = SRC_TMDB;
                                break;
                            }
                        } else {
                            String u = DoubanBackdrop.find(CLIENT, name, year,
                                    System.currentTimeMillis() + DOUBAN_BUDGET_MS);
                            if (u != null && !u.isEmpty()) { url = u; src = SRC_DOUBAN; break; }
                        }
                    } catch (Exception ignored) {
                        // error/timeout＝试下一层；本入口永不写负缓存/退避（只借各层自身记账）
                    }
                }
            } finally {
                synchronized (WIDE_INFLIGHT) {
                    WIDE_INFLIGHT.remove(key);
                }
            }
            final String fu = url, fs = src, ft = type, fp = poster, fl = logo;
            final int fi = id;
            MAIN.post(() -> cb.onCandidate(fs, fu, fi, ft, fp, fl));
        });
    }

    /** 返回 token>0；同键未终结会话 inflight 合并（回调各带自己的 token）。 */
    public static int fetch(String name, String year, String size, int bindGen, Callback cb) {
        int token = TOKEN.incrementAndGet();
        if (sourcesForMode(Setting.getBackdropMode()).isEmpty()) {
            MAIN.post(() -> cb.onMiss(token));
            return token;
        }
        String key = cacheKey(name, year);
        Session existing = SESSIONS.get(key);
        if (existing != null && existing.layer != Session.ENDED) {
            existing.waiters.add(new Waiter(token, bindGen, cb));
            BY_TOKEN.put(token, existing);
            // pass2 修复5（A 阻塞5）：会话已交出当前层候选（pendingImage）时，新 waiter 必须立刻拿到
            // 回放（带自己的 token）——否则旧 bind 的 stale 丢弃不通知发现器，新页要等 10s 守卫才解脱。
            String replayUrl;
            String replaySrc;
            String replayLogo;
            int replayId;
            String replayType;
            String replayPoster;
            synchronized (existing) {
                replayUrl = existing.pendingImage ? existing.pendingUrl : null;
                replaySrc = existing.pendingImage ? existing.pendingSrc : null;
                replayLogo = existing.pendingImage ? existing.pendingLogo : null;
                replayId = existing.pendingImage ? existing.pendingId : 0;
                replayType = existing.pendingImage ? existing.pendingType : "";
                replayPoster = existing.pendingImage ? existing.pendingPoster : null;
            }
            if (replayUrl != null && !replayUrl.isEmpty()) {
                final String u = replayUrl;
                final String s = replaySrc;
                final String lg = replayLogo;
                final int ri = replayId;
                final String rt = replayType;
                final String rp = replayPoster;
                MAIN.post(() -> cb.onHit(token, u, s, lg, ri, rt, rp));
            }
            return token;
        }
        Session s = new Session(key, name, year, size, EPOCH.get());
        s.waiters.add(new Waiter(token, bindGen, cb));
        BY_TOKEN.put(token, s);
        SESSIONS.put(key, s);
        EXECUTOR.submit(() -> runSession(s));
        return token;
    }

    /**
     * rev3（新 SRS §1.2）：logo-only 补查——缓存命中但 logo 为空时由 Activity 发起一次，
     * 走同一条 Key 池/轮换/budgetClient 链，独立 1200ms 预算；失败/超时/无 Logo 回调 null（保持文字），不阻塞背景。
     */
    public static void fetchLogo(String name, String year, LogoCallback cb) {
        EXECUTOR_LOGO.submit(() -> {
            String logo = null;
            try {
                logo = TmdbBackdrop.findLogo(CLIENT, name, year,
                        System.currentTimeMillis() + LOGO_BUDGET_MS);
            } catch (Exception ignored) {
                // logo 是锦上添花：任何失败都回 null，不打 error、不影响背景链
            }
            final String result = logo;
            MAIN.post(() -> cb.onLogo(result));
        });
    }

    /** 图片层失败／4s 超时统一入口：同层只推进一次；补一行该层 {@code state=timeout}。锁内只动状态，推进在锁外排队。 */
    public static void onImageFailed(int bindGen, int token) {
        Session s = BY_TOKEN.get(token);
        if (s == null || s.epoch != EPOCH.get()) return;
        synchronized (s) {
            if (s.layer < 0 || !s.pendingImage || s.pendingSrc == null) return;
            Waiter self = null;
            for (Waiter w : s.waiters) {
                if (w.token == token) {
                    self = w;
                    break;
                }
            }
            if (self == null || self.bindGen != bindGen) return;
            s.pendingImage = false;
            s.pendingUrl = null;
            DetailLog.backdrop(s.pendingSrc, "timeout", System.currentTimeMillis() - s.pendingSince, null);
        }
        EXECUTOR.submit(() -> runSession(s));
    }

    /**
     * pass2 重写（A 阻塞2/3/4/7）：会话推进器。
     * · 锁只包状态读写——permits 等待与 HTTP 全部在 {@code synchronized(s)} 之外（put/terminate 不再被网络卡住）；
     * · API 命中**不打 hit 行**（hit 由 DetailActivity Glide 合格后打），只挂候选并派发（含新 waiter 后续并入回放）；
     * · 每请求受剩余预算约束：{@code timedClient(callTimeout=剩余)} ＋ find 内每请求前查剩余，超预算层以 timeout 收；
     * · 10s 守卫捕获「层号＋pendingSince」自校验——旧层守卫在后续层命中后触发即 no-op。
     */
    private static void runSession(Session s) {
        while (true) {
            String src;
            long layerDeadline;
            synchronized (s) {
                if (s.layer == Session.ENDED || s.pendingImage || s.running) return;
                if (s.epoch != EPOCH.get()) {
                    terminate(s, true);
                    return;
                }
                if (s.layer == -2) {
                    s.layer = -1;
                    if (negativeCached(s.key)) {
                        DetailLog.backdrop(SRC_NONE, "miss", 0, null);
                        // R89（β24·R4-①）：负缓存命中旧实现静默终结＝waiter 无回调，轮播当前页挂到
                        // 12s deadline 才走（C round87 现场「src=none state=miss ms=0 ×23 永不 ready」）。
                        // 即刻派发 onMiss＝调用方降级链（竖版/渐变）立即可达 ready。判据修订非放宽。
                        terminate(s, true);
                        return;
                    }
                }
                // 选下一个可执行层（rev3：TMDB 跳过条件＝全局退避中或 Key 池无可用槽——手填/内置 A/B 全冷却；
                // 跳过仍不打 error，直接豆瓣，SRS §0.2「不等待、不刷 error」）
                int next = s.layer;
                String chosen = null;
                while (next + 1 < s.sources.size()) {
                    next++;
                    String cand = s.sources.get(next);
                    if (SRC_TMDB.equals(cand)
                            && (System.currentTimeMillis() < tmdbBackoffUntil || TmdbKeyPool.candidates().isEmpty())) {
                        s.cleanMiss = false;   // R89（β24·R4-②）：TMDB 层被瞬时状态跳过＝本层从未给出「明确无结果」结论，禁写负缓存
                        continue;
                    }
                    chosen = cand;
                    break;
                }
                long now = System.currentTimeMillis();
                if (chosen == null) {   // 层已穷尽（含全层被跳过）＝无结果 ⇒ 负缓存 7 天＋终态行（pass1 同口径）
                    // R89（β24·R4-②）：负缓存**只准「明确无结果」写**——总预算已尽（timedOut）＝瞬时失败，
                    // 写 7 天负缓存会把一次超时污染成「这片名永久没图」（C round87 实证 src=none miss ms=0 ×23
                    // 即此污染形态）；超时改由下次绑定自然重试（TMDB 全局退避/预算仍在＝无风暴）。判据修订＝收紧污染非放宽。
                    boolean timedOut = now >= s.deadlineTotal;
                    if (!timedOut && s.cleanMiss) markNegative(s.key);
                    DetailLog.backdrop(SRC_NONE, timedOut ? "timeout" : "miss", now - s.startMs, null);
                    terminate(s, false);
                    return;
                }
                long budget = SRC_TMDB.equals(chosen) ? TMDB_BUDGET_MS : DOUBAN_BUDGET_MS;
                layerDeadline = Math.min(now + budget, s.deadlineTotal);
                if (now >= layerDeadline) {   // 入层前总预算已尽 ⇒ 本层 timeout＋终态行
                    // R89（β24·R4-②）：timeout＝瞬时失败，不写负缓存（旧实现污染 7 天＝C round87 根因②）。
                    s.layer = next;
                    DetailLog.backdrop(chosen, "timeout", 0, null);
                    DetailLog.backdrop(SRC_NONE, "timeout", now - s.startMs, null);
                    terminate(s, false);
                    return;
                }
                s.layer = next;
                s.running = true;
                src = chosen;
            }
            // ── 网络段：不持会话锁（阻塞4）；permits 等待同样在锁外，最长＝本层剩余预算 ──
            String url = null;
            String logo = null;
            int foundId = 0;
            String foundType = "";
            String foundPoster = null;
            Exception error = null;
            long apiStart = System.currentTimeMillis();
            try {
                if (!PERMITS.tryAcquire(layerDeadline - apiStart, TimeUnit.MILLISECONDS)) {
                    error = new java.io.InterruptedIOException("backdrop-permit-timeout");
                } else {
                    try {
                        if (SRC_TMDB.equals(src)) {
                            TmdbBackdrop.Found found =
                                    TmdbBackdrop.find(CLIENT, s.name, s.year, s.size, layerDeadline);
                            if (found != null) {
                                url = found.backdropUrl;
                                logo = found.logoUrl;
                                foundId = found.tmdbId;         // R39-A3：身份三元组随候选下发
                                foundType = found.tmdbType;
                                foundPoster = found.posterPath;
                            }
                        } else {
                            url = DoubanBackdrop.find(CLIENT, s.name, s.year, layerDeadline);
                        }
                    } finally {
                        PERMITS.release();
                    }
                }
            } catch (Exception e) {
                error = e;
            }
            boolean overBudget = System.currentTimeMillis() >= layerDeadline;
            // ── 回锁发布结果 ──
            synchronized (s) {
                s.running = false;
                if (s.layer == Session.ENDED) return;   // 网络期间被 terminate（配置变更/put/重置）
                long ms = System.currentTimeMillis() - apiStart;
                if (url != null && !url.isEmpty()) {
                    s.pendingImage = true;
                    s.pendingSince = System.currentTimeMillis();
                    s.pendingUrl = url;
                    s.pendingSrc = src;
                    s.pendingLogo = logo;
                    s.pendingId = foundId;             // R39-A3
                    s.pendingType = foundType;
                    s.pendingPoster = foundPoster;
                    if (s.guard != null) {
                        MAIN.removeCallbacks(s.guard);   // pass2 修复7：新层命中先摘旧守卫
                        s.guard = null;
                    }
                    for (Waiter w : new ArrayList<>(s.waiters)) {
                        final String u = url;
                        final String f = src;
                        final String lg = logo;
                        final int ri = foundId;
                        final String rt = foundType;
                        final String rp = foundPoster;
                        MAIN.post(() -> w.cb.onHit(w.token, u, f, lg, ri, rt, rp));
                    }
                    final int guardLayer = s.layer;
                    final long guardSince = s.pendingSince;
                    s.guard = () -> {
                        synchronized (s) {
                            if (s.layer == guardLayer && s.pendingImage && s.pendingSince == guardSince) {
                                DetailLog.backdrop(SRC_NONE, "timeout", System.currentTimeMillis() - s.startMs, null);
                                terminate(s, false);
                            }
                        }
                    };
                    MAIN.postDelayed(s.guard, SESSION_GUARD_MS);
                    return;
                }
                if (error != null) {
                    s.cleanMiss = false;   // R89（β24·R4-②）：error/timeout＝瞬时失败，禁写负缓存
                    DetailLog.backdrop(src, overBudget ? "timeout" : "error", ms, null);
                } else if (overBudget) {
                    s.cleanMiss = false;   // R89：慢而空＝按超时收，同样不永久化
                } else if (System.currentTimeMillis() < s.deadlineTotal) {
                    DetailLog.backdrop(src, "miss", ms, null);
                }
                if (System.currentTimeMillis() >= s.deadlineTotal) {   // 本层超时把总预算耗尽 ⇒ 不再入下层
                    // R89（β24·R4-②）：同上，总预算耗尽属瞬时失败＝不写负缓存（判据收紧非放宽）。
                    DetailLog.backdrop(SRC_NONE, "timeout", System.currentTimeMillis() - s.startMs, null);
                    terminate(s, false);
                    return;
                }
                // 否则 while 继续推进下一层
            }
        }
    }

    /** 终结会话：dispatchMiss＝给未决 waiter 补 onMiss（重置缓存/epoch 作废时用），否则静默收束。pass2：短锁＋摘守卫，无网络。 */
    private static void terminate(Session s, boolean dispatchMiss) {
        Runnable guard;
        synchronized (s) {
            if (s.layer == Session.ENDED) return;
            s.terminate();
            guard = s.guard;
            s.guard = null;
        }
        if (guard != null) MAIN.removeCallbacks(guard);
        SESSIONS.remove(s.key, s);
        for (Waiter w : s.waiters) {
            BY_TOKEN.remove(w.token, s);
            if (dispatchMiss) MAIN.post(() -> w.cb.onMiss(w.token));
        }
    }

    // ── 工具 ────────────────────────────────────────────────────────────────

    /**
     * R89（β24·R10）：评分角标文本单源——**四级回退**＝豆瓣评分（同条目 dbRating）→ TMDB 评分
     * （meta.rating）→ 源侧评分（Vod.getDoubanScore）→ 固定 {@code "0"}（前三级均无＝显示 0，
     * 不隐藏角标不回退旧内容＝规格唯一口径）。**只读既有缓存，绝不发外网**（首屏不阻塞；取数
     * 限流由 fetchDoubanRating/fetchMeta 既有链承担）。格式＝一位小数、整值去尾（"9"/"7.3"）。
     */
    public static String scoreText(String name, double sourceScore) {
        Result r = name == null || name.isEmpty() ? null : cachedByName(name);
        if (r != null) {
            if (r.dbRating > 0) return fmtScore(r.dbRating);
            try {
                if (!r.meta.isEmpty()) {
                    double tmdb = new JSONObject(r.meta).optDouble("rating", 0);
                    if (tmdb > 0 && !Double.isNaN(tmdb)) return fmtScore(tmdb);
                }
            } catch (Exception ignored) {
            }
        }
        if (sourceScore > 0 && !Double.isNaN(sourceScore)) return fmtScore(sourceScore);
        return "0";
    }

    private static String fmtScore(double v) {
        double d = Math.round(v * 10) / 10.0;
        return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d);
    }

    /** pass2 修复3（A 阻塞3）：按剩余预算收紧 callTimeout 的派生 client（共享连接池，仅超时参数不同）。 */
    public static OkHttpClient timedClient(OkHttpClient base, long remainingMs) {
        return base.newBuilder()
                .callTimeout(Math.max(1L, remainingMs), TimeUnit.MILLISECONDS)
                .build();
    }

    /** pass2 修复3：剩余预算≤0 时抛 InterruptedIOException，由会话按 timeout 收口（不再发出新请求）。 */
    public static OkHttpClient budgetClient(OkHttpClient base, long deadlineMs) throws java.io.IOException {
        long remaining = deadlineMs - System.currentTimeMillis();
        if (remaining <= 0) throw new java.io.InterruptedIOException("backdrop-budget");
        return timedClient(base, remaining);
    }

    /** 禁止缓存签名 URL（含 sa_ct 的 qnmob3-sign 域，SRS §5.1）。 */
    public static boolean isSigned(String url) {
        return url != null && (url.contains("sa_ct") || url.contains("qnmob3-sign.doubanio.com"));
    }

    private static String md5(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("MD5").digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) sb.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(text.hashCode());
        }
    }
}
