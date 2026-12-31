package com.firefly.tv.ui.custom;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.SpannableStringBuilder;
import android.text.Spanned;

import androidx.annotation.Nullable;

import com.firefly.tv.R;
import com.firefly.tv.utils.BackdropDiscovery;
import com.firefly.tv.utils.BadgeDrawable;
import com.firefly.tv.setting.Setting;

import org.json.JSONObject;

/**
 * R89（β24·R7）：元信息唯一口径单源（轮播两行／详情页一行／详情弹窗同序同串）。
 * <p>
 * 字段回退（逐项＝首选项→另一项→源侧→隐藏，全缺不留空分隔符、不伪造）：
 * 首选项按设置 {@link Setting#getBackdropMode()}（tmdb＝TMDB 优先；douban＝豆瓣优先；off＝仅源侧字段，
 * 不发外网也不采信缓存渲染？＝否——off 只约束**发起请求**，已有缓存仍可渲染，与横版链同纪律）。
 * 集数规则（仅剧集）：有最新集→{@code 12/36集}/（无总集数）{@code 12集}；已完结无最新集→{@code 已完结}；
 * 有总集数未完结无最新→{@code 全36集}；全缺省略。历史轮播剧集追加 {@code 第z集}（z＝在播集，解析不到省略）。
 * 时长仅电影 {@code 144分钟}；剧集不显示。评分行徽标自绘（{@link BadgeDrawable}，TMDB 蓝绿/豆瓣绿“豆”）。
 * 取消项：分辨率/源备注标签不再作为元信息项（源 remarks 仅作集数兜底数据）。
 */
public final class MetaRow {

    private MetaRow() {
    }

    /** 渲染输入（调用侧按回退链组装好的终值；null/0＝该字段隐藏）。 */
    public static final class Data {
        public String year;        // 已取年（"2026"）
        public String area;        // 中文地区
        public String genres;      // 中文类型（"剧情 / 犯罪"）
        public String episodes;    // 已按规则拼好的集数段（可空）
        public String nowEpisode;  // 历史在播「第z集」（可空）
        public String runtime;     // 电影时长段（可空）
        public double tmdbRating;  // ≤0＝省略
        public double doubanRating;

        public boolean metaEmpty() {
            return isEmpty(year) && isEmpty(area) && isEmpty(genres) && isEmpty(episodes)
                    && isEmpty(nowEpisode) && isEmpty(runtime);
        }

        public boolean ratingEmpty() {
            return tmdbRating <= 0 && doubanRating <= 0;
        }
    }

    /**
     * 从共享缓存条目＋源侧字段装配渲染输入（轮播/详情/弹窗共用单源）。
     *
     * @param r            发现链条目（可 null＝全走源侧）
     * @param srcYear/srcArea/srcType/srcRemarks 源侧兜底字段（Vod/History 取值）
     * @param nowEpisode   历史在播集（0＝不显示该段；仅轮播历史路传）
     * @param isEpisodeRow 是否剧集口径（源侧 remarks 解析出集号或 meta 为 tv）
     */
    public static Data from(Context ctx, @Nullable BackdropDiscovery.Result r, String srcYear, String srcArea,
                            String srcType, String srcRemarks, int nowEpisode, boolean forceSourceOnly) {
        Data d = new Data();
        int metaYear = 0;
        String metaArea = "";
        String metaGenres = "";
        int metaEps = 0;
        int metaLast = 0;
        boolean metaCompleted = false;
        int metaRuntime = 0;
        double tmdb = 0;
        double douban = 0;
        boolean tvByMeta = false;
        if (!forceSourceOnly && r != null) {
            douban = r.dbRating;
            try {
                if (!r.meta.isEmpty()) {
                    JSONObject o = new JSONObject(r.meta);
                    tmdb = o.optDouble("rating", 0);
                    if (Double.isNaN(tmdb)) tmdb = 0;
                    metaYear = o.optInt("year", 0);
                    // R58 清洗链沿保（口径随 R7 改版从 bindCaption 内化到本单源＝非放宽）：
                    // area 走 cnArea 中文化、genres 走 cleanGenres（JSONArray 原文→「 / 」，畸形整段跳过）。
                    metaArea = HomeHeroView.cnArea(o.optString("area", ""));
                    metaGenres = HomeHeroView.cleanGenres(o.optString("genres", ""));
                    metaEps = o.optInt("episodes", 0);
                    metaLast = o.optInt("last", 0);
                    metaCompleted = o.optBoolean("completed", false);
                    metaRuntime = o.optInt("runtime", 0);
                }
            } catch (Exception ignored) {
            }
            tvByMeta = "tv".equals(r.tmdbType);
        }
        // 逐项回退：首选(缓存/TMDB 面) → 豆瓣面(评分外暂无) → 源侧 → 隐藏
        d.year = metaYear > 0 ? String.valueOf(metaYear) : trimToEmpty(srcYear);
        d.area = firstNonEmpty(metaArea, srcArea);
        d.genres = firstNonEmpty(metaGenres, srcType);
        int srcEp = parseEpFallback(srcRemarks);
        // 剧集判定＝meta 为 tv，或源侧 remarks 能解析出集号（"更新至12集/第12集"一类）。
        boolean isTv = tvByMeta || srcEp > 0;
        int last = metaLast > 0 ? metaLast : (isTv ? srcEp : 0);   // 源侧集号只作"最新集"兜底
        int total = metaEps;
        boolean completed = metaCompleted;
        if (isTv) {
            if (last > 0 && total > 0) d.episodes = ctx.getString(R.string.meta_eps_last_total, last, total);
            else if (last > 0) d.episodes = ctx.getString(R.string.meta_eps_last, last);
            else if (completed) d.episodes = ctx.getString(R.string.meta_eps_completed);
            else if (total > 0) d.episodes = ctx.getString(R.string.meta_eps_all, total);
        } else if (metaRuntime > 0) {
            d.runtime = ctx.getString(R.string.meta_runtime, metaRuntime);
        }
        d.nowEpisode = nowEpisode > 0 ? ctx.getString(R.string.meta_now_ep, nowEpisode) : "";
        if (d.nowEpisode.isEmpty()) d.nowEpisode = last > 0 ? "" : "";   // 历史第z集＝调用侧传入的在播集，非 meta 最新集
        d.tmdbRating = tmdb;
        d.doubanRating = douban;
        return d;
    }

    /** 轮播/详情的“剧集判定”辅助：源侧 remarks 能解析出集号＝剧集信号（无缓存时用）。 */
    private static int parseEpFallback(String remarks) {
        return com.firefly.tv.bean.EpisodeOrder.parseNumber(remarks == null ? "" : remarks);
    }

    private static String firstNonEmpty(String a, String b) {
        String x = trimToEmpty(a);
        return !x.isEmpty() ? x : trimToEmpty(b);
    }

    private static String trimToEmpty(String v) {
        return v == null ? "" : v.trim();
    }

    private static boolean isEmpty(String v) {
        return v == null || v.isEmpty();
    }

    /** 轮播第 1 行：年份 · 地区 · 类型 · 集数 · 第z集 · 时长（缺项跳过、无空分隔符）。 */
    public static String heroLine1(Data d) {
        StringBuilder s = new StringBuilder();
        append(s, d.year);
        append(s, d.area);
        append(s, d.genres);
        append(s, d.episodes);
        append(s, d.nowEpisode);
        append(s, d.runtime);
        return s.toString();
    }

    /** 轮播第 2 行／详情整行的评分段：[TMDB徽标] x.x · [豆瓣徽标] x.x（各自缺则省；全缺＝null）。 */
    @Nullable
    public static CharSequence ratingSegment(Context ctx, Data d, int textSizePx) {
        if (d.ratingEmpty()) return null;
        SpannableStringBuilder sb = new SpannableStringBuilder();
        if (d.tmdbRating > 0) {
            badge(ctx, sb, BadgeDrawable.tmdb(textSizePx));
            sb.append(' ').append(fmt(d.tmdbRating));
        }
        if (d.tmdbRating > 0 && d.doubanRating > 0) sb.append(" · ");
        if (d.doubanRating > 0) {
            badge(ctx, sb, BadgeDrawable.douban(textSizePx));
            sb.append(' ').append(fmt(d.doubanRating));
        }
        return sb;
    }

    /** 详情页/弹窗整行（一行口径）：评分段 · 年份 · 地区 · 类型 · 集数 · 时长。 */
    public static CharSequence detailLine(Context ctx, Data d, int textSizePx) {
        StringBuilder tail = new StringBuilder();
        append(tail, d.year);
        append(tail, d.area);
        append(tail, d.genres);
        append(tail, d.episodes);
        append(tail, d.runtime);
        CharSequence ratings = ratingSegment(ctx, d, textSizePx);
        if (ratings == null) return tail.toString();
        SpannableStringBuilder sb = new SpannableStringBuilder(ratings);
        if (tail.length() > 0) {
            sb.append(" · ");
            sb.append(tail);
        }
        return sb;
    }

    private static void append(StringBuilder s, String part) {
        if (isEmpty(part)) return;
        if (s.length() > 0) s.append(" · ");
        s.append(part);
    }

    /**
     * R91（追加 3）：徽标嵌入改自绘居中级——旧 ImageSpan(ALIGN_BOTTOM) 贴基线偏下＋占位两空格
     * 宽度失真＝「与分数不在一行/显示不全」；改 {@link BadgeSpan}＝按行 box 垂直居中绘制、
     * 宽度取 intrinsic（与 getIntrinsicWidth 修复配套）。轮播两行/详情一行/弹窗同串共用本单点。
     */
    private static void badge(Context ctx, SpannableStringBuilder sb, BadgeDrawable drawable) {
        int start = sb.length();
        sb.append('\uFFFC');   // 物体占位符（宽度由 Span.getSize 决定，不再借空格）
        sb.setSpan(new BadgeSpan(drawable), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    /** R91：徽标 Span＝行内垂直居中（(top+bottom)/2 轴心），零基线偏移；上下留白随行高自适应。 */
    private static final class BadgeSpan extends android.text.style.DynamicDrawableSpan {
        private final BadgeDrawable mDrawable;

        BadgeSpan(BadgeDrawable drawable) {
            super(ALIGN_BASELINE);   // 基线自算（draw 全重写＝ALIGN 常量仅作占位）
            mDrawable = drawable;
        }

        @Override
        public android.graphics.drawable.Drawable getDrawable() {
            return mDrawable;
        }

        @Override
        public int getSize(@androidx.annotation.NonNull Paint paint, CharSequence text, int start, int end,
                           @Nullable Paint.FontMetricsInt fm) {
            return mDrawable.getIntrinsicWidth();
        }

        @Override
        public void draw(@androidx.annotation.NonNull Canvas canvas, CharSequence text, int start, int end,
                         float x, int top, int y, int bottom, @androidx.annotation.NonNull Paint paint) {
            int h = mDrawable.getIntrinsicHeight();
            int cy = (top + bottom) / 2;
            mDrawable.setBounds(0, cy - h / 2, mDrawable.getIntrinsicWidth(), cy + h / 2);
            canvas.save();
            canvas.translate(x, 0);
            mDrawable.draw(canvas);
            canvas.restore();
        }
    }

    private static String fmt(double v) {
        double d = Math.round(v * 10) / 10.0;
        return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d);
    }
}
