package com.firefly.tv.setting;

import com.firefly.tv.R;
import com.firefly.tv.utils.BackdropDiscovery;
import com.firefly.tv.utils.Formatters;
import com.firefly.tv.utils.ResUtil;
import com.github.catvod.utils.Prefers;

import java.time.LocalDate;

public class Setting {

    private static final int MIN_SITE_MODE = 0;
    private static final int MAX_SITE_MODE = 1;
    private static final int MIN_SYNC_MODE = 0;
    private static final int MAX_SYNC_MODE = 2;

    public static String getSwitch(boolean value) {
        return ResUtil.getString(value ? R.string.setting_on : R.string.setting_off);
    }

    /**
     * β19 / T-313（刘先生：「在点播里，增加一个预览的开关，控制在点播详情页是否进行静音预览播放
     * （现直播的设置里有此开关）」）——**照抄直播侧** `LiveSetting.isPreview()/putPreview()`（LiveSetting.java:40-46）：
     * 同一个键位风格、默认 true＝开（与现行为一致，判据②）、落 Prefers ⇒ 重启天然持久（判据⑤）。
     */
    public static boolean isVodPreview() {
        return Prefers.getBoolean("vod_preview", true);
    }

    public static void putVodPreview(boolean preview) {
        Prefers.put("vod_preview", preview);
    }

    /**
     * R72（TV 3.0.0-beta17，手测⑨-2）：右上角时钟显示开关——开/关，**默认开**（＝现行为，判据不空转）；
     * 同 isVodPreview 风格落 Prefers ⇒ 重启天然持久。关闭＝全站时钟 INVISIBLE（占位保留、布局不塌、
     * 右侧留白正常），生效点在 Clock 注册表复判，不需重启。键值本体零日志。
     */
    public static boolean isClockVisible() {
        return Prefers.getBoolean("clock_visible", true);
    }

    public static void putClockVisible(boolean visible) {
        Prefers.put("clock_visible", visible);
    }

    /**
     * 2.2.0-B1（SRS §4）＋B2 rev3：TV 详情页横版背景双源级联的两个设置键。模板仿 {@link #isVodPreview()}（:26-31），
     * 模式未设置默认 {@code tmdb}（rev3）、已设置但非法回落 {@code off}；两个 {@code put*} 末尾都触发
     * {@link BackdropDiscovery#notifyConfigChanged()}（代际 ++、清内存 LRU／负缓存／inflight、重置退避与
     * Key 池冷却；正缓存保留）。Key 只落本机 Prefers，不写日志。
     */
    public static String getBackdropMode() {
        String mode = Prefers.getString("backdrop_mode", BackdropDiscovery.MODE_TMDB);
        return BackdropDiscovery.MODE_TMDB.equals(mode) || BackdropDiscovery.MODE_DOUBAN.equals(mode)
                || BackdropDiscovery.MODE_OFF.equals(mode) ? mode : BackdropDiscovery.MODE_OFF;
    }

    public static void putBackdropMode(String mode) {
        Prefers.put("backdrop_mode", mode);
        BackdropDiscovery.notifyConfigChanged();
    }

    /**
     * R47（TV 3.0.0-beta5，首页轮播 v4 定案）＋R78（beta20 首页大修 §4）：轮播来源三选项
     * **off/recommend/history，默认 recommend（推荐）**。旧存储值 {@code keep}（收藏轮播随首页收藏容器
     * 退役）读取时**自动迁移映射为 recommend 并回写**，不落非法态；非法值同样回落默认（R130＝history）。
     * 与横版海报联动在 UI/装配侧收口：{@code backdrop_mode=off} 时轮播**强制关**（本键不改写、所选项保留，
     * 恢复横版海报后自然生效）。
     */
    public static final String HERO_OFF = "off";
    public static final String HERO_RECOMMEND = "recommend";
    public static final String HERO_HISTORY = "history";
    /** R78：仅存作旧值迁移比对（UI 不再有收藏轮播选项，首页不再有收藏容器）。 */
    public static final String HERO_KEEP = "keep";

    public static String getHomeHeroMode() {
        // R130（round130-项②）：全新安装默认由「recommend」改「history」（刘先生规格 §2.2）；
        // 已存 recommend/history/off 逐字保持原值；旧 keep 迁移语义沿 R78 不动＝随改版非放宽。
        String mode = Prefers.getString("home_hero_mode", HERO_HISTORY);
        if (HERO_KEEP.equals(mode)) {          // R78（§4）：旧「收藏轮播」值读取即迁移为推荐（回写落盘）
            Prefers.put("home_hero_mode", HERO_RECOMMEND);
            return HERO_RECOMMEND;
        }
        return HERO_OFF.equals(mode) || HERO_HISTORY.equals(mode) || HERO_RECOMMEND.equals(mode) ? mode : HERO_HISTORY;
    }

    public static void putHomeHeroMode(String mode) {
        if (!HERO_OFF.equals(mode) && !HERO_HISTORY.equals(mode) && !HERO_RECOMMEND.equals(mode)) return;
        Prefers.put("home_hero_mode", mode);
    }

    public static String getBackdropTmdbKey() {
        String key = Prefers.getString("backdrop_tmdb_key", "");
        return key == null ? "" : key;
    }

    public static void putBackdropTmdbKey(String key) {
        Prefers.put("backdrop_tmdb_key", key);
        BackdropDiscovery.notifyConfigChanged();
    }

    public static String getDoh() {
        return Prefers.getString("doh");
    }

    public static void putDoh(String doh) {
        Prefers.put("doh", doh);
    }

    public static String getUa() {
        return Prefers.getString("ua");
    }

    public static void putUa(String ua) {
        Prefers.put("ua", ua);
    }

    public static String getKeyword() {
        return Prefers.getString("keyword");
    }

    public static void putKeyword(String keyword) {
        Prefers.put("keyword", keyword);
    }

    public static String getHot() {
        return Prefers.getString("hot");
    }

    public static void putHot(String hot) {
        Prefers.put("hot", hot);
    }

    // 心跳上报：uuid 首启随机生成终身跟随；成功日期与尝试次数按设备本地自然日门控。
    public static String getUuid() {
        return Prefers.getString("report_uuid");
    }

    public static void putUuid(String uuid) {
        Prefers.put("report_uuid", uuid);
    }

    public static long getLastPing() {
        return Prefers.getLong("report_last_ping", 0L);
    }

    public static void putLastPing(long time) {
        Prefers.put("report_last_ping", time);
    }

    public static String getLastSuccessDate() {
        return Prefers.getString("report_last_success_date");
    }

    public static void putLastSuccessDate(String date) {
        Prefers.put("report_last_success_date", date);
    }

    public static String getAttemptDate() {
        return Prefers.getString("report_attempt_date");
    }

    public static void putAttemptDate(String date) {
        Prefers.put("report_attempt_date", date);
    }

    public static int getAttemptCount() {
        return Prefers.getInt("report_attempt_count", 0);
    }

    public static void putAttemptCount(int count) {
        Prefers.put("report_attempt_count", count);
    }

    public static void putReportAttempt(String date, int count) {
        Prefers.getPrefers().edit()
                .putString("report_attempt_date", date)
                .putInt("report_attempt_count", count)
                .commit();
    }

    public static void putReportSuccess(long time, String date) {
        Prefers.getPrefers().edit()
                .putLong("report_last_ping", time)
                .putString("report_last_success_date", date)
                .putString("report_attempt_date", date)
                .putInt("report_attempt_count", 0)
                .commit();
    }

    // 外观模式：0 跟随系统 / 1 浅色 / 2 深色
    public static final int MODE_SYSTEM = 0;
    public static final int MODE_LIGHT = 1;
    public static final int MODE_DARK = 2;

    public static int getThemeMode() {
        return Math.clamp(Prefers.getInt("theme_mode", MODE_SYSTEM), MODE_SYSTEM, MODE_DARK);
    }

    public static void putThemeMode(int mode) {
        Prefers.put("theme_mode", Math.clamp(mode, MODE_SYSTEM, MODE_DARK));
    }

    public static int getSiteMode() {
        return Math.clamp(Prefers.getInt("site_mode"), MIN_SITE_MODE, MAX_SITE_MODE);
    }

    public static void putSiteMode(int mode) {
        Prefers.put("site_mode", Math.clamp(mode, MIN_SITE_MODE, MAX_SITE_MODE));
    }

    public static int getSyncMode() {
        return Math.clamp(Prefers.getInt("sync_mode"), MIN_SYNC_MODE, MAX_SYNC_MODE);
    }

    public static void putSyncMode(int mode) {
        Prefers.put("sync_mode", Math.clamp(mode, MIN_SYNC_MODE, MAX_SYNC_MODE));
    }

    public static boolean isIncognito() {
        return Prefers.getBoolean("incognito");
    }

    public static void putIncognito(boolean incognito) {
        Prefers.put("incognito", incognito);
    }

    public static boolean getUpdate() {
        return Prefers.getBoolean("update", true);
    }

    public static void putUpdate(boolean update) {
        Prefers.put("update", update);
    }


    public static boolean isAdblock() {
        return Prefers.getBoolean("adblock", true);
    }

    public static void putAdblock(boolean adblock) {
        Prefers.put("adblock", adblock);
    }

    public static boolean isZhuyin() {
        return Prefers.getBoolean("zhuyin");
    }

    public static void putZhuyin(boolean zhuyin) {
        Prefers.put("zhuyin", zhuyin);
    }

    // TV 搜索键盘：拼音选字模式（字母累积出汉字候选）与直接输入模式切换
    public static boolean isKbPinyin() {
        return Prefers.getBoolean("kbPinyin");
    }

    public static void putKbPinyin(boolean enabled) {
        Prefers.put("kbPinyin", enabled);
    }

    // 迁移公告：最后已知阶段（拉取成功即持久化，断网兜底）
    public static int getNoticeStage() {
        return Prefers.getInt("noticeStage", 0);
    }

    public static void putNoticeStage(int stage) {
        Prefers.put("noticeStage", stage);
    }

    // 迁移公告：提示阶段（stage=1）当日是否已弹过
    public static boolean isNoticeShownToday() {
        return Prefers.getString("noticeDay").equals(LocalDate.now().format(Formatters.DATE));
    }

    public static void putNoticeShownToday() {
        Prefers.put("noticeDay", LocalDate.now().format(Formatters.DATE));
    }

    // 迁移公告：首次安装弹窗（stage=4）是否已弹过（弹过永久记住，不再弹）
    public static boolean isNoticeFirstShown() {
        return Prefers.getBoolean("noticeFirstShown");
    }

    public static void putNoticeFirstShown() {
        Prefers.put("noticeFirstShown", true);
    }

    // R130（round130-项③.1）：stage=4 一次性活动按 noticeId 判重的已弹标识（String，默认空）；
    // 判重只看本键——与 noticeFirstShown 解耦＝已看过旧版无 id 寄语（noticeFirstShown=true）的
    // 用户升级后仍能收到首个带 noticeId 活动（规格 §1.4）
    public static String getNoticeShownId() {
        return Prefers.getString("noticeShownId", "");
    }

    public static void putNoticeShownId(String id) {
        Prefers.put("noticeShownId", id);
    }
}
