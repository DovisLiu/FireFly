package com.firefly.tv.utils;

import com.firefly.tv.bean.DetailLog;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import okhttp3.OkHttpClient;

/**
 * 3.0.0-beta1 / R39-A2（TV 计划 §2.1.1）：共享 TMDB 元数据层 —— 详情＋credits 的取回、裁剪与人物简介。
 * <p>
 * 纪律（SRS §0）：CatTV 为 AGPL-3.0，本类只借机制与参数、逐行 Java 自行实现，不含其 Kotlin 源码。
 * <p>
 * 口径：
 * · 请求 {@code GET /3/{movie|tv}/{id}?language=zh-CN&append_to_response=credits}；
 *   人物 {@code GET /3/person/{id}?language=zh-CN}（仅取 biography）；
 * · 复用 {@link BackdropDiscovery#http()} 发现层 client（connect 1000／read 1500，无 catvod 拦截器）与
 *   {@link TmdbKeyPool} 三槽轮换（手填→粘滞内置→另一内置）、{@link BackdropDiscovery#budgetClient}
 *   剩余预算闸（超时抛 InterruptedIOException）、切 Key 前剩余 ≥500ms 才重试、慢失败（无响应且 >400ms）不二试；
 * · **裁剪后**才入缓存（§2.1 字段表）：rating（vote_average>0）/year（release_date|first_air_date 取年）/
 *   area（production_countries.name，空则 origin_country）/genres/overview/tv 集数/title（站点标题恒优先，本值仅兜底）/
 *   cast 前 {@link #CAST_MAX} 位（id/name/character/profile_path/order）/director（crew job=Director）；
 *   豆瓣评分仅预留字段 {@code douban_rating=null}（本层**不发豆瓣请求**；R43 起实时评分由 BackdropDiscovery.fetchDoubanRating→DoubanBackdrop.fetchRating 走同条目 douban_rating/douban_ts，两链互不混写）；
 * · 本类不打日志（keySlot 轮换行除外）、不打印 Key；异常上抛由 {@link BackdropDiscovery} 统一落
 *   {@code meta tmdb state=error|timeout}；日志绝不含片名/完整 URL/Key（{@link DetailLog#meta}）。
 */
public final class TmdbMeta {

    /** 元数据裁剪规则版本：字段口径变化即 ++，旧条目 meta 视作缺失走一次性补查。
     *  R89（β24·R7）：1→2＝新增 tv 最新集 last/完结 completed 与电影 runtime 三口径，旧 meta 自动一次性补查。 */
    public static final int META_RULE_VERSION = 2;
    /** poster 字段口径版本（存 search 命中 poster_path 原样）。 */
    public static final int POSTER_RULE_VERSION = 1;
    /** 演员表取前 N 位（计划 §2.1：10~15 取上限档）。 */
    public static final int CAST_MAX = 15;

    private static final long RETRY_MIN_REMAIN_MS = 500L;   // 与 TmdbBackdrop.find 同闸

    private TmdbMeta() {
    }

    /** 头像 URL＝w185 档（计划 §2.1.3：圆形头像小图，图片本体走 Glide 磁盘缓存）。 */
    public static String avatarUrl(String profilePath) {
        return profilePath == null || profilePath.isEmpty()
                ? null : TmdbBackdrop.IMAGE_BASE + "/w185" + profilePath;
    }

    /**
     * 详情＋credits 一次取回并按 §三字段表裁剪，返回**可直接入缓存的 JSON 串**；
     * 无有效内容（全字段空）返回 null。任何 HTTP/预算异常上抛（含 HttpStatusException 带码）。
     */
    public static String fetchDetail(OkHttpClient base, String type, int id, long deadlineMs) throws Exception {
        if (!"movie".equals(type) && !"tv".equals(type)) throw new IOException("bad-tmdb-type");
        List<TmdbKeyPool.Ref> refs = TmdbKeyPool.candidates();
        if (refs.isEmpty()) throw new IOException("no-key");
        String url = TmdbBackdrop.API_BASE + "/3/" + type + "/" + id
                + "?language=" + TmdbBackdrop.language() + "&append_to_response=credits";
        Exception last = null;
        for (int i = 0; i < refs.size(); i++) {
            TmdbKeyPool.Ref ref = refs.get(i);
            if (i > 0 && deadlineMs - System.currentTimeMillis() < RETRY_MIN_REMAIN_MS) break;   // 剩余不足：不切 Key 重试
            DetailLog.keySlot(ref.slot, i == 0 ? "use" : "switch", 0, 0);
            long start = System.currentTimeMillis();
            try {
                JSONObject obj = new JSONObject(TmdbBackdrop.get(
                        BackdropDiscovery.budgetClient(base, deadlineMs), ref.key, url));
                TmdbKeyPool.onKeySuccess();   // R95（N11）：入口对称记账＝传输送达才计成功（trim 纯 CPU 不重复算）
                return trim(obj, type).toString();
            } catch (Exception e) {
                long ms = System.currentTimeMillis() - start;
                int http = e instanceof TmdbBackdrop.HttpStatusException
                        ? ((TmdbBackdrop.HttpStatusException) e).code : 0;
                DetailLog.keySlot(ref.slot, "fail", ms, http);
                TmdbKeyPool.onKeyFailure(ref.slot, http);
                last = e;
                if (http == 0 && ms > 400) break;   // 超时/慢网络失败＝不重试第二把
            }
        }
        throw last != null ? last : new IOException("meta-budget");
    }

    /** 人物简介（点演员用）：只取 biography 文本；无/失败由调用侧按 miss 处理。 */
    public static String fetchPersonBio(OkHttpClient base, int personId, long deadlineMs) throws Exception {
        if (personId <= 0) throw new IOException("bad-person-id");
        List<TmdbKeyPool.Ref> refs = TmdbKeyPool.candidates();
        if (refs.isEmpty()) throw new IOException("no-key");
        String url = TmdbBackdrop.API_BASE + "/3/person/" + personId + "?language=" + TmdbBackdrop.language();
        Exception last = null;
        for (int i = 0; i < refs.size(); i++) {
            TmdbKeyPool.Ref ref = refs.get(i);
            if (i > 0 && deadlineMs - System.currentTimeMillis() < RETRY_MIN_REMAIN_MS) break;
            DetailLog.keySlot(ref.slot, i == 0 ? "use" : "switch", 0, 0);
            long start = System.currentTimeMillis();
            try {
                JSONObject obj = new JSONObject(TmdbBackdrop.get(
                        BackdropDiscovery.budgetClient(base, deadlineMs), ref.key, url));
                TmdbKeyPool.onKeySuccess();   // R95（N11）：入口对称记账（同 fetchDetail 口径）
                return obj.optString("biography", "");
            } catch (Exception e) {
                long ms = System.currentTimeMillis() - start;
                int http = e instanceof TmdbBackdrop.HttpStatusException
                        ? ((TmdbBackdrop.HttpStatusException) e).code : 0;
                DetailLog.keySlot(ref.slot, "fail", ms, http);
                TmdbKeyPool.onKeyFailure(ref.slot, http);
                last = e;
                if (http == 0 && ms > 400) break;
            }
        }
        throw last != null ? last : new IOException("person-budget");
    }

    /** 详情响应 → 裁剪对象（§三 meta 字段表）。只保留可渲染字段，长列表截断，杜绝原始大 JSON 落盘。 */
    static JSONObject trim(JSONObject d, String type) throws Exception {
        JSONObject m = new JSONObject();
        double vote = d.optDouble("vote_average", 0);
        if (vote > 0 && !Double.isNaN(vote)) m.put("rating", Math.round(vote * 10) / 10.0);
        String release = d.optString("release_date");
        if (release.isEmpty()) release = d.optString("first_air_date");
        int year = parseIntSafe(release.length() >= 4 ? release.substring(0, 4) : "");
        if (year > 0) m.put("year", year);
        List<String> areas = new ArrayList<>();
        JSONArray pc = d.optJSONArray("production_countries");
        if (pc != null) {
            for (int i = 0; i < pc.length() && areas.size() < 3; i++) {
                JSONObject o = pc.optJSONObject(i);
                String n = o == null ? "" : o.optString("name");
                if (!n.isEmpty()) areas.add(n);
            }
        }
        if (areas.isEmpty()) {
            JSONArray oc = d.optJSONArray("origin_country");
            if (oc != null) {
                for (int i = 0; i < oc.length() && areas.size() < 3; i++) {
                    String n = oc.optString(i);
                    if (!n.isEmpty()) areas.add(n);
                }
            }
        }
        if (!areas.isEmpty()) m.put("area", joinCn(areas));
        List<String> genres = new ArrayList<>();
        JSONArray gs = d.optJSONArray("genres");
        if (gs != null) {
            for (int i = 0; i < gs.length() && genres.size() < 5; i++) {
                JSONObject o = gs.optJSONObject(i);
                String n = o == null ? "" : o.optString("name");
                if (!n.isEmpty()) genres.add(n);
            }
        }
        if (!genres.isEmpty()) {
            JSONArray gj = new JSONArray();
            for (String g : genres) gj.put(g);
            m.put("genres", gj);
        }
        String overview = d.optString("overview", "").trim();
        if (!overview.isEmpty()) m.put("overview", overview);
        String title = "tv".equals(type) ? d.optString("name") : d.optString("title");
        if (title.isEmpty()) title = d.optString("original_title");
        if (title.isEmpty()) title = d.optString("original_name");
        if (!title.isEmpty()) m.put("title", title);
        if ("tv".equals(type)) {
            int eps = d.optInt("number_of_episodes", 0);
            if (eps > 0) m.put("episodes", eps);
            // R89（β24·R7）：集数规则所需新字段——最新集（last_episode_to_air.episode_number）与
            // 完结状态（in_production=false 且已有首播日＝明确完结；在播/未知不记＝宁缺不伪造）。
            JSONObject last = d.optJSONObject("last_episode_to_air");
            if (last != null) {
                int n = last.optInt("episode_number", 0);
                if (n > 0) m.put("last", n);
            }
            String first = d.optString("first_air_date");
            if (!d.optBoolean("in_production", false) && !first.isEmpty()) m.put("completed", true);
        } else {
            int rt = d.optInt("runtime", 0);   // R89（β24·R7）：电影时长（分钟）；剧集不取（口径＝仅电影显示）
            if (rt > 0) m.put("runtime", rt);
        }
        JSONObject credits = d.optJSONObject("credits");
        if (credits != null) {
            JSONArray cast = credits.optJSONArray("cast");
            if (cast != null && cast.length() > 0) {
                JSONArray cj = new JSONArray();
                for (int i = 0; i < cast.length() && cj.length() < CAST_MAX; i++) {
                    JSONObject o = cast.optJSONObject(i);
                    if (o == null) continue;
                    String name = o.optString("name");
                    if (name.isEmpty()) continue;
                    JSONObject c = new JSONObject();
                    c.put("id", o.optInt("id"));
                    c.put("name", name);
                    c.put("character", o.optString("character", ""));
                    c.put("profile", o.optString("profile_path", ""));
                    c.put("order", o.optInt("order", cj.length()));
                    cj.put(c);
                }
                if (cj.length() > 0) m.put("cast", cj);
            }
            JSONArray crew = credits.optJSONArray("crew");
            if (crew != null) {
                JSONArray dj = new JSONArray();
                for (int i = 0; i < crew.length() && dj.length() < 5; i++) {
                    JSONObject o = crew.optJSONObject(i);
                    if (o == null || !"Director".equals(o.optString("job"))) continue;
                    String n = o.optString("name");
                    if (!n.isEmpty()) dj.put(n);
                }
                if (dj.length() > 0) m.put("director", dj);
            }
        }
        m.put("douban_rating", JSONObject.NULL);   // R43：本 JSON 仅 TMDB 面；实际豆瓣评分走同条目 douban_rating 字段（rexxar，DoubanBackdrop.fetchRating）
        // 全字段皆空＝无有效内容（调用侧按 miss，不写缓存）
        return m.names() != null && m.names().length() > 1 ? m : null;
    }

    private static String joinCn(List<String> parts) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (sb.length() > 0) sb.append(" / ");
            sb.append(p);
        }
        return sb.toString();
    }

    private static int parseIntSafe(String text) {
        try {
            return Integer.parseInt(text.trim());
        } catch (Exception e) {
            return 0;
        }
    }
}
