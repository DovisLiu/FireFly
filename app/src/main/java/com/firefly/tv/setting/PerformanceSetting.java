package com.firefly.tv.setting;

import com.github.catvod.utils.Prefers;

public final class PerformanceSetting {

    public static boolean isLightweight() {
        return Prefers.getBoolean("perf_lightweight");
    }

    public static void putLightweight(boolean enabled) {
        Prefers.put("perf_lightweight", enabled);
    }

    public static boolean isAdaptiveDowngrade() {
        return Prefers.getBoolean("perf_adaptive_downgrade");
    }

    public static void putAdaptiveDowngrade(boolean enabled) {
        Prefers.put("perf_adaptive_downgrade", enabled);
    }

    public static boolean isForceHighest() {
        return Prefers.getBoolean("perf_force_highest", true);
    }

    public static void putForceHighest(boolean enabled) {
        Prefers.put("perf_force_highest", enabled);
    }

    public static boolean isDecodeRetry() {
        return Prefers.getBoolean("perf_decode_retry", true);
    }

    public static void putDecodeRetry(boolean enabled) {
        Prefers.put("perf_decode_retry", enabled);
    }

    public static boolean isAutoSwitchEngine() {
        return Prefers.getBoolean("perf_auto_switch_engine");
    }

    public static void putAutoSwitchEngine(boolean enabled) {
        Prefers.put("perf_auto_switch_engine", enabled);
    }

    public static boolean isFrameRateMatching() {
        return Prefers.getBoolean("perf_frame_rate_matching");
    }

    public static void putFrameRateMatching(boolean enabled) {
        Prefers.put("perf_frame_rate_matching", enabled);
    }

    public static boolean isAudioDecoderFallback() {
        return Prefers.getBoolean("perf_audio_decoder_fallback", true);
    }

    public static void putAudioDecoderFallback(boolean enabled) {
        Prefers.put("perf_audio_decoder_fallback", enabled);
    }

    public static boolean isDecoderPrewarm() {
        return Prefers.getBoolean("perf_decoder_prewarm");
    }

    public static void putDecoderPrewarm(boolean enabled) {
        Prefers.put("perf_decoder_prewarm", enabled);
    }
}
