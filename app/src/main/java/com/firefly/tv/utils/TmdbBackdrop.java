package com.firefly.tv.utils;

import org.json.JSONArray;
import org.json.JSONObject;

import androidx.annotation.Nullable;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

    /**
     * 2.2.0-B1（SRS §5.2）：TMDB 横版背景发现 —— 检索→严格相等匹配→images 选取，纯 Java 自行实现。
     * API/图床地址是**代码常量**（SRS §0.2-2：不给用户填、不设设置键）；鉴权 Read Access Token（{@code eyJ} 前缀）
     * 走 Bearer，否则 {@code api_key=} 参数。429 触发 {@link BackdropDiscovery#markTmdbBackoff()} 全局退避。
     * 本类不打日志、不打印 Key；异常上抛由 {@link BackdropDiscovery} 统一落 {@code state=error}。
     * <p>
     * 3.0.0-beta1 / R39-A1（TV 计划 §2.1.1）：Found 扩「发现命中身份」三元组
     * {@code tmdbId/tmdbType/tmdbPosterPath}——共享 TmdbMeta 数据层复用同一次 search 命中，
     * 不再为元数据重发检索（元数据请求直接 {@code /3/{type}/{id}}）。
     */
public final class TmdbBackdrop {

    public static final String API_BASE = "https://api.tmdb.org";
    public static final String IMAGE_BASE = "https://images.tmdb.org/t/p";

    private static final String UA = "okhttp/5.4.0";
    // SRS §5.2 测试步骤 2 的固定探针图（TMDB 文档示例图，仅用于验证图床可达与 Content-Type）
    private static final String PROBE_IMAGE = "/w92/1E5baAaEse26fej7uHcjOgEE2t2.jpg";
    private static final double WIDE_RATIO = 1.3;
    private static final int WIDE_MIN_WIDTH = 800;

    private TmdbBackdrop() {
    }

    // ── 发现主流程 ──────────────────────────────────────────────────────────

    /**
     * 一次 TMDB 层发现的双产物（新 SRS §1.2：同一次 search＋images 同时得出横版与 Logo，不重复请求）。
     * R39-A1：追加命中身份（id/type/poster_path），供元数据链与正缓存条目复用；size=null（logo-only）同样带出。
     */
    public static final class Found {
        public final String backdropUrl;
        public final String logoUrl;
        public final int tmdbId;         // 0＝无命中身份
        public final String tmdbType;    // "movie"|"tv"|""
        public final String posterPath;  // 可 null（search 命中的 poster_path，"/xxx.jpg"）

        Found(String backdropUrl, String logoUrl, int tmdbId, String tmdbType, String posterPath) {
            this.backdropUrl = backdropUrl;
            this.logoUrl = logoUrl;
            this.tmdbId = tmdbId;
            this.tmdbType = tmdbType == null ? "" : tmdbType;
            this.posterPath = posterPath;
        }
    }

    private static final long RETRY_MIN_REMAIN_MS = 500L;   // SRS §0.2 失败重试闸：剩余<500ms 不切 Key

    /**
     * 双源 Key 轮换发现（新 SRS §0.1-3／§0.2）：候选序 custom→粘滞内置→另一内置（{@link TmdbKeyPool}），
     * 全部请求**共享同一 deadlineMs**（TMDB 单层 1800ms，不按 Key 叠加）。每次切 Key 前剩余 ≥500ms 才重试；
     * 超时/慢网络失败（无响应且耗时>400ms）不重试第二把；401/403/429/快速 5xx 记该槽冷却后允许切。
     *
     * @param size 横版尺寸档（{@code w1280}／{@code w780}）；传 {@code null}＝logo-only（不构造 backdropUrl）
     * @return 双产物（两字段均可为 null）；无可用 Key 返回 null。
     * @throws IOException HTTP 非 2xx／网络异常／预算耗尽（最后一把 Key 的异常上抛，由会话统一落 error/timeout）
     */
    public static Found find(OkHttpClient client, String name, String year, String size, long deadlineMs) throws Exception {
        java.util.List<TmdbKeyPool.Ref> refs = TmdbKeyPool.candidates();
        if (refs.isEmpty()) return null;
        String clean = cleanTitle(name);
        if (clean.isEmpty()) return new Found(null, null, 0, "", null);
        boolean seasonHint = parseSeasonHint(name) != null;
        Exception last = null;
        for (int i = 0; i < refs.size(); i++) {
            TmdbKeyPool.Ref ref = refs.get(i);
            if (i > 0 && deadlineMs - System.currentTimeMillis() < RETRY_MIN_REMAIN_MS) break;   // 剩余不足：不切 Key 重试
            com.firefly.tv.bean.DetailLog.keySlot(ref.slot, i == 0 ? "use" : "switch", 0, 0);
            long start = System.currentTimeMillis();
            try {
                Found f = attempt(client, ref.key, clean, year, size, seasonHint, deadlineMs);
                TmdbKeyPool.onKeySuccess();   // R93→R95（N11）：传输送达＝成功记账；不清失败窗，仅期满恢复时转 recover
                return f;
            } catch (Exception e) {
                long ms = System.currentTimeMillis() - start;
                int http = e instanceof HttpStatusException ? ((HttpStatusException) e).code : 0;
                com.firefly.tv.bean.DetailLog.keySlot(ref.slot, "fail", ms, http);
                TmdbKeyPool.onKeyFailure(ref.slot, http);
                last = e;
                if (http == 0 && ms > 400) break;   // 超时/慢网络失败＝不重试第二把，本层由上层按 timeout 收
            }
        }
        if (last != null) throw last;
        return new Found(null, null, 0, "", null);
    }

    private static Found attempt(OkHttpClient client, String key, String clean, String year,
                                 String size, boolean seasonHint, long deadlineMs) throws Exception {
        Hit hit = search(client, key, clean, year, seasonHint, deadlineMs);
        if (hit == null) hit = search(client, key, qualityTagVariant(clean), year, seasonHint, deadlineMs);
        // R89（β24·R4-3）：两轮严格 exact 检索零命中＝别名回查（CATTV v1.5.0 机制借鉴，Java 自写）——
        // 检索 top 候选的 alternative_titles 命中才算 found；仍无＝该片名无匹配＝miss（不切 Key 重试沿旧）。
        if (hit == null) hit = aliasLookup(client, key, clean, seasonHint, deadlineMs);
        if (hit == null) return new Found(null, null, 0, "", null);   // 该片名无匹配＝miss，不是 Key 问题，不切槽重试
        Images imgs = images(client, key, hit, deadlineMs);
        String path = imgs.backdropPath;
        if (path == null && !hit.backdropPath.isEmpty()) path = hit.backdropPath; // backdrops 为空回退 search 命中对象
        String backdropUrl = path == null || path.isEmpty() || size == null
                ? null : IMAGE_BASE + "/" + size + path;
        // R31 追加（A beta8 定案根因）：logo 拼 URL 由 /w500 改 **/original**——configuration 的
            // logo_sizes＝[w45,w92,w154,w185,w300,w500,original] 无 w780，w500 固有宽 500px＝nameLogo 上限 576×96dp
            // 永远吃不满（C 实测 500×166）。解码降采样在 DetailActivity#applyTitleLogo 的 Glide override 侧做，
            // 只选 .png／地区择优／1200ms 预算／防串页均不动。
            String logoUrl = imgs.logoPath == null ? null : IMAGE_BASE + "/original" + imgs.logoPath;
        return new Found(backdropUrl, logoUrl, hit.id, hit.type, hit.posterPath);
    }

    /**
     * R89（β24·R4-3）：TMDB 别名回查——仅当两轮 exact 检索零命中才发（正常命中零新增请求＝防风暴）。
     * 取无过滤检索的 top1 movie|tv 候选 → /{type}/{id}/alternative_titles 逐条 normalizeForMatch 相等才算命中
     * （CATTV v1.5.0 「严格标题匹配＋别名回查」机制借鉴，Java 自写零拷贝）。预算＝共享 deadline 两段
     * （budgetClient 每请求限时）；任何异常上抛＝error/timeout（BackdropDiscovery 只认明确无结果写负缓存）。
     * tv 的别名键同为 titles（API 实测两型一致）。seasonHint 拒绝 movie 沿 search 口径。
     */
    @Nullable
    private static Hit aliasLookup(OkHttpClient client, String key, String clean, boolean seasonHint, long deadlineMs) throws Exception {
        String url = API_BASE + "/3/search/multi?query=" + URLEncoder.encode(clean, "UTF-8")
                + "&include_adult=false&language=" + language();
        JSONObject obj = new JSONObject(get(BackdropDiscovery.budgetClient(client, deadlineMs), key, url));
        JSONArray results = obj.optJSONArray("results");
        if (results == null) return null;
        JSONObject top = null;
        for (int i = 0; i < results.length(); i++) {
            JSONObject item = results.optJSONObject(i);
            if (item == null) continue;
            String type = item.optString("media_type");
            if ("movie".equals(type) || "tv".equals(type)) { top = item; break; }
        }
        if (top == null) return null;
        String type = top.optString("media_type");
        if (seasonHint && "movie".equals(type)) return null;
        if (System.currentTimeMillis() >= deadlineMs) return null;      // 剩余预算不足＝不再发第二腿（宁缺不拖）
        String alt = API_BASE + "/3/" + ("tv".equals(type) ? "tv/" : "movie/") + top.optInt("id") + "/alternative_titles";
        JSONObject a = new JSONObject(get(BackdropDiscovery.budgetClient(client, deadlineMs), key, alt));
        JSONArray titles = a.optJSONArray("titles");
        if (titles == null) return null;
        String target = normalizeForMatch(clean);
        boolean matched = false;
        for (int i = 0; i < titles.length() && !matched; i++) {
            JSONObject t = titles.optJSONObject(i);
            if (t == null) continue;
            matched = normalizeForMatch(t.optString("title")).equals(target);
        }
        if (!matched) return null;
        String release = top.optString("release_date").isEmpty() ? top.optString("first_air_date") : top.optString("release_date");
        return new Hit(type, top.optInt("id"), release, top.optString("original_language"),
                top.optString("backdrop_path"), top.optString("poster_path"));
    }

    private static final class Hit {
        final String type;
        final int id;
        final String release;
        final String language;
        final String backdropPath;
        final String posterPath;   // R39-A1：search 命中对象的竖版海报路径（入正缓存条目 poster 字段）

        Hit(String type, int id, String release, String language, String backdropPath, String posterPath) {
            this.type = type;
            this.id = id;
            this.release = release;
            this.language = language;
            this.backdropPath = backdropPath;
            this.posterPath = posterPath;
        }

        boolean isTv() {
            return "tv".equals(type);
        }
    }

    private static Hit search(OkHttpClient client, String key, String query, String year, boolean seasonHint, long deadlineMs) throws Exception {
        if (query.isEmpty()) return null;
        String url = API_BASE + "/3/search/multi?query=" + URLEncoder.encode(query, "UTF-8")
                + "&include_adult=false&language=" + language();
        JSONObject obj = new JSONObject(get(BackdropDiscovery.budgetClient(client, deadlineMs), key, url));
        JSONArray results = obj.optJSONArray("results");
        if (results == null) return null;
        String target = normalizeForMatch(query);
        List<Hit> hits = new ArrayList<>();
        for (int i = 0; i < results.length(); i++) {
            JSONObject item = results.optJSONObject(i);
            if (item == null) continue;
            String type = item.optString("media_type");
            if (!"movie".equals(type) && !"tv".equals(type)) continue;
            if (seasonHint && "movie".equals(type)) continue; // parseSeasonHint 命中时拒绝 movie（SRS §5.2）
            String title = item.optString("title");
            if (title.isEmpty()) title = item.optString("name");          // tv 条目用 name（SRS §5.2）
            // pass2 修复6（A 非阻塞6）：movie 的原名在 original_title，tv 才在 original_name——
            // 旧实现只读 original_name ⇒ 英文原片名（movie）恒空、中文片匹配不到原名检索。两键都取。
            String original = item.optString("original_title");
            if (original.isEmpty()) original = item.optString("original_name");
            if (title.isEmpty()) title = original;
            if (!normalizeForMatch(title).equals(target) && !normalizeForMatch(original).equals(target)) continue;
            hits.add(new Hit(type, item.optInt("id"),
                    item.optString("release_date").isEmpty() ? item.optString("first_air_date") : item.optString("release_date"),
                    item.optString("original_language"), item.optString("backdrop_path"),
                    item.optString("poster_path")));
        }
        if (hits.isEmpty()) return null;
        int wantYear = parseIntSafe(year);
        hits.sort((a, b) -> {
            int da = wantYear > 0 ? Math.abs(parseIntSafe(a.release.substring(0, Math.min(4, a.release.length()))) - wantYear) : 0;
            int db = wantYear > 0 ? Math.abs(parseIntSafe(b.release.substring(0, Math.min(4, b.release.length()))) - wantYear) : 0;
            if (da != db) return da - db;                                  // 年份差最小
            int ra = a.release.compareTo(b.release);
            if (ra != 0) return ra;                                        // 最早
            boolean za = "zh".equals(a.language), zb = "zh".equals(b.language);
            if (za != zb) return za ? -1 : 1;                              // 中文优先
            return a.id - b.id;                                            // id 升序
        });
        return hits.get(0);
    }

    /** 同一次 /images 响应的双产物（新 SRS §1.2：不得为 Logo 重复发请求）。 */
    private static final class Images {
        final String backdropPath;
        final String logoPath;

        Images(String backdropPath, String logoPath) {
            this.backdropPath = backdropPath;
            this.logoPath = logoPath;
        }
    }

    /**
     * backdrops 择优（R93 追加 10 改版＝非放宽）：**16:9 贴合档优先**（|w/h−16/9|≤0.05；无尺寸信息
     * 不入该档＝只作兜底），档内仍「无文字组（iso_639_1==null）优先 → vote_average 降序」；
     * 1.3/800 旧门槛仅作准入（3:2、1.5 等宽图＝兜底档，不得顶替 16:9 候选——r92「不规整图」根因之一）。
     */
    private static Images images(OkHttpClient client, String key, Hit hit, long deadlineMs) throws Exception {
        String url = API_BASE + "/3/" + (hit.isTv() ? "tv/" : "movie/") + hit.id + "/images";
        JSONObject obj = new JSONObject(get(BackdropDiscovery.budgetClient(client, deadlineMs), key, url));
        String best = null;
        boolean bestNoText = false;
        double bestVote = -1;
        boolean bestWide169 = false;
        JSONArray backdrops = obj.optJSONArray("backdrops");
        if (backdrops != null) {
            for (int i = 0; i < backdrops.length(); i++) {
                JSONObject item = backdrops.optJSONObject(i);
                if (item == null) continue;
                String path = item.optString("file_path");
                if (path.isEmpty()) continue;
                int w = item.optInt("width", 0);
                int h = item.optInt("height", 0);
                // 元数据带尺寸时按门槛先筛（豆瓣同口径）；无尺寸信息放行、由解码后复核兜底
                if (w > 0 && h > 0 && !(w / (double) h >= WIDE_RATIO && w >= WIDE_MIN_WIDTH)) continue;
                boolean noText = item.isNull("iso_639_1");
                double vote = item.optDouble("vote_average", 0);
                boolean wide169 = w > 0 && h > 0 && Math.abs(w / (double) h - 16.0 / 9.0) <= 0.05;   // R93
                boolean better = best == null
                        || (wide169 != bestWide169 ? wide169                 // R93：16:9 档＝第一排序键
                        : (noText != bestNoText ? noText : vote > bestVote));
                if (better) {
                    best = path;
                    bestNoText = noText;
                    bestVote = vote;
                    bestWide169 = wide169;
                }
            }
        }
        return new Images(best, bestLogo(obj));
    }

    /**
     * logos 选取（新 SRS §1.2＋round28 AV5 定案）：仅 {@code .png}（不区分大小写，SVG Glide 不解码）；
     * 语言秩 zh/zh-* ＝0、null 或 en＝1、其他＝2；**zh 秩内加地区秩**（同标 zh 的简繁变体
     * vote 互压，实例 AV5：HK 繁体 3.334 ＞ CN 简体 2.278 ⇒ 简体系统被选繁体＝「标题不对」根因）：
     * 简体方向（language()＝zh-CN）CN/SG＝0、HK/TW/MO＝1、其他/无地区＝2；
     * 繁体方向（zh-TW）TW/HK/MO＝0、CN/SG＝1、其他＝2；非中文系统地区秩恒 0＝**既有口径原样**；
     * 同（语言秩，地区秩）内仍 vote_average 降序；无则 null。
     */
    private static String bestLogo(JSONObject obj) {
        JSONArray logos = obj.optJSONArray("logos");
        if (logos == null) return null;
        String lang = language();
        boolean simplified = "zh-CN".equals(lang);
        boolean traditional = "zh-TW".equals(lang);
        String best = null;
        int bestRank = 9;
        int bestRegion = 9;
        double bestVote = -1;
        for (int i = 0; i < logos.length(); i++) {
            JSONObject item = logos.optJSONObject(i);
            if (item == null) continue;
            String path = item.optString("file_path");
            if (path.isEmpty() || !path.toLowerCase(Locale.ROOT).endsWith(".png")) continue;
            String iso = item.isNull("iso_639_1") ? null : item.optString("iso_639_1", null);
            int rank;
            if (iso != null && (iso.equals("zh") || iso.startsWith("zh-"))) rank = 0;
            else if (iso == null || "en".equals(iso)) rank = 1;
            else rank = 2;
            int region = 0;
            if (rank == 0 && (simplified || traditional)) {
                String rr = item.isNull("iso_3166_1") ? "" : item.optString("iso_3166_1", "");
                boolean primary = simplified ? ("CN".equals(rr) || "SG".equals(rr))
                        : ("TW".equals(rr) || "HK".equals(rr) || "MO".equals(rr));
                boolean secondary = simplified ? ("HK".equals(rr) || "TW".equals(rr) || "MO".equals(rr))
                        : ("CN".equals(rr) || "SG".equals(rr));
                region = primary ? 0 : secondary ? 1 : 2;
            }
            double vote = item.optDouble("vote_average", 0);
            boolean better = best == null || rank < bestRank
                    || (rank == bestRank && (region < bestRegion
                        || (region == bestRegion && vote > bestVote)));
            if (better) {
                best = path;
                bestRank = rank;
                bestRegion = region;
                bestVote = vote;
            }
        }
        return best;
    }

    /** logo-only 便捷入口（新 SRS §1.2 缓存无 logo 时补查一次）：走同一条 Key 轮换与预算链。 */
    public static String findLogo(OkHttpClient client, String name, String year, long deadlineMs) throws Exception {
        Found f = find(client, name, year, null, deadlineMs);
        return f == null ? null : f.logoUrl;
    }

    // ── 测试（SRS §5.2「测试」两步，分别回报结果；不打印 Key） ─────────────────

    /**
     * @return 结果码，{@code |} 连接两步：api_ok／api_bad／api_net／img_ok／img_bad／img_net。
     */
    public static String test(OkHttpClient client, String apiKey) {
        String key = apiKey == null ? "" : apiKey.trim();
        if (key.isEmpty()) return "need_key";
        StringBuilder sb = new StringBuilder();
        boolean apiOk;
        try {
            String body = get(client, key, API_BASE + "/3/configuration");
            apiOk = body.contains("\"images\"");
        } catch (HttpStatusException e) {
            apiOk = false;
        } catch (Exception e) {
            sb.append("api_net");
            return sb.toString();
        }
        sb.append(apiOk ? "api_ok" : "api_bad");
        if (!apiOk) return sb.toString();
        boolean imgOk;
        try {
            Request.Builder builder = new Request.Builder().url(IMAGE_BASE + PROBE_IMAGE).header("User-Agent", UA);
            try (Response response = client.newCall(builder.build()).execute()) {
                ResponseBody body = response.body();
                String ctype = body == null || body.contentType() == null ? "" : body.contentType().toString();
                imgOk = response.isSuccessful() && ctype.startsWith("image/");
                if (body != null) body.close();
            }
        } catch (Exception e) {
            sb.append("|img_net");
            return sb.toString();
        }
        sb.append(imgOk ? "|img_ok" : "|img_bad");
        return sb.toString();
    }

    // R39-A1：HttpStatusException 与 get() 由 private 放宽到**包内可见**——同包 TmdbMeta 复用同一套
    // Bearer/api_key 鉴权、429 带码上抛与空体防护，不再另写一份（行为逐字不变，仅可见性）。
    static final class HttpStatusException extends IOException {
        final int code;

        HttpStatusException(int code) {
            super("http " + code);
            this.code = code;
        }
    }

    static String get(OkHttpClient client, String apiKey, String url) throws Exception {
        Request.Builder builder = new Request.Builder().url(url).header("User-Agent", UA);
        if (apiKey != null && !apiKey.isEmpty()) {
            if (apiKey.startsWith("eyJ")) {
                builder.header("Authorization", "Bearer " + apiKey);
            } else {
                url = url + (url.contains("?") ? "&" : "?") + "api_key=" + URLEncoder.encode(apiKey, "UTF-8");
                builder.url(url);
            }
        }
        try (Response response = client.newCall(builder.build()).execute()) {
            // 新 SRS §0.1-3：429 不再直接全局退避——上抛带码异常，由 find 轮换层交 TmdbKeyPool 记该槽 60s 冷却；
            // 两把内置都不可用时才由池触发全局退避。test()（仅手填 Key）同样只收码、不动全局状态。
            if (!response.isSuccessful()) throw new HttpStatusException(response.code());
            ResponseBody body = response.body();
            if (body == null) throw new IOException("empty body");
            String text = body.string();
            body.close();
            return text;
        }
    }

    // ── 片名清洗／归一化（SRS §5.2） ────────────────────────────────────────

    /** 截 `/` 前、去不可见字符、去【】[]、去画质标签括号、去 第N季／S0N、循环剥尾部装饰、去解说段/尾缀。 */
    public static String cleanTitle(String name) {
        if (name == null) return "";
        String s = name;
        int slash = s.indexOf('/');
        if (slash >= 0) s = s.substring(0, slash);
        s = s.replaceAll("[\\p{Cf}\\p{Cc}]", "");
        s = s.replaceAll("【[^】]*】", "");
        s = s.replaceAll("\\[[^\\]]*\\]", "");
        s = s.replaceAll("（[^（）]*(?:4K|HDR|Dolby|杜比|臻彩|HD|SD|1080P|2160P|60帧|帧享)[^（）]*）", "");
        s = s.replaceAll("第\\s*[0-9一二三四五六七八九十百零两]+\\s*[季部]", "");
        s = s.replaceAll("(?i)\\bS\\d{1,2}(E\\d{1,2})?\\b", "");
        // 循环剥尾部装饰（更新至N集／合集／完整版／HD 等，剥到不动为止）
        String prev;
        do {
            prev = s;
            s = s.replaceAll("(?i)\\s*[\\-·—|]\\s*(?:更新至\\s*\\d+(?:[集期话]|BD|HD)?|完结|全集|完整版|收藏版|预告片|正片|独家|首发|4K|HDR|HD|SD|1080P|2160P|60帧|帧享|杜比视界|臻彩|max)$", "");
        } while (!s.equals(prev));
        // 去解说段与尾缀（「·某某解说」「(解说版)」等）
        s = s.replaceAll("(?:[·|\\-—]\\s*)?[^·|\\-—（(\\[【]*解说(?:版)?$", "");
        return s.trim();
    }

    /** 画质标签变体（原名匹配失败后的二次检索词）：去尾部年份括号/裸年份。 */
    public static String qualityTagVariant(String clean) {
        if (clean == null) return "";
        String s = clean.trim();
        s = s.replaceAll("[（(]\\s*(19|20)\\d{2}\\s*[)）]$", "");
        s = s.replaceAll("\\s(19|20)\\d{2}$", "");
        return s.trim();
    }

    /** 全角转半角＋去空白标点＋小写；用于严格相等匹配与缓存键。 */
    public static String normalizeForMatch(String text) {
        if (text == null) return "";
        String s = Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isLetterOrDigit(c)) sb.append(c);
        }
        return sb.toString();
    }

    /** 季号线索（第N季／Sxx／SxxExx／(N)）；命中即拒绝 movie 类型。 */
    public static String parseSeasonHint(String name) {
        if (name == null) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(?i)(第\\s*[0-9一二三四五六七八九十百零两]+\\s*[季部])|(\\bS\\d{1,2}(E\\d{1,2})?\\b)|\\((\\d{1,2})\\)$")
                .matcher(name);
        return m.find() ? m.group() : null;
    }

    /** 中文且 TW/HK/MO → zh-TW；其余中文 → zh-CN；非中文 → en-US（SRS §5.2 语言）。 */
    static String language() { // R39-A1：包内可见＝TmdbMeta 复用同一语言判定（行为不变）
        Locale locale = Locale.getDefault();
        if (!"zh".equals(locale.getLanguage())) return "en-US";
        String country = locale.getCountry();
        return "TW".equals(country) || "HK".equals(country) || "MO".equals(country) ? "zh-TW" : "zh-CN";
    }

    private static int parseIntSafe(String text) {
        try {
            return Integer.parseInt(text.trim());
        } catch (Exception e) {
            return 0;
        }
    }
}
