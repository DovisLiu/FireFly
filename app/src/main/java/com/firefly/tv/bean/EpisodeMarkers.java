package com.firefly.tv.bean;

import java.util.regex.Pattern;

/**
 * β13：非正片（预告／花絮／特别篇／SP／PV…）判定的唯一真源。
 * <p>{@code EpisodeOrder}（取号）与两套 {@code com.firefly.tv.utils.EpisodeNameUtil}（显示）都走这里，
 * 词表与分段口径不再有三份可各自漂移的拷贝——{@code main} 不能引用 flavor 类，故核心必须落在 main。
 * <p>两个入口的分工：
 * <ul>
 *   <li>{@link #isNonFeature(String)}＝β7 原口径，显示链专用，语义一字未改（改它等于改 {@code episodeLabel}）。</li>
 *   <li>{@link #isNonFeatureForNumbering(String)}＝β13 取号口径，<b>分段判</b>但各词族档位不同：中文词保留 β7 的
 *       「整段匹配或短段（≤8 码位）包含」，拉丁缩写（OST／TRAILER／SPOILER／MV）与段级 SP／PV（含空格分开的
 *       {@code SP 03}、括号包裹的 {@code [PV] 02}）<b>只认整段</b>。取号比显示严，是因为误取号会外溢到排序、
 *       换线继承与历史角标，而显示回落全名没有副作用；严只能加在「整段」维度——C 走查实测拉丁子串包含会把
 *       {@code Lost}／{@code Ghost}／{@code Boston}（含 {@code ost}）与 {@code MVP}（含 {@code mv}）误判成非正片。</li>
 * </ul>
 */
public final class EpisodeMarkers {

    /**
     * 非正片词表（扩充只改这一行，{@code (?i)} 已覆盖大小写）。β7 原样：SP／PV 必须写成<b>消耗数字</b>的
     * {@code SP\\d{1,3}}／{@code PV\\d{1,3}}——判定走整段 {@code matches()}，β6 用的 {@code (?=\\d)} 前瞻只看不吃字符，
     * {@code SP01} 整段永远过不了 {@code matches()} ⇒ 全漏判并被套成「第N集」；{@code \\b} 同样不可用：
     * {@code (?i)} 下 {@code sp01} 的 p|0 两侧都是 word 字符 ⇒ {@code \\b} 不成立。
     */
    private static final Pattern NON_FEATURE = Pattern.compile(
            "(?i)(预告|花絮|特别篇|彩蛋|幕后|访谈|主题曲|片头|片尾|OST|TRAILER|SPOILER|MV|SP\\d{1,3}|PV\\d{1,3})");
    /** β13 O3：段级 SP／PV——整段就是 SP／PV，数字可有可无（接住 {@code SP 03} 与 {@code SP03} 两种形态）。 */
    private static final Pattern SP_PV_SEGMENT = Pattern.compile("(?i)^(?:SP|PV)(?:\\d{1,3})?$");
    /**
     * β13 C-3：取号口径的中文词表——沿用 β7 的「整段匹配 <b>或</b> 短段（≤8 码位）包含」两档，
     * {@code 下集预告}／{@code 花絮特辑}／{@code 预告片} 靠包含档命中。
     */
    private static final Pattern CN_MARKER = Pattern.compile("预告|花絮|特别篇|彩蛋|幕后|访谈|主题曲|片头|片尾");
    /**
     * β13 C-3：取号口径的拉丁缩写表——<b>只认整段</b>（含剥离括号等非字词后的整段），不得用短段 {@code find()} 包含。
     * <p>β7 的包含档在 {@code OST}／{@code MV} 这类拉丁缩写上是错的：{@code Lost}／{@code Ghost}／{@code Boston}
     * 含子串 {@code ost}、{@code MVP} 含 {@code mv}，整名会被判成非正片而丢号（β12 这些都能取到集号）。
     * {@code SP}／{@code PV} 带数字的形态由 {@link #SP_PV_SEGMENT} 负责，故此处不必再列。显示口径不受影响。
     */
    private static final Pattern LATIN_MARKER = Pattern.compile("(?i)^(?:OST|TRAILER|SPOILER|MV)$");
    /** 分段口径：空白／下划线／连字符成段，以及不夹在数字之间的 {@code .}。 */
    private static final Pattern SEPARATORS = Pattern.compile("[\\s_-]+|(?<![0-9])\\.(?![0-9])");
    /** 剥离段内非字词字符（{@code [PV]}／{@code 【PV】}），只留字母、数字与中日韩字符再比 SP／PV。 */
    private static final Pattern NON_WORD = Pattern.compile("[^0-9A-Za-z\\u4e00-\\u9fa5]+");
    /**
     * 短段包含档的段长上限：短修饰段（花絮特辑／下集预告／SP01）按包含命中，长句段
     * （如「完整版未删减带更多幕后片段花絮彩蛋」）仍算正片——「整串 find」收紧为「分段判」是 β7 定的，勿退回去。
     */
    private static final int SEGMENT_MAX = 8;

    private EpisodeMarkers() {
    }

    /** β7 显示口径：整段等于关键词，或短段（≤8 码位）包含关键词。 */
    public static boolean isNonFeature(String name) {
        if (name == null || name.isEmpty()) return false;
        for (String segment : SEPARATORS.split(name)) {
            if (segment.isEmpty()) continue;
            if (NON_FEATURE.matcher(segment).matches()) return true;
            if (segment.codePointCount(0, segment.length()) <= SEGMENT_MAX
                    && NON_FEATURE.matcher(segment).find()) return true;
        }
        return false;
    }

    /**
     * β13 取号口径（C 走查后收紧）：中文词＝整段匹配或短段（≤8 码位）包含；拉丁缩写与段级 SP／PV＝<b>只认整段</b>
     * （先剥掉括号等非字词字符再比）。取号比显示严，是因为误取号会外溢到排序、换线继承与历史角标；
     * 但「严」只能加在<b>整段</b>维度上，不能靠子串包含——否则 {@code Lost 01} 这类英文片名会被 {@code ost} 吃掉。
     */
    public static boolean isNonFeatureForNumbering(String name) {
        if (name == null || name.isEmpty()) return false;
        for (String segment : SEPARATORS.split(name)) {
            if (segment.isEmpty()) continue;
            if (CN_MARKER.matcher(segment).matches()) return true;
            if (segment.codePointCount(0, segment.length()) <= SEGMENT_MAX
                    && CN_MARKER.matcher(segment).find()) return true;
            String core = stripWrappers(segment);
            if (LATIN_MARKER.matcher(core).matches()) return true;
            if (SP_PV_SEGMENT.matcher(core).matches()) return true;
        }
        return false;
    }

    /** 分隔符归一（显示链回落全名与角标拼串共用，避免两处各写一份替换规则）。 */
    public static String normalizeSegments(String value) {
        return SEPARATORS.matcher(value).replaceAll(" ").trim();
    }

    private static String stripWrappers(String segment) {
        return NON_WORD.matcher(segment).replaceAll("");
    }
}
