package com.firefly.tv.utils;

import static android.widget.ImageView.ScaleType.CENTER_CROP;
import static android.widget.ImageView.ScaleType.FIT_CENTER;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.view.View;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.bumptech.glide.Glide;
import com.bumptech.glide.RequestBuilder;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.load.model.LazyHeaders;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;
import com.bumptech.glide.load.HttpException;
import javax.net.ssl.SSLException;
import com.firefly.tv.App;
import com.firefly.tv.R;
import com.firefly.tv.api.config.VodConfig;
import com.firefly.tv.impl.CustomTarget;
import com.firefly.tv.setting.Setting;
import com.github.catvod.utils.Json;

import com.google.common.net.HttpHeaders;


import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.HashMap;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import jahirfiquitiva.libs.textdrawable.TextDrawable;

public class ImgUtil {

    // R103（round103-1，规格 §二.1＝随规则重定换代）：β51/β84 的「URL 失败黑名单（blocked 前置拦截
    // ＋10→20→60min 递增窗）」**整体退役删除**——r99 真机实证其对「瞬时全网挂起」判罚过重：六 host 同挂
    // ⇒ 整屏色块固化 20 分钟，重进/网络恢复都不发请求（黑名单是进程内存态，跨 Activity 重建存活）。
    // 新优先级链＝已有图保留 → Glide 内存/磁盘缓存（Glide 对同 model 并发请求自动 dedupe 引擎级单飞，
    // 任何 app 侧状态都不拦截）→ 未命中才网络（每卡每 bind 主 1＋绕行有界）→ 镜像/proxyBypass/secondHop
    // → metaPosterFallback → 最后才是首字母彩色字块。风暴成本上界＝每 bind 一笔有界请求（无后台轮询）。


    /**
     * β59 / TV-04 追加（A 批）：豆瓣图床互为镜像的可用域名池，顺序＝<b>img3 → img9 → img1 → img2</b>。
     * <p>
     * img2 <b>保留但放末位</b>（A 第二节原话：它是「当前会坏」不是「永远坏」，直接排除等于自断一路）。
     * 域名只出现在这一个常量里——将来别的镜像坏了或新增了，改这一行就够，逻辑不动。
     * 数据出处＝A 实测：同一张 {@code p2936709341.jpg} 带 Referer 时 img1／img2／img3／img9 均 200 且同为 25,757 字节，
     * img4~img8 域名不存在（000）。
     */
    private static final String[] PIC_MIRROR_HOSTS = {"img3.doubanio.com", "img9.doubanio.com", "img1.doubanio.com", "img2.doubanio.com"};

    /** β59：豆瓣图床域名后缀，判据只用这一处字面量，免得两处写歪。 */
    private static final String PIC_DOUBANIO_SUFFIX = ".doubanio.com";

    /**
     * R89（β24·R2）：图床不可达切换**通用化**——「host → 候选镜像域名」通用表。豆瓣池逐字保留为其中
     * 一条映射（{@link #PIC_MIRROR_HOSTS} 仍是豆瓣候选单源，判据与顺序不动）；将来任何图床要接入
     * 切换，只在这张表加一行，镜像/坏域名/入口改写逻辑零改（表结构即扩展点）。
     * 候选域行为不变（仍代理绕行/占位既有链）；有候选域沿用 β61 全部口径（连接层才记坏／TTL 持久化／
     * 不翻倍／池全坏 fallback-all）。
     */
    private static final Map<String, String[]> PIC_HOST_MIRRORS = new HashMap<>();

    static {
        // 豆瓣池＝本表第一条映射（逐字保留）：img0~9 全域 → 同池互备，候选顺序单源仍是 PIC_MIRROR_HOSTS。
        // 将来任何非豆瓣图床要接入切换，在这里加一行 host→候选数组 即可，镜像/坏域名/入口改写逻辑零改。
        for (int i = 0; i <= 9; i++) PIC_HOST_MIRRORS.put("img" + i + PIC_DOUBANIO_SUFFIX, PIC_MIRROR_HOSTS);
    }

    /**
     * R89（β24·R2）：本机回环/私有地址（内置 9978 图代理＝127.0.0.1 是最大用户）**永不记坏、不参与候选**
     * ——代理 host 记坏会让全站图入口改写集体落空；这些域也从不进候选表（无镜像语义）。
     * 只列实际会出现的字面量＋三段私有网前缀，不造通用网段判定（提前设计，A 口径）。
     */
    private static boolean isPrivateHost(@Nullable String host) {
        if (host == null) return false;
        if (host.equals("127.0.0.1") || host.equals("localhost") || host.equals("::1")) return true;
        if (host.startsWith("127.") || host.startsWith("10.") || host.startsWith("192.168.") || host.startsWith("0.0.0.0")) return true;
        if (host.startsWith("172.")) {
            int dot = host.indexOf('.', 4);
            int second = dot < 0 ? -1 : parseIntSafe(host.substring(4, dot));
            if (second >= 16 && second <= 31) return true;
        }
        return false;
    }

    /** R89（β24·R2）：该 host 是否有候选镜像可切（有候选才有「记坏/改写/绕行」资格）。 */
    @Nullable
    private static String[] mirrorCandidates(@Nullable String host) {
        if (host == null || isPrivateHost(host)) return null;
        return PIC_HOST_MIRRORS.get(host);
    }

    /** R89（β24·R2）：私有网段 172.16–31 的第二段取数——非数字一律按「不私有」处理（判据宁松勿误杀正常域）。 */
    private static int parseIntSafe(String value) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /**
     * R91（β24 返修·r90 R3）：**挂起图请求的有界超时收敛**。
     * 现场（C round90 小城良方黑卡）：9978 dnsPic 代理挂起＝Glide 既不 success 也不 fail（无状态码
     * 无异常回调），β59 的失败收敛双入口被整体绕过——连首字母色块都不落（色块在 onLoadFailed 里设）。
     * 修：每笔在飞请求 postDelayed 一次性看门狗（同队列消息，非线程非轮询；到点仍无回调＝与失败
     * 收敛同路：色块＋候选/绕行/海报兜底；真实回调先到则互相作废＝幂等）。7s 取值＝大于正常
     * OkHttp 读超时触发窗口、小于用户可感知耐心；终态两路都 removeCallbacks＝不留悬挂消息。
     */
    private static final long PIC_TIMEOUT_MS = 7000L;

    /** R91：一笔请求的收敛控制（done＝success/fail/timeout 任一路已消费；wd＝待发看门狗）。 */
    private static final class PicCtl {
        boolean done;
        Runnable wd;
    }

    /**
     * R89（β24·R3）→R103（规则重定）：海报兜底片名闸从「每片名进程内一次」改为 **TTL 表**——
     * 同名片同 10 分钟窗内只发一次兜底（防风暴语义不变），**到期后可重试**（r99/r100 实证旧「进程内
     * 一次」＝瞬时全挂后即便网络恢复、重进重绑也永不再试＝色块固化同族缺口）；LRU 200 上限沿旧。
     */
    private static final long PIC_POSTER_RETRY_MS = TimeUnit.MINUTES.toMillis(10);
    private static final Map<String, Long> posterTried = Collections.synchronizedMap(new LinkedHashMap<String, Long>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Long> eldest) {
            return size() > 200;
        }
    });

    /**
     * R103（round103-1 规则重定）：本表从「60 分钟＋SP 持久」收敛为 **60 秒进程内短软退避**——
     * r99 实证长窗＋持久表在瞬时全网挂起下把整屏图拖进小时级镜像绕行/固化；短窗只服务一个目的＝
     * 「刚坏的域别再反复白等握手」（β83 实测一次 15–90s），到期自动回归原始域择优。语义硬界：
     * 本表**只影响首发域名选择，不参与显示优先级、不拦截 Glide 缓存、不落盘、跨前台/重启自然清零**。
     * <p>
     * β61 / TV-04（A 的需求原文：「把坏 host 记住，下次直接走镜像，不再白等」）：**坏域名表**。
     * <p>
     * 为什么非加不可（是实测出来的成本，不是设想）：β51/β84 的 {@code failed} 表按**图片 URL** 记，而坏的是**域名**——
     * 首页每刷一次片单就不一样，一条新的 img2 地址在表里没有任何记录 ⇒ 照样要先撞一次被对端重置的握手；
     * β83 真机实测那一撞要 **15～90 秒**（TLS 反复重试到超时）。这正是刘先生说的"稍等一会会自己出来，但每次进入都要等"。
     * ⇒ 所以缺陷是<b>记错了粒度</b>，不是"没记"。
     * <p>
     * 三条约束（A 逐条批过，写死在这里免得下一个人改歪）：
     * ①<b>只认连接层失败</b>——{@link SSLException}／{@link ConnectException}／{@link SocketTimeoutException}／
     *   {@link UnknownHostException} 才计入；{@link HttpException}（能拿到状态码＝连上了）<b>一律不算</b>，
     *   否则一个偶发 404/403 会把好域名拉黑一小时；
     * ②<b>host 级、不拦请求</b>——R103 换代后本表只决定"首发用哪个域名"（命中就换镜像照发），
     *   不再有任何 URL 级拦截表；单张图重试成功<b>不删</b>本表记录（图救回来 ≠ 域名好了），清除只由 TTL 到期发生；
     *   也<b>不翻倍</b>（翻倍对域名没有意义，只会把豆瓣恢复后的回归推得更慢）；
     * ③<b>池内全坏必须兜底</b>——退回原始 url 正常发一次：宁可慢一次，不能一张都不出（{@code action=fallback-all}）。
     * <p>
     * 线程与 IO（R103 换代）：纯内存表（LRU 无上限风险沿用 β61 评估：池只有个位数域），渲染路径
     * （{@link #load} 的绑定）只读内存、不碰磁盘；无预热无回写（{@code App.onCreate} 的 warm 调用同删）。
     */
    private static final long PIC_HOST_BAD_MS = TimeUnit.SECONDS.toMillis(60);   // R103：60min→60s（只用于连接层换域＝规格允许 ≤30–60s 档）
    private static final Map<String, Long> badHost = Collections.synchronizedMap(new LinkedHashMap<String, Long>(8, 0.75f, false));

    // R103：failed 黑名单表＋PicFail 记录类整体退役（blocked/rememberFail 同删）——见文件头注释。


    public static void logo(ImageView view) {
        try {
            Glide.with(view).load(UrlUtil.convert(VodConfig.get().getConfig().getLogo())).circleCrop().override(Target.SIZE_ORIGINAL, Target.SIZE_ORIGINAL).error(R.drawable.ic_logo).into(view);
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    public static void load(String url, CustomTarget<Bitmap> target) {
        try {
            Glide.with(App.get()).asBitmap().load(getUrl(url)).override(ResUtil.dp2px(96), ResUtil.dp2px(96)).error(R.drawable.artwork).into(target);
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    public static void load(Context context, String url, CustomTarget<Drawable> target) {
        try {
            Glide.with(context).load(getUrl(url)).override(ResUtil.getScreenWidth(), ResUtil.getScreenHeight()).error(R.drawable.artwork).into(target);
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    /** R93（手测⑤）：轮播内联 GlideLoad 超时收敛的色块占位单点（＝失败收敛同形态，非纯黑）。 */
    public static void textBlock(String text, ImageView view) {
        view.setImageDrawable(getTextDrawable(text, true));
    }

    public static void load(String text, String url, ImageView view) {
        load(text, url, view, true);
    }

    public static void load(String text, String url, ImageView view, boolean vod) {
        view.setScaleType(vod ? CENTER_CROP : FIT_CENTER);
        if (!vod) view.setVisibility(TextUtils.isEmpty(url) ? View.GONE : View.VISIBLE);
        // R103（round103-1 规则重定）：空 URL＝无图源可试＝终态直落色块；非空＝直接进 Glide——
        // 旧 blocked(url) 前置拦截与 R97 bind-0s 早块**双双退役**（前者＝r99 色块固化根因、后者＝
        // 彩块覆盖已有/已缓存真图＋earlyBlock 误导读数，规格 §二.1 点名删除）。Glide 自身
        // 内存→磁盘→网络顺序＝「缓存优先、命中 0 网络」链本体；同 model 并发请求 Glide 引擎级
        // dedupe＝规格「同 URL 单飞」无需自建表。view tag＝本 bind 的 url＝代际闸沿 β59。
        // R105（round105-A1 P0）：删除态 notify 重绑＝同 URL 且视图已持真图时**幂等跳过**——不再
        // 重发 Glide 请求、不再重挂 7s 狗。根因链：长按入删除态→setDelete notify→可见卡全量
        // 重绑→同 URL 再 load→低端机磁盘解码排队>7s→看门狗批量误判→找回链终态落彩块
        // ＝「删除态停留一会海报变色块」（刘先生实测）。判据仅认「同 tag(url)＋BitmapDrawable
        // 活图」＝色块/空图/动图/换片一律照常重发，round103 色块面（首绑超时→找回→末级彩块）
        // 零回退；onUnbind 已 clear＝回收卡 drawable 为空＝正常装载不受影响。
        if (!TextUtils.isEmpty(url) && url.equals(view.getTag())
                && view.getDrawable() instanceof android.graphics.drawable.BitmapDrawable
                && !((android.graphics.drawable.BitmapDrawable) view.getDrawable()).getBitmap().isRecycled()) {
            return;
        }
        if (TextUtils.isEmpty(url)) view.setImageDrawable(getTextDrawable(text, vod));
        else try {
            // β59：把本次绑定的原始 url 挂在 view 的默认 tag 槽上，供失败回调判断「这张 view 还是不是我」。
            // Glide 自己用的是 keyed tag（包内 id/glide_custom_view_target_tag），实测 target 类不碰默认槽；
            // 卡片 image 视图在本仓没有任何地方 setTag 过（grep 只命中 VideoActivity 的 content/part 与线路按钮）。
            // β61：先问坏域名表——域名坏了首发就走镜像（A 的需求：不再白等一次握手）。
            // ⚠ 退避表与 tag 的键**仍是原始 url**（fired 只用于"实际发出去的是哪条"），β51/β84 的"表只认原始 url"口径不破。
            String fired = preferGoodHost(url);
            view.setTag(url);
            final PicCtl ctl = new PicCtl();
            ctl.wd = () -> {
                if (ctl.done) return;
                if (!url.equals(view.getTag())) return;        // 已换绑＝本笔作废（新绑自带新狗）
                ctl.done = true;
                // R91：挂起 7s 无回调＝与失败收敛同路（e 缺省＝imgFail err=no-exception 形态可辨）。
                // R103（规则重定）：超时**不再记任何黑名单/持久表**（err=no-exception 不得永久化），
                // 也不再先落色块——仅作本次挂起的逃逸，走「先找真图」找回链（镜像/绕行/海报→末级彩块）。
                PicLog.imgFail(url, text, null, true);
                convergeFail(text, url, fired, view, vod, null);
            };
            view.postDelayed(ctl.wd, PIC_TIMEOUT_MS);
            RequestBuilder<Drawable> builder = Glide.with(view).load(getUrl(fired)).listener(getListener(text, url, fired, view, vod, ctl));
            if (vod) builder.centerCrop().into(view);
            else builder.fitCenter().into(view);
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    public static Object getUrl(String url) {
        String param = null;
        url = UrlUtil.convert(url);
        if (url.startsWith("data:")) return url;
        LazyHeaders.Builder builder = new LazyHeaders.Builder();
        if (url.contains("@Headers=")) addHeader(builder, param = url.split("@Headers=")[1].split("@")[0]);
        if (url.contains("@Cookie=")) builder.addHeader(HttpHeaders.COOKIE, param = url.split("@Cookie=")[1].split("@")[0]);
        if (url.contains("@Referer=")) builder.addHeader(HttpHeaders.REFERER, param = url.split("@Referer=")[1].split("@")[0]);
        if (url.contains("@User-Agent=")) builder.addHeader(HttpHeaders.USER_AGENT, param = url.split("@User-Agent=")[1].split("@")[0]);
        url = param == null ? url : url.split("@")[0];
        return TextUtils.isEmpty(url) ? null : new GlideUrl(url, builder.build());
    }

    private static void addHeader(LazyHeaders.Builder builder, String header) {
        Map<String, String> map = Json.toMap(Json.parse(header));
        for (Map.Entry<String, String> entry : map.entrySet()) builder.addHeader(UrlUtil.fixHeader(entry.getKey()), entry.getValue());
    }

    private static Drawable getTextDrawable(String text, boolean vod) {
        TextDrawable.Builder builder = new TextDrawable.Builder();
        text = TextUtils.isEmpty(text) ? "！" : text.substring(0, 1);
        if (vod) builder.buildRect(text, ColorGenerator.get400(text));
        return builder.buildRoundRect(text, ColorGenerator.get400(text), ResUtil.dp2px(4));
    }

    // R103：blocked()/rememberFail() 整体退役——任何失败/超时都不再拦后续 bind 的请求，
    // 也不再有「hit＝到期前零请求」形态；PicLog.blacklist 仅历史 hostBad 族不再被本类调用。


    // R103：warmBadHosts/saveBadHosts 退役删除——短软退避不落盘不预热（进程内存即全部状态；
    // App.onCreate 的预热调用点同删）。

    /**
     * β61：该域名此刻是否坏。<b>只读内存表</b>（渲染路径调它，绝不能在这里读盘）。
     * 到期就地删除并留痕 {@code action=expire} ⇒ 下一次允许再试原域名，豆瓣修好了能自动恢复。
     */
    private static boolean isBadHost(String host) {
        if (host == null) return false;
        Long until = badHost.get(host);
        if (until == null) return false;
        long now = System.currentTimeMillis();
        if (now < until) return true;
        badHost.remove(host);   // R103：短窗到期就地清（无盘可回写）
        PicLog.hostBad(host, "expire", badHost.size());
        return false;
    }

    /** β61：一次连接层失败 ⇒ 该域名记坏 60 分钟（{@code action=mark}）。原始域名与镜像域名一视同仁。
     *  R89（β24·R2）：判据从「豆瓣系」泛化为「有候选镜像的 host」＝只有能被入口改写换走的域才值得记坏；
     *  本机回环/私有地址（9978 图代理）永不记坏（isPrivateHost 闸在 mirrorCandidates 内）。 */
    private static void markBadHost(String url) {
        String host = hostOf(url);
        if (mirrorCandidates(host) == null) return;
        badHost.put(host, System.currentTimeMillis() + PIC_HOST_BAD_MS);
        PicLog.hostBad(host, "mark", badHost.size());   // R103：60s 短窗，仅换域
    }

    /**
     * β61：分辨「域名连不上」与「图本身有问题」——A 要求只有前者才拉黑域名。
     * 实测依据：β83 真机那四条失败 {@code rc=1}，root cause 是 {@code SSLHandshakeException}（SSLException 的子类）；
     * 而 β80 发现 okhttp 集成层在**非 2xx 时抛 HttpException**（PicLog.imgFail 就是靠它取状态码）⇒ 有状态码＝连上了。
     */
    private static boolean isConnectionFailure(@Nullable GlideException e) {
        if (e == null) return false;
        for (Throwable cause : e.getCauses()) {
            if (cause instanceof HttpException) return false;
        }
        for (Throwable cause : e.getRootCauses()) {
            if (cause instanceof HttpException) return false;
            if (cause instanceof SSLException || cause instanceof ConnectException
                    || cause instanceof SocketTimeoutException || cause instanceof UnknownHostException) return true;
        }
        return false;
    }

    /** β61：池里挑第一个「不是刚失败那个、且当前没被判坏」的域名；一个都没有返回 null（调用方负责兜底）。
     *  R89（β24·R2）：池从豆瓣硬编码泛化为通用候选表（豆瓣池逐字仍是其中一条映射，顺序单源不变）。 */
    @Nullable
    private static String pickHost(String exclude) {
        return pickHost(exclude, null);
    }

    /** R89（β24·R2）：exclude2＝再排除「上一跳已经用过」的 host（绕行直链失败后补一跳时排除直链自身域）。 */
    @Nullable
    private static String pickHost(String exclude, @Nullable String exclude2) {
        String[] pool = mirrorCandidates(exclude);
        if (pool == null) return null;
        for (String candidate : pool) {
            if (!candidate.equals(exclude) && !candidate.equals(exclude2) && !isBadHost(candidate)) return candidate;
        }
        return null;
    }

    /** β61：只换 host——路径与 {@code @Referer=}／{@code @User-Agent=} 宏尾巴逐字保留（镜像是同一张图的同一相对路径）。 */
    private static String swapHost(String url, String host, String target) {
        int start = url.indexOf("://") + 3;
        return url.substring(0, start) + target + url.substring(start + host.length());
    }

    /**
     * β61：<b>入口改写</b>。原始域名已在坏表里 ⇒ 首发直接走镜像，不再白等一次握手（A 的需求本体，{@code action=use}）。
     * 域名没坏时<b>原样返回</b>——第一次仍要真撞一次才知道它坏（这是无法省掉的探测，但一次探测换 60 分钟安静）。
     * 池内全坏 ⇒ 打 {@code fallback-all} 并退回原始 url 正常发一次。
     */
    public static String preferGoodHost(String url) {  // 2.2.0-B1（SRS §6.2）：仅可见性 private→public，供横版发现/缓存链复用；内部逻辑与镜像链一字未动
        // R89（β24·R2）：豆瓣判据泛化＝「在候选表且已判坏」才改写；无候选/私有域原样返回（行为不变）。
        String host = hostOf(url);
        if (mirrorCandidates(host) == null || !isBadHost(host)) return url;
        String next = pickHost(host);
        if (next == null) {
            PicLog.hostBad(host, "fallback-all", badHost.size());
            return url;
        }
        PicLog.hostBad(host, "use", badHost.size());
        return swapHost(url, host, next);
    }


    /**
     * β59：取 {@code scheme://host/path} 里那段 host。<b>必须在 {@code /}、{@code ?}、{@code #}、{@code @} 之前停</b>——
     * 源给的串常带 {@code @Referer=}／{@code @User-Agent=} 这类宏尾巴，把宏算进 host 会让判据全落空。
     * 没有 {@code ://} 的串返回 null（不当豆瓣域名处理）。
     */
    @Nullable
    private static String hostOf(String url) {
        int start = url.indexOf("://");
        if (start < 0) return null;
        start += 3;
        int end = start;
        while (end < url.length()) {
            char c = url.charAt(end);
            if (c == '/' || c == '?' || c == '#' || c == '@') break;
            end++;
        }
        return end > start ? url.substring(start, end) : null;
    }

    /**
     * β59 判据随 R89-R2 通用化退役：豆瓣 img0~9 域名规则内化为 {@link #PIC_HOST_MIRRORS} 静态注册表
     * （豆瓣池＝表中一条映射，候选顺序单源 {@link #PIC_MIRROR_HOSTS} 逐字保留）；将来豆瓣新增 img10+
     * 只需扩注册循环，判据统一在 {@link #mirrorCandidates}（行为与 β59 逐条一致＝判据非放宽，
     * 仅私有/回环地址由 isPrivateHost 排除不记坏）。
     */

    /**
     * β59：这条失败 URL 应当换成哪个镜像域名；返回 null＝不换。
     * <p>
     * <b>只换 host，路径与宏尾巴逐字保留</b>——镜像就是同一张图的同一相对路径（A 实测同为 25,757 字节），
     * 换 host 之后 {@code @Referer=} 照旧生效，不需要重造头。候选取池里第一个「不是刚失败那个」，
     * 所以 img3 坏了会走 img9，不会原地回到 img3。
     */
    @Nullable
    private static String mirrorUrl(String origin, String fired) {
        // β61：起点从「原始 url」换成「实际发出去的那条」——入口若已改写过，重试就要再换**另一个**域名，
        // 而不是原地重试同一个（那会白等第二轮握手）。没改写过时 fired==origin，行为与 β84 逐字一致。
        // R89（β24·R2）：豆瓣判据泛化为通用候选表（豆瓣池＝表中一条映射，逐字保留；无候选域返回 null 不变）。
        String host = hostOf(fired);
        if (mirrorCandidates(host) == null) return null;
        String next = pickHost(host);
        return next == null ? null : swapHost(fired, host, next);
    }

    /**
     * β59 / TV-04：豆瓣镜像域名重试，<b>只一次</b>。
     * <p>
     * <b>β84 改的是发起时机</b>：Glide 5.0.9 在 {@code RequestListener}／{@code Target} 回调里<b>禁止</b> start/clear。
     * β83 在 {@code onLoadFailed} 里同步 {@code into(view)}，真机实测那条链是
     * {@code RequestBuilder.into(ImageView)}（{@code RequestBuilder.java:899}）→ {@code RequestManager.clear(Target):642}
     * → {@code RequestTracker.clearAndRemove:70} → {@code SingleRequest.clear():326}，其内联的
     * {@code assertNotCallingCallbacks()} 抛 {@code IllegalStateException: You can't start or clear loads in
     * RequestListener or Target callbacks}；当时那句 {@code catch (Throwable)} 只 {@code printStackTrace}，
     * 异常落进 {@code System.err} ⇒ 包内代码在跑、{@code FireFlyPic} 里却一条 {@code pic img retry} 都没有。
     * 库的提示语本身就是本版的写法：{@code consider posting your into() or clear() calls to the main thread
     * using a Handler instead}（A 批的甲）。
     * <p>
     * 三条口径（β84 对账）：
     * <ol>
     *   <li><b>先入表、后重试</b>（A 已裁「接受」）：原始 url 在 {@code onLoadFailed} 里就进退避表 ⇒
     *       <b>重试这条路无论走不走得通，退避表都不会漏记</b>。β83 把入表挂在重试的失败回调上，重试没发出 ⇒
     *       豆瓣这类失败彻底不进表、每次绑定都重发一次长超时请求，那是「把原有防护弄坏了」，比「新功能没生效」严重；</li>
     *   <li>R103（规则重定）：β84「先入表、后重试」整套随 URL 黑名单退役——重试成功/失败都**不再写任何
     *       表**，「成功即清态」的语义由「本请求终态、无任何持久记录」天然满足；瞬时全挂后下一次 bind
     *       直接重走全链（缓存命中即回正）＝r99 固化缺口的根治点；</li>
     *   <li>退避表<b>只认原始 url</b>：镜像 url 永不入表（记镜像＝把一个可用域名标成坏域名）。</li>
     * </ol>
     * runnable 里<b>再比一次 {@code view.getTag()}</b>：post 排队期间这张卡可能已被复用给别的条目，
     * 那时 {@code into(view)} 会先 {@code clear} 掉<b>新条目</b>正在飞的请求、那一格就永远不出图 ⇒ 放弃重试、
     * 打 {@code result=skip}，退回已有色块（与 β83 同一条防护，只是比对位置从回调里挪进了 runnable）。
     * <p>
     * 不循环（重试的失败回调里不再换域名）、不引入定时器／线程／后台轮询：{@code post} 只把发起挪出回调，
     * 仍在主线程的同一条消息队列里，紧随当前回调之后执行。
     */
    private static void retryMirror(String text, String url, String mirror, ImageView view, boolean vod, boolean fromBypass) {
        view.post(new Runnable() {
            @Override
            public void run() {
                if (!url.equals(view.getTag())) {
                    PicLog.imgRetry(url, mirror, text, "skip", null);
                    return;
                }
                // R91：重试跳同挂有界看门狗（镜像/绕行域也可能挂起）；到点＝与失败终态同路。
                final PicCtl ctl2 = new PicCtl();
                ctl2.wd = () -> {
                    if (ctl2.done) return;
                    if (!url.equals(view.getTag())) return;
                    ctl2.done = true;
                    PicLog.imgRetry(url, mirror, text, "timeout", null);
                    metaPosterFallback(text, url, view, vod);   // R103：超时不落早块＝海报找回优先，彩块末级收口
                };
                view.postDelayed(ctl2.wd, PIC_TIMEOUT_MS);
                try {
                    RequestBuilder<Drawable> builder = Glide.with(view).load(getUrl(mirror)).listener(new RequestListener<Drawable>() {
                        @Override
                        public boolean onLoadFailed(@Nullable GlideException e, Object model, @NonNull Target<Drawable> target, boolean isFirstResource) {
                            // R103：镜像也失败＝原始 url 退避表翻倍入表退役（黑名单表已整体退役）。
                            // β61：镜像域名自己也是连接层失败 ⇒ 一并记坏（60s 短窗，下次入口改写跳过它）。
                            boolean conn = isConnectionFailure(e);
                            if (conn) markBadHost(mirror);
                            PicLog.imgRetry(url, mirror, text, "fail", e);
                            // R89（β24·R2·c）：dnsPic 绕行**直链**自身又连接层失败且直链域有候选 ⇒ 补一跳
                            // 非坏候选镜像（exclude2＝绕行直链自己的域，不回头）；总次数有界＝hop2 之后
                            // fromBypass=false 不再递归，不循环。其余终态走 R3 海报兜底。
                            if (ctl2.done) return true;   // R91：看门狗已先行收敛
                            ctl2.done = true;
                            view.removeCallbacks(ctl2.wd);
                            String hop2 = fromBypass && conn ? secondHop(mirror) : null;
                            if (hop2 != null) retryMirror(text, url, hop2, view, vod, false);
                            else metaPosterFallback(text, url, view, vod);   // R89（β24·R3）：镜像/绕行链尽头＝海报兜底（色块已在，非黑不变）
                            return true;
                        }

                        @Override
                        public boolean onResourceReady(Drawable resource, Object model, Target<Drawable> target, DataSource dataSource, boolean isFirstResource) {
                            ctl2.done = true;
                            view.removeCallbacks(ctl2.wd);
                            // R103：failed.remove 随黑名单退役（成功＝真图上屏即清态，无表可清）。
                            PicLog.imgRetry(url, mirror, text, "ok", null);
                            return false;
                        }
                    });
                    if (vod) builder.centerCrop().into(view);
                    else builder.fitCenter().into(view);
                } catch (Throwable e) {
                    // β84 的丙（A：「这条必须做」）：这里过去只 printStackTrace，异常消失在 System.err 里，
                    // β83 那一轮要靠 C 去抓 System.err 才看得见。现在把它打到 FireFlyPic，判据名 result=err。
                    PicLog.imgRetry(url, mirror, text, "err", e);
                    ctl2.done = true;   // R91：发起异常即终态＝看门狗不再补收敛
                }
            }
        });
    }

    /**
     * R84（⑤）：内置图代理 `…/proxy?do=dnsPic&url=<原图>&referer=…` 的**直链绕行候选**。
     * <p>
     * 现场（C round84 只读定位）：dnsPic 由第三方播放器 jar 内部处理（catvod
     * {@code BaseLoader.proxy→jarLoader.proxy}，本仓无该段源码＝代理内解析/转发**不可修**）；上游域被
     * DNS 污染时 jar 断连（CLOSE_WAIT 残留），Glide 首发拿不到图＝黑块窗口。app 侧根治＝失败后**换路**：
     * 抽出 url= 参数原图直链再试一次——Glide 的 OkHttp 栈带本机 DNS/DoH 环境，与 jar 内转发栈不同路，
     * 污染形态下有机会直连成功。同批接口数据的镜像 URL（如 gimg 百度系）不落库＝无从择优，直链即通用候选。
     * 复用 {@link #retryMirror} 的**有界一次**链（不入表/不循环/view tag 身份闸全沿 β84），
     * 仍失败＝原始 url 退避表翻倍＋首字母色块占位＝非纯黑、不阻塞他卡。
     */
    @Nullable
    private static String proxyBypass(String fired) {
        if (fired == null || !fired.contains("do=dnsPic")) return null;
        try {
            int q = fired.indexOf('?');
            if (q < 0) return null;
            for (String kv : fired.substring(q + 1).split("&")) {
                if (!kv.startsWith("url=") || kv.length() <= 4) continue;
                String u = java.net.URLDecoder.decode(kv.substring(4), "UTF-8");
                return u.startsWith("http") ? u : null;
            }
        } catch (Throwable e) {
            return null;
        }
        return null;
    }

    /**
     * R89（β24·R2·c）：绕行直链失败后的第二跳——直链 host 若在候选表且有非坏候选，返回换好 host 的 url，
     * 否则 null（多数站点直链无候选＝终态）。总链长有界：本跳只在 fromBypass 链上发生一次，hop 内不再跳。
     */
    @Nullable
    private static String secondHop(String bypassed) {
        String host = hostOf(bypassed);
        if (mirrorCandidates(host) == null) return null;
        String next = pickHost(host);
        return next == null ? null : swapHost(bypassed, host, next);
    }

    /**
     * R89（β24·R3）：坏图最后一级＝按片名用发现链（TMDB/豆瓣同源缓存）兜海报，**每片名进程内一次**
     * （posterTried＝负缓存与并发闸合一，防风暴最简形态）。候选序＝TMDB 竖海报（w342 卡片档）→
     * 缓存横版图（含豆瓣 img3 原图，centerCrop 出图可接受）→ 无候选/未缓存且模式≠off 时异步 fetchMeta
     * 补一次（回调库内 main 线程保证；hit 且带 poster 才回填，写回沿 R39-B「迟到也写」纪律）。
     * off＝绝不发外网（设置红线沿 β12 口径）；成功回填后原图永不恢复也只是海报，色块语义不破（非黑）；
     * view tag 闸沿 β84（view 已复用＝整段丢弃，不抢新条目）。日志 host-only＋片名前 6 字（PicLog 纪律）。
     */
    /**
     * R89（β24·R3）→R103（规则重定）：坏图找回末级＝按片名走发现链兜海报；本片名 **10 分钟 TTL 窗**
     * 内只发一次（同名片多卡防风暴语义不变），**到期/重绑可再试**（旧「进程内一次」＝固化缺口退役）。
     * 彩块**末级化**：本方法每个到不了真图的出口（限流/无名/无候选/off/miss/err）都收口落首字母彩色
     * 字块＝「全部图源失败才允许彩块」；loadPoster 的 dead 同样收口。tag 代际闸全程护送（不覆盖新绑图）。
     */
    private static void metaPosterFallback(String text, String url, ImageView view, boolean vod) {
        if (!url.equals(view.getTag())) return;
        if (TextUtils.isEmpty(text) || !posterRetryAllowed(text)) {
            view.setImageDrawable(getTextDrawable(text, vod));   // 限流/无名卡＝本 bind 终态彩块
            return;
        }
        String cand = posterCandidate(text);
        if (cand != null) {
            PicLog.metaPoster(text, "cache");
            loadPoster(cand, text, url, view, vod);
            return;
        }
        if (BackdropDiscovery.MODE_OFF.equals(Setting.getBackdropMode())) {
            PicLog.metaPoster(text, "off");
            view.setImageDrawable(getTextDrawable(text, vod));
            return;
        }
        try {
            BackdropDiscovery.fetchMeta(text, "", 0, "", (metaJson, id, type, poster, state) -> {
                if (metaJson != null && !metaJson.isEmpty()) {
                    BackdropDiscovery.putMeta(text, "", id, type, poster, metaJson);   // 迟到也写（R39-B）
                }
                if (!"hit".equals(state) || TextUtils.isEmpty(poster)) {
                    PicLog.metaPoster(text, "miss");
                    if (url.equals(view.getTag())) view.setImageDrawable(getTextDrawable(text, vod));
                    return;
                }
                if (!url.equals(view.getTag())) return;
                PicLog.metaPoster(text, "hit");
                loadPoster(TmdbBackdrop.IMAGE_BASE + "/w342" + poster, text, url, view, vod);
            });
        } catch (Throwable e) {
            PicLog.metaPoster(text, "err");
            if (url.equals(view.getTag())) view.setImageDrawable(getTextDrawable(text, vod));
        }
    }

    /** R103：posterTried TTL 判（10 分钟窗内同片名不再重发兜底；到期重绑可试＝规格「TTL/重绑重试」条）。 */
    private static boolean posterRetryAllowed(String name) {
        long now = System.currentTimeMillis();
        synchronized (posterTried) {
            Long at = posterTried.get(name);
            if (at != null && now - at < PIC_POSTER_RETRY_MS) return false;
            posterTried.put(name, now);
            return true;
        }
    }

    /** R89（β24·R3）：本地候选查询＝TMDB 竖海报优先、缓存横版次之；皆无返回 null（不发外网）。 */
    @Nullable
    private static String posterCandidate(String name) {
        BackdropDiscovery.Result r = BackdropDiscovery.cachedByName(name);
        if (r == null) return null;
        if (!r.poster.isEmpty()) return TmdbBackdrop.IMAGE_BASE + "/w342" + r.poster;
        if (r.url != null && r.url.startsWith("http")) return r.url;
        return null;
    }

    /**
     * R89（β24·R3）：海报回填——仍 post 出回调栈（β84 assertNotCallingCallbacks 纪律），tag 再闸一次
     * （异步等待期间卡可能被复用）；成功/失败都**不动退避表**（原 url 的记录语义已终态，海报是增强项）。
     * 失败保持既有色彩块（占位已由 getListener 落位），仅留结构日志。尺寸＝view 自身档位，零新 override。
     */
    private static void loadPoster(String poster, String text, String url, ImageView view, boolean vod) {
        view.post(() -> {
            if (!url.equals(view.getTag())) return;
            try {
                RequestBuilder<Drawable> builder = Glide.with(view).load(getUrl(poster)).listener(new RequestListener<Drawable>() {
                    @Override
                    public boolean onLoadFailed(@Nullable GlideException e, Object model, @NonNull Target<Drawable> target, boolean isFirstResource) {
                        PicLog.metaPoster(text, "dead");
                        // R103：海报候选也取不到＝全部图源失败 → 末级彩块收口（tag 闸＝不覆盖重绑后的新图）。
                        if (url.equals(view.getTag())) view.setImageDrawable(getTextDrawable(text, vod));
                        return true;
                    }

                    @Override
                    public boolean onResourceReady(Drawable resource, Object model, Target<Drawable> target, DataSource dataSource, boolean isFirstResource) {
                        return false;
                    }
                });
                if (vod) builder.centerCrop().into(view);
                else builder.fitCenter().into(view);
            } catch (Throwable e) {
                PicLog.metaPoster(text, "err");
            }
        });
    }

    private static RequestListener<Drawable> getListener(String text, String url, String fired, ImageView view, boolean vod, PicCtl ctl) {
        return new RequestListener<>() {
            @Override
            public boolean onLoadFailed(@Nullable GlideException e, Object model, @NonNull Target<Drawable> target, boolean isFirstResource) {
                if (ctl.done) return true;   // R91：看门狗已先行收敛＝不重复消费
                ctl.done = true;
                view.removeCallbacks(ctl.wd);
                PicLog.imgFail(url, text, e, isFirstResource);
                convergeFail(text, url, fired, view, vod, e);
                return true;
            }

            @Override
            public boolean onResourceReady(Drawable resource, Object model, Target<Drawable> target, DataSource dataSource, boolean isFirstResource) {
                ctl.done = true;
                view.removeCallbacks(ctl.wd);
                // R103（规则重定＝规格「旧回调不得覆盖较新成功图」双向界）：本图成功上屏；
                // 「成功清失败态」随黑名单表退役。清态只清本 bind 在飞狗；**不动 view 现图**——
                // Glide 对 rebind 的新请求接管 target，旧请求资源不再回调，无需手工干预。
                return false;
            }
        };
    }

    /**
     * β59/β82/β84/β89 失败收敛单点（R91 自 getListener 抽取，判据逐字不变；看门狗路 e＝null＝
     * 不记坏域名（isConnectionFailure(null)＝false）、imgFail 以 err=no-exception 形态可辨）。
     */
    /**
     * β59/β82/β84/β89 失败收敛单点 →R103（round103-1 规则重定）：收敛**不再先落色块、不再记任何
     * 黑名单/退避长表**——优先级链固定为「真图找回优先」：镜像/proxyBypass/secondHop → TMDB/豆瓣
     * metaPosterFallback → 全部失败才由 metaPosterFallback 各终态出口落首字母彩色字块（末级）。
     * e==null（看门狗逃逸）与真失败同走找回链；err=no-exception 类超时不永久化（无任何持久写点）。
     * hostBad 仍记但只影响首发域名选择（60s 短窗，R103 换代），不参与显示优先级。
     */
    private static void convergeFail(String text, String url, String fired, ImageView view, boolean vod,
                                     @Nullable GlideException e) {
        if (!url.equals(view.getTag())) return;   // R103 代际闸：已换绑＝旧失败不碰新卡（旧回调/旧狗不覆盖新图）
        String mirror = mirrorUrl(url, fired);
        boolean bypass = false;
        if (mirror == null) {
            mirror = proxyBypass(fired);   // R84（⑤）：非豆瓣域＝dnsPic 代理失败试直链绕行（仍走有界一次链）
            bypass = mirror != null;       // R89（β24·R2·c）：绕行直链自身再连接层失败＝允许补一跳候选（总链有界）
        }
        // β61：连接层失败 ⇒ 把**实际发出去的那个域名**记入 60s 短换域窗（有状态码的不记，见 isConnectionFailure）。
        if (isConnectionFailure(e)) markBadHost(fired);
        if (mirror != null) retryMirror(text, url, mirror, view, vod, bypass);
        else metaPosterFallback(text, url, view, vod);   // 无候选/绕行＝海报找回；终态彩块在其出口收口
    }
}
