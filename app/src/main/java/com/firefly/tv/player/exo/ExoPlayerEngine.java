package com.firefly.tv.player.exo;

import androidx.annotation.NonNull;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.Tracks;
import androidx.media3.exoplayer.DecoderReuseEvaluation;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.source.LoadEventInfo;
import androidx.media3.exoplayer.source.MediaLoadData;
import androidx.media3.exoplayer.source.MediaSource;

import com.firefly.tv.player.config.EffectiveConfig;
import com.firefly.tv.player.diag.PlaybackMetrics;
import com.firefly.tv.player.effect.PlayerEffect;
import com.firefly.tv.player.engine.PlayerEngine;
import com.firefly.tv.player.media.MediaItemFactory;
import com.firefly.tv.player.media.PlaySpec;

import java.io.IOException;

public class ExoPlayerEngine implements PlayerEngine {

    private final ExoErrorMessageProvider provider;
    private final ExoPlayerSession session;
    private final ExoPlayerEffect effect;
    private final ExoDiskPreload preload;
    private final ExoPlayer player;
    private final EffectiveConfig config;
    private PlaySpec spec;
    private volatile long diagnosticAttemptToken = -1;
    private AttemptAnalyticsListener analyticsListener;
    private int formatRetryCount;

    public ExoPlayerEngine(int decode, Player.Listener listener, EffectiveConfig config) {
        this.config = config;
        this.effect = new ExoPlayerEffect();
        this.provider = new ExoErrorMessageProvider();
        this.session = new ExoPlayerSession(decode, listener, effect.getAudioProcessor(), config);
        this.preload = new ExoDiskPreload(config, () -> diagnosticAttemptToken, session::clearPreload);
        this.player = this.session.player();
        this.analyticsListener = new AttemptAnalyticsListener(-1);
        this.player.addAnalyticsListener(this.analyticsListener);
        this.effect.setPlayer(player);
    }

    @Override
    public void setDiagnosticAttemptToken(long attemptToken) {
        diagnosticAttemptToken = attemptToken;
        PlaybackMetrics.get().onAdaptivePolicy(attemptToken, config.maxVideoWidth, config.maxVideoHeight, config.maxVideoBitrate, config.maxVideoFrameRate, config.maxAudioChannels);
        player.removeAnalyticsListener(analyticsListener);
        analyticsListener = new AttemptAnalyticsListener(attemptToken);
        player.addAnalyticsListener(analyticsListener);
    }

    @Override
    public long getDiagnosticAttemptToken() {
        return diagnosticAttemptToken;
    }

    @Override
    public EffectiveConfig getEffectiveConfig() {
        return config;
    }

    @Override
    public Type getType() {
        return Type.EXO;
    }

    @Override
    public Player getPlayer() {
        return player;
    }

    @Override
    public int getAudioChannelCount() {
        Format format = player.getAudioFormat();
        return format == null ? Format.NO_VALUE : format.channelCount;
    }

    @Override
    public PlayerEffect getEffect() {
        return effect;
    }

    @Override
    public void release() {
        player.removeAnalyticsListener(analyticsListener);
        preload.release();
        effect.release();
        session.release();
    }

    @Override
    public void setDecode(int decode) {
        setDecode(decode, false);
    }

    @Override
    public void setDecode(int decode, boolean forceSoftware) {
        session.setDecode(decode, forceSoftware);
    }

    @Override
    public void start(PlaySpec spec, long startPositionMs) {
        this.spec = spec;
        formatRetryCount = 0;
        startInternal(startPositionMs);
    }

    @Override
    public void preload(PlaySpec spec, long startPositionMs) {
        if (!config.preloadEnabled) return;
        session.preload(MediaItemFactory.from(spec), startPositionMs);
    }

    @Override
    public void clearPreload() {
        session.clearPreload();
    }

    @Override
    public void stop() {
        preload.stop();
        player.stop();
    }

    @Override
    public String getErrorMessage(PlaybackException e) {
        return provider.get(e);
    }

    @Override
    public ErrorAction handleError(PlaybackException e) {
        return switch (e.errorCode) {
            case PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> seekToDefaultPosition();
            case PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED, PlaybackException.ERROR_CODE_DECODING_FAILED -> ErrorAction.DECODE;
            case PlaybackException.ERROR_CODE_IO_UNSPECIFIED -> retryFormat(e.errorCode, false);
            case PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED, PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED, PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED, PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED -> retryFormat(e.errorCode, true);
            default -> ErrorAction.FATAL;
        };
    }

    private void startInternal(long position) {
        MediaItem item = MediaItemFactory.from(spec);
        MediaSource source = session.usePreloadedMediaSource(item);
        effect.clearAudioEffect();
        if (source == null) player.setMediaItem(item, position);
        else player.setMediaSource(source, position);
        preload.start(player, item);
        prepareAndPlay();
    }

    private void prepareAndPlay() {
        player.prepare();
        player.play();
    }

    private ErrorAction seekToDefaultPosition() {
        player.seekToDefaultPosition();
        player.prepare();
        return ErrorAction.RECOVERED;
    }

    private ErrorAction retryFormat(int errorCode, boolean allowEngineSwitch) {
        if (++formatRetryCount > 1) return allowEngineSwitch ? ErrorAction.SWITCH_ENGINE : ErrorAction.FATAL;
        setDiagnosticAttemptToken(PlaybackMetrics.get().newAttempt(getType().name()));
        spec.setFormat(ExoUtil.getMimeType(errorCode));
        startInternal(player.getCurrentPosition());
        return ErrorAction.RECOVERED;
    }

    private final class AttemptAnalyticsListener implements AnalyticsListener {

        private final long attemptToken;

        AttemptAnalyticsListener(long attemptToken) {
            this.attemptToken = attemptToken;
        }

        @Override
        public void onVideoDecoderInitialized(@NonNull EventTime eventTime, @NonNull String decoderName, long initializedTimestampMs, long initializationDurationMs) {
            PlaybackMetrics.get().onVideoDecoderInitialized(attemptToken, decoderName, initializationDurationMs);
        }

        @Override
        public void onVideoInputFormatChanged(@NonNull EventTime eventTime, @NonNull Format format, @NonNull DecoderReuseEvaluation decoderReuseEvaluation) {
            PlaybackMetrics.get().onVideoFormat(attemptToken, format.width, format.height, format.frameRate, format.bitrate, format.codecs, format.sampleMimeType);
            if (config.hasAdaptiveVideoLimit() && (format.width > config.maxVideoWidth || format.height > config.maxVideoHeight || format.bitrate > config.maxVideoBitrate || (format.frameRate > 0 && format.frameRate > config.maxVideoFrameRate))) {
                PlaybackMetrics.get().onAdaptiveExceeded(attemptToken, "video");
            }
        }

        @Override
        public void onAudioInputFormatChanged(@NonNull EventTime eventTime, @NonNull Format format, @NonNull DecoderReuseEvaluation decoderReuseEvaluation) {
            PlaybackMetrics.get().onAudioFormat(attemptToken, format.codecs, format.channelCount, format.sampleRate, format.bitrate, format.sampleMimeType);
            if (config.hasAdaptiveVideoLimit() && format.channelCount > config.maxAudioChannels) {
                PlaybackMetrics.get().onAdaptiveExceeded(attemptToken, "audio");
            }
        }

        @Override
        public void onRenderedFirstFrame(@NonNull EventTime eventTime, @NonNull Object output, long renderTimeMs) {
            PlaybackMetrics.get().onRenderedFirstFrame(attemptToken, renderTimeMs);
        }

        @Override
        public void onDroppedVideoFrames(@NonNull EventTime eventTime, int droppedFrames, long elapsedMs) {
            PlaybackMetrics.get().onDroppedVideoFrames(attemptToken, droppedFrames);
        }

        @Override
        public void onLoadStarted(@NonNull EventTime eventTime, @NonNull LoadEventInfo loadEventInfo, @NonNull MediaLoadData mediaLoadData) {
            PlaybackMetrics.get().onLoadStarted(attemptToken, loadEventInfo.loadTaskId, mediaLoadData.dataType, mediaLoadData.trackType);
        }

        @Override
        public void onLoadStarted(@NonNull EventTime eventTime, @NonNull LoadEventInfo loadEventInfo, @NonNull MediaLoadData mediaLoadData, int loadRequestType) {
            onLoadStarted(eventTime, loadEventInfo, mediaLoadData);
        }

        @Override
        public void onLoadCanceled(@NonNull EventTime eventTime, @NonNull LoadEventInfo loadEventInfo, @NonNull MediaLoadData mediaLoadData) {
            PlaybackMetrics.get().onLoadCanceled(attemptToken, loadEventInfo.loadTaskId);
        }

        @Override
        public void onLoadCompleted(@NonNull EventTime eventTime, @NonNull LoadEventInfo loadEventInfo, @NonNull MediaLoadData mediaLoadData) {
            PlaybackMetrics.get().onLoadCompleted(attemptToken, loadEventInfo.loadTaskId, loadEventInfo.bytesLoaded, loadEventInfo.loadDurationMs, mediaLoadData.dataType, mediaLoadData.trackType);
        }

        @Override
        public void onLoadError(@NonNull EventTime eventTime, @NonNull LoadEventInfo loadEventInfo, @NonNull MediaLoadData mediaLoadData, @NonNull IOException error, boolean wasCanceled) {
            PlaybackMetrics.get().onLoadError(attemptToken, loadEventInfo.loadTaskId, loadEventInfo.bytesLoaded, loadEventInfo.loadDurationMs, mediaLoadData.dataType, mediaLoadData.trackType, error.getClass().getSimpleName(), wasCanceled);
        }

        @Override
        public void onAudioTrackInitialized(@NonNull EventTime eventTime, @NonNull AudioSink.AudioTrackConfig audioTrackConfig) {
            effect.applyAudioEffect();
        }

        @Override
        public void onAudioTrackReleased(@NonNull EventTime eventTime, @NonNull AudioSink.AudioTrackConfig audioTrackConfig) {
            effect.applyAudioEffect();
        }

        @Override
        public void onTracksChanged(@NonNull EventTime eventTime, @NonNull Tracks tracks) {
            effect.applyVideoEffect();
        }
    }
}
