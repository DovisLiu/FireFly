package com.firefly.tv.utils;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 选集显示名清洗（mobile 共享，TV 侧不连带；TV 用 leanback 源集内的同名 util）。
 * stripSizeAndExt＝β31 A4 的下沉两步；episodeLabel／episodeNumber＝β35 模块 B 的四步与集号解析，
 * 供选集卡两处、历史/收藏角标（模块 A）共用同一把尺，不留第二套口径。
 */
public final class EpisodeNameUtil {

    private static final Pattern SIZE = Pattern.compile("^\\[\\d+(\\.\\d+)?(GB|MB)\\]\\s*");
    private static final Pattern EXT = Pattern.compile("(?i)\\.(mkv|mp4|mp3|avi|ts|flv|rmvb|mov|wmv)$");
    private static final Pattern NON_FEATURE = Pattern.compile(
            "(?i)(预告|花絮|特别篇|彩蛋|幕后|访谈|主题曲|片头|片尾|OST|TRAILER|SPOILER|MV|SP(?=\\d)|PV(?=\\d))");
    // SxxExx 优先；(?i) 下 s 与数字两侧都是 word 字符，\\bE 在 "S01E02" 里不成立，只能靠先匹配本条来让位。
    private static final Pattern SEASON_EPISODE = Pattern.compile("(?i)S\\d{1,2}E(\\d{1,3})");
    // SP／PV 用 (?=\\d) 前瞻而不是 \\b：(?i) 下 "sp01" 的 p|0 两侧都是 word 字符，\\b 不成立。
    private static final Pattern EP_MARK = Pattern.compile("(?i)(?:EP|第|\\bE)\\s*(\\d{1,3})");

    private EpisodeNameUtil() {
    }

    public static String stripSizeAndExt(String name) {
        if (name == null || name.isEmpty()) return "";
        String stripped = SIZE.matcher(name).replaceFirst("");
        stripped = EXT.matcher(stripped).replaceFirst("");
        return stripped.trim();
    }

    /** 四步裁剪：剥前缀扩展名→非正片保留剥后名→SxxExx 优先取集号→回落剥后名（不猜号、E00 不造号）。 */
    public static String episodeLabel(String name) {
        String stripped = stripSizeAndExt(name);
        if (stripped.isEmpty()) return name == null ? "" : name;
        if (NON_FEATURE.matcher(stripped).find()) return stripped;
        Integer n = parseEpisode(stripped);
        return n == null ? stripped : "第" + n + "集";
    }

    /** 只解析集号（供角标拼「第N集」）：SxxExx 优先，再 EP／第／E 标记；解析不出返回 null。 */
    public static Integer episodeNumber(String name) {
        return parseEpisode(stripSizeAndExt(name));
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
