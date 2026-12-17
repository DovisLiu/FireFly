package com.firefly.tv.bean;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class EpisodeOrder {

    private static final Pattern SXXE = Pattern.compile("(?i)(?:^|[^a-z0-9])s\\d{1,2}e(\\d{1,4})(?!\\d)");
    private static final Pattern CN_EPISODE = Pattern.compile("第\\s*(\\d{1,4})\\s*[集话話期]");
    private static final Pattern EP = Pattern.compile("(?i)(?:^|[^a-z0-9])(?:ep|e)[\\s._-]*(\\d{1,4})(?!\\d)");
    private static final Pattern NUMBERED_CN = Pattern.compile("(?:^|[^0-9])(\\d{1,4})\\s*[集话話期]");
    private static final Pattern QUALITY_ONLY = Pattern.compile("(?i)^\\s*\\d{1,4}\\s*\\.?\\s*(?:4k|8k|2160p|1080p|720p|576p|480p|360p)\\s*$");
    private static final Pattern QUALITY_NUMBER = Pattern.compile("(?i)^\\s*(?:(?:\\d{3,4}[pk]|4k|8k|sdr|hdr10\\+?|高码率|hevc|avc)[\\s._-]*)+(\\d{1,4})(?!\\d|\\s*\\.\\d|\\s*[kmgt]i?b\\b|[a-z])");
    private static final Pattern PURE_NUMBER = Pattern.compile("^\\s*0*(\\d{1,4})\\s*$");
    // β12 P2 ＋ β13 O1：「片名（可带年份）＋分隔符＋1～2 位集号」尾随形态，分隔符扩到点号（老友记.10）。
    // 年份／分辨率／编码位数为 3～4 位，天然不在本档；小数、「年.月」与日期形态在 findTrailing 里逐条排除。
    private static final Pattern TRAILING_EPISODE = Pattern.compile("(?s)^(.+?[\\s._-])(\\d{1,2})$");
    // β13 O2：日期形态（2026-01-15／2026.01.15／2026/01/15）——模糊档命中的数字若是其组成部分就不算集号。
    private static final Pattern DATE = Pattern.compile("(?<!\\d)\\d{4}[-/.]\\d{1,2}[-/.]\\d{1,2}(?!\\d)");
    // β13 O1：「年.月」收尾形态（Some.Show.2019.03），配 group2 ≤ 12 一起判。
    private static final Pattern YEAR_MONTH_TAIL = Pattern.compile("(?:19|20)\\d{2}[./-]$");
    private static final Pattern SIZE_PREFIX = Pattern.compile("(?i)^\\[\\s*\\d+(?:\\.\\d+)?\\s*[kmgt]i?b\\s*\\]");
    private static final Pattern MEDIA_EXTENSION = Pattern.compile("(?i)\\.(?:mkv|mp4|mp3|avi|ts|flv|rmvb|mov|wmv)$");
    private static final Pattern LEADING_SEPARATORS = Pattern.compile("^[\\s._-]+");

    private EpisodeOrder() {
    }

    public static int parseNumber(String name) {
        if (name == null) return -1;
        String normalized = normalizeName(name);
        if (normalized.isEmpty() || QUALITY_ONLY.matcher(normalized).matches()) return -1;
        // β13 O3：非正片名（预告／花絮／特别篇／SP／PV…）整名命中非正片段即不取号；词表与两套显示 util 同源。
        if (EpisodeMarkers.isNonFeatureForNumbering(normalized)) return -1;
        int number = find(SXXE, normalized);
        if (number == -1) number = find(CN_EPISODE, normalized);
        if (number == -1) number = find(EP, normalized);
        if (number == -1) number = find(NUMBERED_CN, normalized);
        // β13 O2：后三档是「模糊兜底」，命中的数字要过日期判定；显式档（上面四条）不受影响。
        if (number == -1) number = findFuzzy(QUALITY_NUMBER, 1, normalized);
        if (number == -1) number = findTrailing(normalized);
        if (number == -1) number = findFuzzy(PURE_NUMBER, 1, normalized);
        return number >= 1900 && number <= 2099 && !hasExplicitMarker(normalized) ? -1 : number;
    }

    /** β13 O2：模糊兜底档取号——命中的数字落在名称内的日期形态片段里，按日期算，不取号。 */
    private static int findFuzzy(Pattern pattern, int group, String text) {
        Matcher matcher = pattern.matcher(text);
        if (!matcher.find()) return -1;
        return insideDate(text, matcher.start(group), matcher.end(group)) ? -1 : positive(matcher.group(group));
    }

    /** β13 O1：尾随集号档——排除小数尾巴（{@code 12.5}）、「年.月」收尾（{@code Show.2019.03}）与日期形态（{@code 2026-01-15}）。 */
    private static int findTrailing(String text) {
        Matcher matcher = TRAILING_EPISODE.matcher(text);
        if (!matcher.matches()) return -1;
        String head = matcher.group(1);
        if (isDecimalTail(head) || isYearMonth(head, matcher.group(2))) return -1;
        if (insideDate(text, matcher.start(2), matcher.end(2))) return -1;
        return positive(matcher.group(2));
    }

    /** {@code 疾风劲草 12.5} 的小数尾巴：小数点紧跟数字 ⇒ 那是数值的一部分，不是集号分隔符。 */
    private static boolean isDecimalTail(String head) {
        int length = head.length();
        if (length < 2 || head.charAt(length - 1) != '.') return false;
        char before = head.charAt(length - 2);
        return before >= '0' && before <= '9';
    }

    /** 年.月形态：前段以四位年＋分隔符收尾，且尾号 ≤ 12（月）。 */
    private static boolean isYearMonth(String head, String digits) {
        int number = positive(digits);
        return number >= 1 && number <= 12 && YEAR_MONTH_TAIL.matcher(head).find();
    }

    private static boolean insideDate(String text, int start, int end) {
        if (start < 0 || end <= start) return false;
        Matcher dates = DATE.matcher(text);
        while (dates.find()) if (start >= dates.start() && end <= dates.end()) return true;
        return false;
    }

    private static String normalizeName(String name) {
        String normalized = SIZE_PREFIX.matcher(name.trim()).replaceFirst("").trim();
        normalized = MEDIA_EXTENSION.matcher(normalized).replaceFirst("").trim();
        return LEADING_SEPARATORS.matcher(normalized).replaceFirst("").trim();
    }

    private static boolean hasExplicitMarker(String name) {
        return SXXE.matcher(name).find() || CN_EPISODE.matcher(name).find()
                || EP.matcher(name).find() || NUMBERED_CN.matcher(name).find();
    }

    private static int find(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        return matcher.find() ? positive(matcher.group(1)) : -1;
    }

    private static int positive(String value) {
        try {
            int number = Integer.parseInt(value);
            return number > 0 ? number : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    public static OrderResult sort(List<Episode> episodes, boolean reversed) {
        List<Episode> source = new ArrayList<>(episodes);
        boolean numbered = source.stream().anyMatch(episode -> episode.getNumber() > 0);
        List<Episode> result = new ArrayList<>(source);
        if (numbered) {
            result.sort(Comparator.comparingInt((Episode episode) -> episode.getNumber() > 0 ? 0 : 1)
                    .thenComparingInt(Episode::getNumber));
        }
        if (reversed) java.util.Collections.reverse(result);
        List<Position> positions = new ArrayList<>();
        java.util.Map<Episode, Integer> originalPositions = new java.util.IdentityHashMap<>();
        for (int i = 0; i < source.size(); i++) originalPositions.put(source.get(i), i);
        for (int sortedPosition = 0; sortedPosition < result.size(); sortedPosition++) {
            Episode episode = result.get(sortedPosition);
            positions.add(new Position(episode.getNumber(), originalPositions.get(episode), sortedPosition));
        }
        return new OrderResult(result, numbered ? "number" : "source", reversed, positions);
    }

    public static MatchResult resolve(List<Episode> episodes, String url, String name, int number, boolean unique) {
        if (episodes == null || episodes.isEmpty()) return MatchResult.miss("empty_episodes");
        if (url != null && !url.isEmpty()) {
            List<Episode> matches = new ArrayList<>();
            for (Episode episode : episodes) if (url.equals(episode.getUrl())) matches.add(episode);
            MatchResult result = resolveMatches(matches, "url", unique);
            if (result.found() || result.fallbackReason().endsWith("_ambiguous")) return result;
        }
        if (name != null && !name.isEmpty()) {
            List<Episode> matches = new ArrayList<>();
            for (Episode episode : episodes) if (name.equals(episode.getName())) matches.add(episode);
            MatchResult result = resolveMatches(matches, "name", unique);
            if (result.found() || result.fallbackReason().endsWith("_ambiguous")) return result;
        }
        if (number > 0) {
            List<Episode> matches = new ArrayList<>();
            for (Episode episode : episodes) if (episode.getNumber() == number) matches.add(episode);
            return resolveMatches(matches, "number", unique);
        }
        return MatchResult.miss(name == null || name.isEmpty() ? "identity_missing" : "number_missing");
    }

    private static MatchResult resolveMatches(List<Episode> matches, String mode, boolean unique) {
        if (matches.size() == 1) return MatchResult.hit(matches.get(0), mode, false, "");
        if (matches.size() > 1) {
            if (unique) return MatchResult.miss(mode + "_ambiguous");
            Episode sourceFirst = matches.get(0);
            for (int i = 1; i < matches.size(); i++) {
                if (matches.get(i).getIndex() < sourceFirst.getIndex()) sourceFirst = matches.get(i);
            }
            return MatchResult.hit(sourceFirst, mode, true, "");
        }
        return MatchResult.miss(mode + "_not_found");
    }

    public static MatchResult inherit(Episode from, List<Episode> episodes) {
        if (from == null) return MatchResult.miss("from_episode_missing");
        return resolve(episodes, from.getUrl(), from.getName(), from.getNumber(), false);
    }

    public static MatchResult selectedOrFirst(List<Episode> episodes) {
        if (episodes == null || episodes.isEmpty()) return MatchResult.miss("empty_episodes");
        for (Episode episode : episodes) if (episode.isSelected()) return MatchResult.hit(episode, "selected", false, "");
        return MatchResult.hit(episodes.get(0), "first", false, "no_selected_episode");
    }

    public static FlagMatch resolveHistory(List<Flag> flags, String preferredFlag, String url, String name, int number) {
        if (flags == null || flags.isEmpty()) return new FlagMatch(-1, null, MatchResult.miss("empty_flags"));
        Flag preferred = null;
        int preferredIndex = -1;
        if (preferredFlag != null && !preferredFlag.isEmpty()) {
            for (int i = 0; i < flags.size(); i++) {
                if (preferredFlag.equals(flags.get(i).getFlag())) {
                    preferred = flags.get(i);
                    preferredIndex = i;
                    break;
                }
            }
        }
        if (preferred != null) {
            MatchResult match = resolve(preferred.getEpisodes(), url, name, number, true);
            if (match.found()) return new FlagMatch(preferredIndex, match.episode(), match);
            if (match.fallbackReason().endsWith("_ambiguous")) return new FlagMatch(preferredIndex, null, match);
        }
        List<Episode> all = new ArrayList<>();
        for (Flag flag : flags) all.addAll(flag.getEpisodes());
        MatchResult compatible = resolve(all, url, name, number, true);
        if (!compatible.found()) return new FlagMatch(-1, null, compatible);
        for (int i = 0; i < flags.size(); i++) {
            for (Episode episode : flags.get(i).getEpisodes()) {
                if (episode == compatible.episode()) return new FlagMatch(i, episode, compatible);
            }
        }
        return new FlagMatch(-1, null, MatchResult.miss("episode_owner_missing"));
    }

    public static MatchResult defaultForNewHistory(List<Episode> episodes, String flag, String url, String name) {
        if ((flag != null && !flag.isEmpty()) || (url != null && !url.isEmpty()) || (name != null && !name.isEmpty())) {
            return MatchResult.miss("history_unresolved");
        }
        return selectedOrFirst(episodes);
    }

    public record OrderResult(List<Episode> episodes, String orderMode, boolean reversed, List<Position> positions) {
    }

    public record Position(int number, int originalPosition, int sortedPosition) {
    }

    public record FlagMatch(int flagIndex, Episode episode, MatchResult match) {
        public boolean found() {
            return episode != null;
        }
    }

    public record MatchResult(Episode episode, String matchMode, boolean ambiguous, String fallbackReason) {
        public static MatchResult hit(Episode episode, String mode, boolean ambiguous, String reason) {
            return new MatchResult(episode, mode, ambiguous, reason);
        }

        public static MatchResult miss(String reason) {
            return new MatchResult(null, "none", false, reason);
        }

        public boolean found() {
            return episode != null;
        }
    }
}
