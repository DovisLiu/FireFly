package com.firefly.tv.utils;

import com.firefly.tv.BuildConfig;
import com.firefly.tv.setting.Setting;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;

/**
 * 2.2.0-B2 rev3（新 SRS §0.1-3／§0.2）：TMDB 三槽 Key 解析——手填优先、内置双 Key 互备、失败回落不跳过 TMDB。
 * <p>
 * 纪律：CatTV 为 AGPL-3.0，本类只借机制与参数（冷却档位/随机起用/粘槽），逐行 Java 自行实现；
 * Key 明文只存 BuildConfig 常量与内存，本类任何方法不打 Key、不落盘、不进日志（对外仅暴露槽位名）。
 * <p>
 * 规则（SRS 为准，覆盖机制参考文档）：
 * · 候选顺序＝custom（未冷却）→ 粘滞内置槽 → 另一内置槽（同层内依次试，手填失败不跳豆瓣）；
 * · 401/403→该槽冷却 10min；429→该槽冷却 60s；超时/网络/5xx→不长冷却、不改粘槽（仅本次切另一把重试一次）；
 * · 长冷却才把粘滞槽切到对面；两把内置都不可用才 {@link BackdropDiscovery#markTmdbBackoff()} 全局 60s；
 * · 单把失败绝不触发全局退避；手填 Key 冷却同理；{@link #reset()}（配置变更/改 Key）清全部冷却并重新随机。
 */
public final class TmdbKeyPool {

    public static final String SLOT_A = "A";
    public static final String SLOT_B = "B";
    public static final String SLOT_CUSTOM = "custom";

    private static final long AUTH_FAIL_COOLDOWN_MS = 10 * 60 * 1000L;   // 401/403
    private static final long RATE_LIMIT_COOLDOWN_MS = 60 * 1000L;       // 429

    /** 一个候选 Key：槽位名＋值。值只在本对象与调用线程内存活，不进日志。 */
    public static final class Ref {
        public final String slot;
        public final String key;

        Ref(String slot, String key) {
            this.slot = slot;
            this.key = key;
        }
    }

    private static final String KEY_A = safe(BuildConfig.FIREFLY_DEFAULT_TMDB_KEY);
    private static final String KEY_B = safe(BuildConfig.FIREFLY_DEFAULT_TMDB_KEY_B);

    private static volatile String sStickySlot;              // "A"/"B"，进程首次随机；null＝未定
    private static volatile long sACoolUntil;
    private static volatile long sBCoolUntil;
    private static volatile long sCustomCoolUntil;
    // R93（追加 11）→R95 改判（N11 真机零生效根因修）：旧口径「连续 ≥2 次连接失败、成功一次清零」
    // 被 r94 实测证伪——use 行 http=0 是占位（state=use 固定打 0，非失败），真实 state=fail 仅零星
    // 2 行且被中间正常返回/成功 miss 反复清零＝熔断永不达阈。新口径＝**时间窗**记账：
    // · http=0 传输失败按时间戳入窗（60s 窗，自然老化），窗内 ≥2 笔即熔断开 cool＝全局跳过 TMDB 层
    //   （candidates() 空表＝直接走缓存/豆瓣/降级、不等待、不写负缓存——cleanMiss=false 沿律不动）；
    // · 孤立成功/miss **不清窗**（防「fail→ok→fail」风暴零熔断）；成功 miss 不记故障（网络成功≠失败）；
    // · 冷却 60s×窗内笔数、封顶 10min；冷却期满后任一 TMDB 请求真正送达＝recover（清窗清冷、单账）；
    // · 判定账只认 state=fail / tmdb pool state=cool|recover 行；所有入口（find/findLogo→find、
    //   TmdbMeta.fetchDetail/fetchPersonBio）统一 success/fail 记账。
    private static final java.util.ArrayDeque<Long> sConnFailTs = new java.util.ArrayDeque<>();
    private static volatile long sConnCoolUntil;
    private static final int CONN_FAIL_TRIP = 2;
    private static final long CONN_FAIL_WINDOW_MS = 60_000L;
    private static final long CONN_COOL_STEP_MS = 60_000L;
    private static final long CONN_COOL_MAX_MS = 600_000L;

    private TmdbKeyPool() {
    }

    private static String safe(String s) {
        return s == null ? "" : s.trim();
    }

    /** 内置槽是否有值（与冷却无关）——BackdropDialog 判「有可用 Key 才尝试 Logo」等场景用。 */
    public static boolean hasAnyConfigured() {
        return !Setting.getBackdropTmdbKey().trim().isEmpty() || !KEY_A.isEmpty() || !KEY_B.isEmpty();
    }

    /** 首次解析随机定粘滞槽（双把都在才随机；只有一把则粘那把）。 */
    private static String stickySlot() {
        String slot = sStickySlot;
        if (slot == null) {
            synchronized (TmdbKeyPool.class) {
                slot = sStickySlot;
                if (slot == null) {
                    boolean hasA = !KEY_A.isEmpty();
                    boolean hasB = !KEY_B.isEmpty();
                    slot = hasA && hasB ? (new SecureRandom().nextBoolean() ? SLOT_A : SLOT_B)
                            : (hasA ? SLOT_A : (hasB ? SLOT_B : SLOT_A));
                    sStickySlot = slot;
                }
            }
        }
        return slot;
    }

    /**
     * 本次 TMDB 层可用的 Key 序列（未冷却才入选）：custom → 粘滞内置 → 另一内置。
     * 返回空列表＝无可用 Key（层选择方跳过 TMDB，不等待、不打 error）。
     */
    public static List<Ref> candidates() {
        List<Ref> out = new ArrayList<>();
        long now = System.currentTimeMillis();
        if (now < sConnCoolUntil) return out;   // R93：传输层熔断期＝跳过 TMDB 层（不等待、不产 error、不写负缓存）
        String custom = Setting.getBackdropTmdbKey().trim();
        if (!custom.isEmpty() && now >= sCustomCoolUntil) out.add(new Ref(SLOT_CUSTOM, custom));
        String sticky = stickySlot();
        String firstKey = SLOT_A.equals(sticky) ? KEY_A : KEY_B;
        long firstCool = SLOT_A.equals(sticky) ? sACoolUntil : sBCoolUntil;
        String secondSlot = SLOT_A.equals(sticky) ? SLOT_B : SLOT_A;
        String secondKey = SLOT_A.equals(sticky) ? KEY_B : KEY_A;
        long secondCool = SLOT_A.equals(sticky) ? sBCoolUntil : sACoolUntil;
        if (!firstKey.isEmpty() && now >= firstCool) out.add(new Ref(sticky, firstKey));
        if (!secondKey.isEmpty() && now >= secondCool) out.add(new Ref(secondSlot, secondKey));
        return out;
    }

    /**
     * 槽位失败记账。http≤0＝超时/网络（不长冷却、不改粘槽，仅本次重试由调用方控制）；
     * 401/403→10min；429→60s；长冷却才把粘滞槽切对面；两把内置都不可用（含单把退化模式全空）才全局退避 60s。
     */
    public static void onKeyFailure(String slot, int http) {
        long now = System.currentTimeMillis();
        // R93→R95：连接层失败（http=0）按时间戳入窗判阈——与槽位无关（弱网非单 Key 问题），
        // custom 槽同计；窗内达阈＝开冷却＋账（无 Key/host 明文）。
        if (http == 0) {
            tripIfWindowFull(now);
        }
        long cd = http == 429 ? RATE_LIMIT_COOLDOWN_MS
                : (http == 401 || http == 403 ? AUTH_FAIL_COOLDOWN_MS : 0L);
        long until = cd > 0 ? now + cd : 0L;
        if (SLOT_CUSTOM.equals(slot)) {
            sCustomCoolUntil = until;
            return;
        }
        if (SLOT_A.equals(slot)) {
            sACoolUntil = Math.max(sACoolUntil, until);
            if (cd > 0) sStickySlot = SLOT_B;
        } else if (SLOT_B.equals(slot)) {
            sBCoolUntil = Math.max(sBCoolUntil, until);
            if (cd > 0) sStickySlot = SLOT_A;
        }
        long after = System.currentTimeMillis();
        boolean aDead = KEY_A.isEmpty() || after < sACoolUntil;   // 无值或冷却中＝不可用
        boolean bDead = KEY_B.isEmpty() || after < sBCoolUntil;
        if (aDead && bDead && (!KEY_A.isEmpty() || !KEY_B.isEmpty())) {
            BackdropDiscovery.markTmdbBackoff();   // 两把都不可用才全局 60s（单把失败不触发）
        }
    }

    /** 配置变更／改 Key：清全部冷却与粘滞，重新随机（SRS §0.1-3）。 */
    /**
     * R95（N11）：失败时间窗维护＋熔断判阈。同锁内完成老化/入窗/判阈/开冷（无外呼＝无死锁路）；
     * 孤立成功与成功 miss 均不进本窗＝绝不清窗。账 host-only（DetailLog 脱敏收口，本类零裸 Log）。
     */
    private static void tripIfWindowFull(long now) {
        synchronized (TmdbKeyPool.class) {
            while (!sConnFailTs.isEmpty() && now - sConnFailTs.peekFirst() > CONN_FAIL_WINDOW_MS) {
                sConnFailTs.pollFirst();
            }
            sConnFailTs.addLast(now);
            int n = sConnFailTs.size();
            if (n >= CONN_FAIL_TRIP && now >= sConnCoolUntil) {
                long cd = Math.min(CONN_COOL_STEP_MS * n, CONN_COOL_MAX_MS);
                sConnCoolUntil = now + cd;
                com.firefly.tv.bean.DetailLog.poolTransport("cool", n, cd);
            }
        }
    }

    /**
     * R93→R95 改判：任一 TMDB 请求传输层真正送达＝成功记账。**不再即时清零失败窗**
     * （旧「成功一次清零」＝fail→ok→fail 序列下熔断永不达阈的根因）；仅冷却期满后的首个
     * 送达执行恢复：清窗＋清冷＋recover 单账。
     */
    public static void onKeySuccess() {
        long until = sConnCoolUntil;
        if (until == 0L || System.currentTimeMillis() < until) return;   // 未熔断＝无账；冷却中＝尚不可恢复
        synchronized (TmdbKeyPool.class) {
            if (sConnCoolUntil != 0L && System.currentTimeMillis() >= sConnCoolUntil) {
                sConnCoolUntil = 0L;
                sConnFailTs.clear();
                com.firefly.tv.bean.DetailLog.poolTransport("recover", 0, 0);
            }
        }
    }

    public static void reset() {
        sConnCoolUntil = 0L;       // R95：配置重置同清传输层熔断（窗＋冷）
        synchronized (TmdbKeyPool.class) {
            sConnFailTs.clear();
        }
        sACoolUntil = 0L;
        sBCoolUntil = 0L;
        sCustomCoolUntil = 0L;
        sStickySlot = null;
    }
}
