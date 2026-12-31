package com.firefly.tv.utils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.net.URLEncoder;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * 2.2.0-B1（SRS §5.3）：豆瓣横版背景发现 —— suggest 匹配 → rexxar photos → 横版筛选 → img3 原始大图。
 * 返回串自带 {@code @Referer=}／{@code @User-Agent=} 宏尾巴，由既 {@link ImgUtil#getUrl(String)} 链解析（T-203A 机制）；
 * 纯 Java 自行实现，不含 CatTV(Kotlin) 源码。异常上抛，由 {@link BackdropDiscovery} 落 {@code state=error}。
 */
public final class DoubanBackdrop {

    private static final String SUGGEST = "https://movie.douban.com/j/subject_suggest?q=";
    private static final String PHOTOS = "https://m.douban.com/rexxar/api/v2/%s/%s/photos?count=20&start=0";
    // R43-A5（TV 计划 beta3）：rexxar 详情端点（含 rating.value；movie 路径会 301 到 tv，client 已 followRedirects）
    private static final String SUBJECT = "https://m.douban.com/rexxar/api/v2/%s/%s";
    private static final String IMAGE_HOST = "https://img3.doubanio.com";
    private static final double WIDE_RATIO = 1.3;
    private static final int WIDE_MIN_WIDTH = 800;
    private static final Pattern P_ID = Pattern.compile("/p(\\d+)\\.jpg");

    private DoubanBackdrop() {
    }

    /**
     * @param deadlineMs 本层绝对截止时刻（pass2 修复3，A 阻塞3）：两步请求前各查剩余预算，
     *                   不足即抛 {@link java.io.InterruptedIOException}，请求用剩余预算 callTimeout 截断。
     * @return {@code https://img3.doubanio.com/view/photo/l/public/p<id>.jpg@Referer=…@User-Agent=…}；无合格候选返回 null。
     */
    public static String find(OkHttpClient client, String name, String year, long deadlineMs) throws Exception {
        // R43-A5：匹配口径抽出 suggestMatch（背景链与评分链同源，行为逐字不变）
        String[] hit = suggestMatch(client, name, year, deadlineMs);
        if (hit == null) return null;
        String bestId = hit[0];
        String bestType = hit[1];
        // ② rexxar photos：必须带 Referer: https://m.douban.com/（301 由 client follow）
        //    响应实测为对象包裹 {"photos":[…]}；对裸数组形态做兼容（防御式解析，不猜语义）
        String body = get(BackdropDiscovery.budgetClient(client, deadlineMs), String.format(PHOTOS, bestType, bestId), "https://m.douban.com/");
        JSONArray photos;
        String trimmed = body.trim();
        if (trimmed.startsWith("[")) {
            photos = new JSONArray(trimmed);
        } else {
            photos = new JSONObject(trimmed).optJSONArray("photos");
            if (photos == null) return null;
        }
        // ③ R93（追加 10 改版＝非放宽）：1.3/800 旧门槛仅准入；**16:9 贴合档优先**，档内宽度降序
        //（豆瓣 1600×900 即 16:9 正档；3:2/1.5 宽图只作兜底，不得顶替）
        String bestPid = null;
        int bestWidth = -1;
        boolean bestWide169 = false;
        for (int i = 0; i < photos.length(); i++) {
            JSONObject item = photos.optJSONObject(i);
            if (item == null) continue;
            JSONObject large = item.optJSONObject("image") == null ? null : item.optJSONObject("image").optJSONObject("large");
            if (large == null) continue;
            String url = large.optString("url");
            if (url.isEmpty()) continue;
            int w = large.optInt("width", 0);
            int h = large.optInt("height", 0);
            if (!(w > 0 && h > 0 && w / (double) h >= WIDE_RATIO && w >= WIDE_MIN_WIDTH)) continue;
            Matcher m = P_ID.matcher(url);
            if (!m.find()) continue;
            boolean wide169 = Math.abs(w / (double) h - 16.0 / 9.0) <= 0.05;   // R93
            if (bestPid == null || (wide169 != bestWide169 ? wide169 : w > bestWidth)) {
                bestWidth = w;
                bestPid = m.group(1);
                bestWide169 = wide169;
            }
        }
        if (bestPid == null) return null;
        // ④ 原始大图 + 防盗链宏尾巴（SRS §5.3-④ 字面）
        return IMAGE_HOST + "/view/photo/l/public/p" + bestPid + ".jpg"
                + "@Referer=https://movie.douban.com/@User-Agent=Mozilla/5.0";
    }

    /**
     * R43-A5（TV 计划 beta3）：suggest 定位最佳条目——归一化片名相等 + |year-|≤1（与 find 原内联口径逐字同）。
     * @return {id, type}；无命中＝null。
     */
    static String[] suggestMatch(OkHttpClient client, String name, String year, long deadlineMs) throws Exception {
        String query = TmdbBackdrop.cleanTitle(name);
        if (query.isEmpty()) return null;
        // R89（β24·R4-④）：首轮 suggest 无命中＝画质标签变体再查一次（与 TMDB attempt 两轮同尺；
        // C round87 复核结论＝门槛不缺、命中败在 suggest 词形差异，248ms 即此路 miss）。仅 miss 才发
        // ＝每查询至多两次 suggest（有界）；异常照上抛（error/timeout 不写负缓存，见 BackdropDiscovery）。
        String[] hit = suggestMatchOnce(client, name, query, year, deadlineMs);
        if (hit != null) return hit;
        if (System.currentTimeMillis() >= deadlineMs) return null;
        String variant = TmdbBackdrop.qualityTagVariant(query);
        if (variant.isEmpty() || variant.equals(query)) return null;
        return suggestMatchOnce(client, name, variant, year, deadlineMs);
    }

    private static String[] suggestMatchOnce(OkHttpClient client, String name, String query, String year, long deadlineMs) throws Exception {
        // ① suggest：归一化片名相等 + |year-|≤1 选最佳
        JSONArray suggest = new JSONArray(get(BackdropDiscovery.budgetClient(client, deadlineMs), SUGGEST + URLEncoder.encode(query, "UTF-8"), null));
        String target = TmdbBackdrop.normalizeForMatch(query);
        String targetRaw = TmdbBackdrop.normalizeForMatch(name);
        int wantYear = parseIntSafe(year);
        String bestId = null;
        String bestType = null;
        int bestDiff = Integer.MAX_VALUE;
        for (int i = 0; i < suggest.length(); i++) {
            JSONObject item = suggest.optJSONObject(i);
            if (item == null) continue;
            String title = item.optString("title");
            String subTitle = item.optString("sub_title");
            String normTitle = TmdbBackdrop.normalizeForMatch(title);
            String normSub = TmdbBackdrop.normalizeForMatch(subTitle);
            if (!normTitle.equals(target) && !normSub.equals(target)
                    && !normTitle.equals(targetRaw) && !normSub.equals(targetRaw)) continue;
            String type = mapType(item.optString("type"));
            if (type == null) continue;
            int itemYear = parseIntSafe(item.optString("year"));
            int diff = wantYear > 0 && itemYear > 0 ? Math.abs(wantYear - itemYear) : (wantYear > 0 ? 99 : 0);
            if (wantYear > 0 && itemYear > 0 && diff > 1) continue;
            if (diff < bestDiff) {
                bestDiff = diff;
                bestId = item.optString("id");
                bestType = type;
                if (diff == 0) break;
            }
        }
        if (bestId == null || bestId.isEmpty() || bestType == null) return null;
        return new String[]{bestId, bestType};
    }

    /**
     * R43-A5（TV 计划 beta3）：豆瓣实时评分——suggest 定位（共用口径）→ rexxar 详情 `rating.value`。
     * Referer https://m.douban.com/ ＋既有 UA（同 photos 链实测可达）；`value<=0`/无字段＝0（过滤，不伪造）。
     * 两步请求各查剩余预算（budgetClient）；异常一律上抛由调用侧按 timeout/error 静默收。
     */
    public static double fetchRating(OkHttpClient client, String name, String year, long deadlineMs) throws Exception {
        String[] hit = suggestMatch(client, name, year, deadlineMs);
        if (hit == null) return 0d;
        String body = get(BackdropDiscovery.budgetClient(client, deadlineMs), String.format(SUBJECT, hit[1], hit[0]), "https://m.douban.com/");
        JSONObject obj = new JSONObject(body.trim());
        JSONObject rating = obj.optJSONObject("rating");
        double value = rating == null ? 0d : rating.optDouble("value", 0d);
        if (!(value > 0) || Double.isNaN(value)) return 0d;
        return Math.round(value * 10) / 10.0;
    }

    /** suggest.type → rexxar 路径段；兼容 "movie"/"tv" 全写与 "m"/"t" 简写（SRS §5.3-① 取 type∈{movie,tv}）。 */
    private static String mapType(String raw) {
        if ("movie".equals(raw) || "m".equals(raw)) return "movie";
        if ("tv".equals(raw) || "t".equals(raw) || "s".equals(raw)) return "tv";
        return null;
    }

    private static String get(OkHttpClient client, String url, String referer) throws IOException {
        Request.Builder builder = new Request.Builder().url(url).header("User-Agent", "okhttp/5.4.0");
        if (referer != null) builder.header("Referer", referer);
        try (Response response = client.newCall(builder.build()).execute()) {
            if (!response.isSuccessful()) throw new IOException("http " + response.code());
            ResponseBody body = response.body();
            if (body == null) throw new IOException("empty body");
            String text = body.string();
            body.close();
            return text;
        }
    }

    private static int parseIntSafe(String text) {
        try {
            return Integer.parseInt(text.trim());
        } catch (Exception e) {
            return 0;
        }
    }
}
