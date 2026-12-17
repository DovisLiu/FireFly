package com.firefly.tv.utils;

import com.firefly.tv.bean.EpisodeMarkers;
import com.firefly.tv.bean.EpisodeOrder;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 选集显示名清洗（leanback／TV 内部共用；mobile 源集有同名的等价副本，两份文件逐字节相同）。
 * <p>β13 起：非正片词表与分段口径下沉为 main 的 {@code EpisodeMarkers}（与 {@code EpisodeOrder} 取号同源），
 * 本类保留显示逻辑并委托它——{@code episodeLabel} 的显示口径仍是 β7 那一条，未随取号口径一起放宽；
 * 角标取号入口 {@link #episodeNumber(String)} 则与 {@code EpisodeOrder} 同用取号口径（β13 C-2）。
 * 落点＝详情页选集网格（DetailActivity）＋播放页选集面板（ui/adapter/EpisodeAdapter）
 * ＋首页/独立页的历史与收藏角标（β35 模块 A）；只作用**显示**，Episode.name 一字不动。
 */
public final class EpisodeNameUtil {

    private static final Pattern SIZE = Pattern.compile("^\\[\\d+(\\.\\d+)?(GB|MB)\\]\\s*");
    // β35 模块 B：TV 扩展名表补 mp3，与手机齐（改前此处少一项，同一集名两端剥得不一样）。
    private static final Pattern EXT = Pattern.compile("(?i)\\.(mkv|mp4|mp3|avi|ts|flv|rmvb|mov|wmv)$");
    // 非正片词表与分段口径 β13 起下沉到 main 的 EpisodeMarkers（与 EpisodeOrder 取号同源），本类只委托。
    // SxxExx 优先；(?i) 下 s 与数字两侧都是 word 字符，\\bE 在 "S01E02" 里不成立，只能靠先匹配本条来让位。
    private static final Pattern SEASON_EPISODE = Pattern.compile("(?i)S\\d{1,2}E(\\d{1,3})");
    private static final Pattern EP_MARK = Pattern.compile("(?i)(?:EP|第|\\bE)\\s*(\\d{1,3})");
    /** 显示名需把「第10期／第10集／EP10话」整个标记视为边界；集号解析仍走 EP_MARK，语义不变。 */
    private static final Pattern DISPLAY_EP_MARK = Pattern.compile("(?i)(?:EP|第|\\bE)\\s*(\\d{1,3})(?:\\s*(?:期|集|话|回))?");
    /** 集号前紧邻的修饰段只保留首批版本词，节目名不进格；扩充只改这一行。 */
    private static final Pattern PREFIX_MODIFIER = Pattern.compile(
            "(?i)^(上|下|上下|加更|加更版|纯享|纯享版|精编|精编版|超前点映|超前|会员|会员版|未播|彩蛋版|plus|pro|dw)$");
    /** 只剥独立尾部噪声段；语言与字幕词（如「国粤双语」「中字」）不在表内。 */
    private static final Pattern TAIL_NOISE = Pattern.compile(
            "(?i)^(4K|8K|2160P|1080P|720P|576P|480P|360P|SDR|HDR10\\+|HDR|X264|X265|HEVC|AVC|H264|H265|60FPS|25FPS|高码率|高清|超清|标清|\\d+(\\.\\d+)?(GB|MB)|\\d{6,})$");
    private static final Pattern LEADING_SEPARATORS = Pattern.compile("^[\\s._-]+");
    private static final int MAX_LABEL_CHARS = 12;

    private EpisodeNameUtil() {
    }

    public static String stripSizeAndExt(String name) {
        if (name == null || name.isEmpty()) return "";
        String stripped = SIZE.matcher(name).replaceFirst("");
        stripped = EXT.matcher(stripped).replaceFirst("");
        return stripped.trim();
    }

    /** 显示名：前置白名单 +「第N集」+后置尾串；非正片回落剥后全名并同过分隔符归一（β7），无集号、E00 仍回落剥后全名。 */
    public static String episodeLabel(String name) {
        String stripped = stripSizeAndExt(name);
        stripped = LEADING_SEPARATORS.matcher(stripped).replaceFirst("").trim();
        if (stripped.isEmpty()) return name == null ? "" : name;
        if (containsNonFeatureSegment(stripped)) return normalizeSegments(stripped);
        Matcher marker = null;
        Integer n = null;
        Matcher se = SEASON_EPISODE.matcher(stripped);
        if (se.find()) {
            marker = se;
            n = toNumber(se.group(1));
        } else {
            Matcher mark = DISPLAY_EP_MARK.matcher(stripped);
            if (mark.find()) {
                marker = mark;
                n = toNumber(mark.group(1));
            }
        }
        if (marker == null || n == null) return stripped;

        String core = "第" + n + "集";
        String prefix = normalizeSegments(stripped.substring(0, marker.start()));
        String suffix = normalizeSegments(stripped.substring(marker.end()));
        String prefixModifier = lastSegment(prefix);
        if (prefixModifier == null || !PREFIX_MODIFIER.matcher(prefixModifier).matches()) prefixModifier = "";
        suffix = stripTailNoise(suffix);

        String label = compose(prefixModifier, core, suffix, false);
        if (codePointCount(label) > MAX_LABEL_CHARS) {
            label = compose("", core, suffix, false);
            if (codePointCount(label) > MAX_LABEL_CHARS) label = compose("", core, suffix, true);
        }
        return label;
    }

    /**
     * β13：判定核心下沉到 main 的 {@code EpisodeMarkers}——取号链（EpisodeOrder）与显示链在此共用同一份词表与
     * 分段口径。显示走 {@code isNonFeature}＝β7 原语义（整段命中，或短段≤8 码位包含关键词；长句段仍算正片），
     * 一字未改；取号另用更严的 {@code isNonFeatureForNumbering}（多认 {@code SP 03}／{@code [PV] 02} 段级形态），
     * 不影响本类显示行为。
     */
    private static boolean containsNonFeatureSegment(String value) {
        return EpisodeMarkers.isNonFeature(value);
    }

    private static String normalizeSegments(String value) {
        return EpisodeMarkers.normalizeSegments(value);
    }

    private static String lastSegment(String value) {
        if (value.isEmpty()) return null;
        String[] segments = value.split(" ");
        for (int i = segments.length - 1; i >= 0; i--) {
            if (!segments[i].isEmpty()) return segments[i];
        }
        return null;
    }

    private static String stripTailNoise(String suffix) {
        String[] segments = suffix.split(" ");
        int end = segments.length;
        while (end > 0 && TAIL_NOISE.matcher(segments[end - 1]).matches()) end--;
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < end; i++) {
            if (result.length() > 0) result.append(' ');
            result.append(segments[i]);
        }
        return result.toString();
    }

    private static String compose(String prefix, String core, String suffix, boolean truncate) {
        StringBuilder label = new StringBuilder();
        if (!prefix.isEmpty()) label.append(prefix).append(' ');
        label.append(core);
        if (!suffix.isEmpty()) {
            int suffixLength = codePointCount(suffix);
            if (truncate && suffixLength > MAX_LABEL_CHARS - 2) {
                label.append(' ').append(takeCodePoints(suffix, MAX_LABEL_CHARS - 2)).append('…');
            } else {
                label.append(' ').append(suffix);
            }
        }
        return label.toString();
    }

    private static int codePointCount(String value) {
        return value.codePointCount(0, value.length());
    }

    private static String takeCodePoints(String value, int count) {
        if (count <= 0) return "";
        int seen = 0;
        for (int index = 0; index < value.length();) {
            int codePoint = value.codePointAt(index);
            index += Character.charCount(codePoint);
            seen++;
            if (seen == count) return value.substring(0, index);
        }
        return value;
    }

    /**
     * 只解析集号（供角标拼「第N集」）：SxxExx 优先，再 EP／第／E 标记；解析不出返回 null。
     * <p>β13 C-2：非正片闸必须走在 {@code parseEpisode} <b>之前</b>——{@code SEASON_EPISODE}／{@code EP_MARK}
     * 不经 {@code EpisodeMarkers}，否则「预告EP03」「花絮S01E02」「特别篇E05」会绕开闸给角标编出 3／2／2，
     * 与 {@code EpisodeOrder.parseNumber} 的 {@code -1} 首次分歧（B36 要求角标与选集身份同一逻辑集号语义）。
     * 本方法用<b>取号口径</b> {@code isNonFeatureForNumbering}；{@code episodeLabel} 仍用 β7 显示口径，未跟着改。
     */
    public static Integer episodeNumber(String name) {
        String stripped = stripSizeAndExt(name);
        if (EpisodeMarkers.isNonFeatureForNumbering(stripped)) return null;
        Integer number = parseEpisode(stripped);
        if (number != null) return number;
        int fallback = EpisodeOrder.parseNumber(stripped);
        return fallback > 0 ? fallback : null;
    }

    private static Integer parseEpisode(String stripped) {
        if (stripped.isEmpty()) return null;
        Matcher se = SEASON_EPISODE.matcher(stripped);
        if (se.find()) return toNumber(se.group(1));
        Matcher m = EP_MARK.matcher(stripped);
        if (m.find()) return toNumber(m.group(1));
        return null;
    }

    /** 非正片不取号；n>0 才算（E00 之类不造号，由调用方回落）。 */
    private static Integer toNumber(String digits) {
        try {
            int n = Integer.parseInt(digits);
            return n > 0 ? n : null;
        } catch (NumberFormatException t) {
            return null;
        }
    }
}
