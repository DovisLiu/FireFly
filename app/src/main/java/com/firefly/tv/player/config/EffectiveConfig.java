package com.firefly.tv.player.config;

import androidx.media3.exoplayer.DefaultLoadControl;

import com.firefly.tv.setting.DecodeSetting;
import com.firefly.tv.setting.PerformanceSetting;
import com.firefly.tv.setting.PlayerSetting;
import com.firefly.tv.setting.PreloadSetting;
import com.firefly.tv.setting.SpeedSetting;

import java.util.Objects;

public final class EffectiveConfig {

    public final boolean lightweight;
    public final boolean adaptiveDowngrade;
    public final boolean forceHighest;
    public final boolean decodeRetry;
    public final boolean autoSwitchEngine;
    public final boolean frameRateMatching;
    public final boolean audioDecoderFallback;
    public final boolean decoderPrewarm;
    public final boolean preloadEnabled;
    public final boolean nextEpisodePreloadEnabled;
    public final boolean tunneling;
    public final boolean preferAac;
    public final boolean audioPassthrough;
    public final boolean preferSoftwareAudio;
    public final boolean preferSoftwareVideo;
    public final int renderType;
    public final int engineType;
    public final int dolbyVisionOutputPolicy;
    public final int minBufferMs;
    public final int maxBufferMs;
    public final int bufferForPlaybackMs;
    public final int bufferForPlaybackAfterRebufferMs;
    public final int backBufferMs;
    public final int maxVideoWidth;
    public final int maxVideoHeight;
    public final int maxVideoBitrate;
    public final int maxVideoFrameRate;
    public final int maxAudioChannels;
    public final boolean skipSilence;
    public final boolean mpvGpuNext;
    public final boolean mpvVulkan;
    public final int preloadDurationSeconds;
    public final int preloadThreads;

    private EffectiveConfig(Builder b) {
        lightweight = b.lightweight;
        adaptiveDowngrade = b.adaptiveDowngrade;
        forceHighest = b.forceHighest;
        decodeRetry = b.decodeRetry;
        autoSwitchEngine = b.autoSwitchEngine;
        frameRateMatching = b.frameRateMatching;
        audioDecoderFallback = b.audioDecoderFallback;
        decoderPrewarm = b.decoderPrewarm;
        preloadEnabled = b.preloadEnabled;
        nextEpisodePreloadEnabled = b.nextEpisodePreloadEnabled;
        tunneling = b.tunneling;
        preferAac = b.preferAac;
        audioPassthrough = b.audioPassthrough;
        preferSoftwareAudio = b.preferSoftwareAudio;
        preferSoftwareVideo = b.preferSoftwareVideo;
        renderType = b.renderType;
        engineType = b.engineType;
        dolbyVisionOutputPolicy = b.dolbyVisionOutputPolicy;
        minBufferMs = b.minBufferMs;
        maxBufferMs = b.maxBufferMs;
        bufferForPlaybackMs = b.bufferForPlaybackMs;
        bufferForPlaybackAfterRebufferMs = b.bufferForPlaybackAfterRebufferMs;
        backBufferMs = b.backBufferMs;
        maxVideoWidth = b.maxVideoWidth;
        maxVideoHeight = b.maxVideoHeight;
        maxVideoBitrate = b.maxVideoBitrate;
        maxVideoFrameRate = b.maxVideoFrameRate;
        maxAudioChannels = b.maxAudioChannels;
        skipSilence = b.skipSilence;
        mpvGpuNext = b.mpvGpuNext;
        mpvVulkan = b.mpvVulkan;
        preloadDurationSeconds = b.preloadDurationSeconds;
        preloadThreads = b.preloadThreads;
    }

    public static EffectiveConfig fromCurrentSettings() {
        boolean lightweight = PerformanceSetting.isLightweight();
        boolean adaptive = PerformanceSetting.isAdaptiveDowngrade();
        boolean preload = !lightweight && PreloadSetting.isEnabled();
        boolean next = preload && PreloadSetting.isNextEpisodeEnabled();
        int buffer = PlayerSetting.getBuffer();
        Builder b = new Builder();
        b.lightweight = lightweight;
        b.adaptiveDowngrade = adaptive;
        b.forceHighest = !lightweight && !adaptive && PerformanceSetting.isForceHighest();
        b.decodeRetry = PerformanceSetting.isDecodeRetry();
        b.autoSwitchEngine = PerformanceSetting.isAutoSwitchEngine();
        b.frameRateMatching = PerformanceSetting.isFrameRateMatching();
        b.audioDecoderFallback = PerformanceSetting.isAudioDecoderFallback();
        b.decoderPrewarm = PerformanceSetting.isDecoderPrewarm() && next;
        b.preloadEnabled = preload;
        b.nextEpisodePreloadEnabled = next;
        b.tunneling = !lightweight && DecodeSetting.isTunnelingEnabled();
        b.preferAac = lightweight || DecodeSetting.isPreferAAC();
        b.audioPassthrough = !lightweight && DecodeSetting.isAudioPassThrough();
        b.preferSoftwareAudio = !lightweight && DecodeSetting.isAudioPrefer();
        b.preferSoftwareVideo = !lightweight && DecodeSetting.isVideoPrefer();
        b.renderType = lightweight ? PlayerSetting.RENDER_SURFACE : PlayerSetting.getRender();
        b.engineType = PlayerSetting.getEngine();
        b.dolbyVisionOutputPolicy = DecodeSetting.getDolbyVisionOutputPolicy();
        b.minBufferMs = lightweight ? 15000 : DefaultLoadControl.DEFAULT_MIN_BUFFER_MS * buffer;
        b.maxBufferMs = lightweight ? 30000 : DefaultLoadControl.DEFAULT_MAX_BUFFER_MS * buffer;
        b.bufferForPlaybackMs = lightweight ? 1000 : DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS;
        b.bufferForPlaybackAfterRebufferMs = lightweight ? 2500 : DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS;
        b.backBufferMs = lightweight ? 0 : 10000;
        b.maxVideoWidth = adaptive ? 1920 : -1;
        b.maxVideoHeight = adaptive ? 1080 : -1;
        b.maxVideoBitrate = adaptive ? 8_000_000 : -1;
        b.maxVideoFrameRate = adaptive ? 30 : -1;
        b.maxAudioChannels = adaptive ? 2 : -1;
        b.skipSilence = SpeedSetting.isSkipSilence();
        b.mpvGpuNext = PlayerSetting.isMpvGpuNext();
        b.mpvVulkan = PlayerSetting.isMpvVulkan();
        b.preloadDurationSeconds = PreloadSetting.getTimeSeconds();
        b.preloadThreads = PreloadSetting.getThreads();
        return new EffectiveConfig(b);
    }

    public boolean isDecoderPrewarmAllowed(boolean exo) {
        return decoderPrewarm && exo && preloadEnabled && nextEpisodePreloadEnabled;
    }

    public boolean hasAdaptiveVideoLimit() {
        return adaptiveDowngrade;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof EffectiveConfig)) return false;
        EffectiveConfig that = (EffectiveConfig) other;
        return lightweight == that.lightweight
                && adaptiveDowngrade == that.adaptiveDowngrade
                && forceHighest == that.forceHighest
                && decodeRetry == that.decodeRetry
                && autoSwitchEngine == that.autoSwitchEngine
                && frameRateMatching == that.frameRateMatching
                && audioDecoderFallback == that.audioDecoderFallback
                && decoderPrewarm == that.decoderPrewarm
                && preloadEnabled == that.preloadEnabled
                && nextEpisodePreloadEnabled == that.nextEpisodePreloadEnabled
                && tunneling == that.tunneling
                && preferAac == that.preferAac
                && audioPassthrough == that.audioPassthrough
                && preferSoftwareAudio == that.preferSoftwareAudio
                && preferSoftwareVideo == that.preferSoftwareVideo
                && renderType == that.renderType
                && engineType == that.engineType
                && dolbyVisionOutputPolicy == that.dolbyVisionOutputPolicy
                && minBufferMs == that.minBufferMs
                && maxBufferMs == that.maxBufferMs
                && bufferForPlaybackMs == that.bufferForPlaybackMs
                && bufferForPlaybackAfterRebufferMs == that.bufferForPlaybackAfterRebufferMs
                && backBufferMs == that.backBufferMs
                && maxVideoWidth == that.maxVideoWidth
                && maxVideoHeight == that.maxVideoHeight
                && maxVideoBitrate == that.maxVideoBitrate
                && maxVideoFrameRate == that.maxVideoFrameRate
                && maxAudioChannels == that.maxAudioChannels
                && skipSilence == that.skipSilence
                && mpvGpuNext == that.mpvGpuNext
                && mpvVulkan == that.mpvVulkan
                && preloadDurationSeconds == that.preloadDurationSeconds
                && preloadThreads == that.preloadThreads;
    }

    @Override
    public int hashCode() {
        return Objects.hash(lightweight, adaptiveDowngrade, forceHighest, decodeRetry, autoSwitchEngine,
                frameRateMatching, audioDecoderFallback, decoderPrewarm, preloadEnabled,
                nextEpisodePreloadEnabled, tunneling, preferAac, audioPassthrough, preferSoftwareAudio,
                preferSoftwareVideo, renderType, engineType, dolbyVisionOutputPolicy, minBufferMs,
                maxBufferMs, bufferForPlaybackMs, bufferForPlaybackAfterRebufferMs, backBufferMs,
                maxVideoWidth, maxVideoHeight, maxVideoBitrate, maxVideoFrameRate, maxAudioChannels,
                skipSilence, mpvGpuNext, mpvVulkan, preloadDurationSeconds, preloadThreads);
    }

    private static final class Builder {
        boolean lightweight;
        boolean adaptiveDowngrade;
        boolean forceHighest;
        boolean decodeRetry;
        boolean autoSwitchEngine;
        boolean frameRateMatching;
        boolean audioDecoderFallback;
        boolean decoderPrewarm;
        boolean preloadEnabled;
        boolean nextEpisodePreloadEnabled;
        boolean tunneling;
        boolean preferAac;
        boolean audioPassthrough;
        boolean preferSoftwareAudio;
        boolean preferSoftwareVideo;
        int renderType;
        int engineType;
        int dolbyVisionOutputPolicy;
        int minBufferMs;
        int maxBufferMs;
        int bufferForPlaybackMs;
        int bufferForPlaybackAfterRebufferMs;
        int backBufferMs;
        int maxVideoWidth = -1;
        int maxVideoHeight = -1;
        int maxVideoBitrate = -1;
        int maxVideoFrameRate = -1;
        int maxAudioChannels = -1;
        boolean skipSilence;
        boolean mpvGpuNext;
        boolean mpvVulkan;
        int preloadDurationSeconds;
        int preloadThreads;
    }
}
