package com.firefly.tv.player.exo;

import android.content.Context;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.LoadControl;
import androidx.media3.exoplayer.RenderersFactory;
import androidx.media3.exoplayer.analytics.PlayerId;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.AudioTrackAudioOutputProvider;
import androidx.media3.exoplayer.audio.DefaultAudioSink;
import androidx.media3.exoplayer.source.preload.DefaultPreloadManager;
import androidx.media3.exoplayer.trackselection.DecodeTrackSelector;
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector;
import androidx.media3.exoplayer.util.EventLogger;

import com.firefly.tv.App;
import com.firefly.tv.BuildConfig;
import com.firefly.tv.player.config.EffectiveConfig;
import com.firefly.tv.player.engine.PlayerEngine;
import com.firefly.tv.player.track.LangUtil;

import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;

public class ExoUtil {

    // 当前 media3 fork 未暴露 Player.WAKE_MODE_NETWORK；2 同时启用 WakeLock 与 WifiLock。
    private static final int WAKE_MODE_NETWORK = 2;

    public static ExoPlayer buildPlayer(Player.Listener listener, DefaultPreloadManager.Builder preloadManagerBuilder, EffectiveConfig config) {
        ExoPlayer.Builder playerBuilder = new ExoPlayer.Builder(App.get()).setSkipSilenceEnabled(config.skipSilence);
        ExoPlayer player = preloadManagerBuilder.buildExoPlayer(playerBuilder);
        if (BuildConfig.DEBUG) player.addAnalyticsListener(new EventLogger());
        player.setAudioAttributes(AudioAttributes.DEFAULT, true);
        player.setHandleAudioBecomingNoisy(true);
        player.setWakeMode(WAKE_MODE_NETWORK);
        player.setPlayWhenReady(true);
        player.addListener(listener);
        return player;
    }

    public static String getMimeType(int errorCode) {
        if (errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED || errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED || errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED) return MimeTypes.APPLICATION_M3U8;
        if (errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED || errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED) return MimeTypes.APPLICATION_OCTET_STREAM;
        return null;
    }

    static LoadControl buildLoadControl(int maxPreloadBufferBytes, EffectiveConfig config) {
        return new DefaultLoadControl.Builder()
                .setBufferDurationsMs(config.minBufferMs, config.maxBufferMs, config.bufferForPlaybackMs, config.bufferForPlaybackAfterRebufferMs)
                .setBackBuffer(config.backBufferMs, false)
                .setPlayerTargetBufferBytes(PlayerId.PRELOAD.name, maxPreloadBufferBytes)
                .build();
    }

    public static Map<String, String> extractHeaders(MediaItem item) {
        Bundle extras = item.requestMetadata.extras;
        if (extras == null) return new HashMap<>();
        return extras.keySet().stream().filter(key -> extras.getString(key) != null).collect(Collectors.toMap(key -> key, extras::getString));
    }

    static DecodeTrackSelector buildTrackSelector(int decode, EffectiveConfig config) {
        return buildTrackSelector(decode, config, false);
    }

    static DecodeTrackSelector buildTrackSelector(int decode, EffectiveConfig config, boolean forceSoftware) {
        DecodeTrackSelector trackSelector = new DecodeTrackSelector(App.get());
        DefaultTrackSelector.Parameters.Builder builder = trackSelector.buildUponParameters();
        if (config.preferAac) builder.setPreferredAudioMimeType(MimeTypes.AUDIO_AAC);
        builder.setPreferredTextLanguages(LangUtil.getPreferredTextLanguages());
        builder.setTunnelingEnabled(config.tunneling);
        builder.setForceHighestSupportedBitrate(config.forceHighest);
        if (config.hasAdaptiveVideoLimit()) {
            builder.setMaxVideoSize(config.maxVideoWidth, config.maxVideoHeight);
            builder.setMaxVideoBitrate(config.maxVideoBitrate);
            builder.setMaxVideoFrameRate(config.maxVideoFrameRate);
            builder.setMaxAudioChannelCount(config.maxAudioChannels);
            builder.setExceedVideoConstraintsIfNecessary(true);
            builder.setExceedAudioConstraintsIfNecessary(true);
        }
        trackSelector.setParameters(builder.build());
        setDecodePreferences(trackSelector, decode, config, forceSoftware);
        return trackSelector;
    }

    static void setDecodePreferences(DecodeTrackSelector trackSelector, int decode, EffectiveConfig config) {
        setDecodePreferences(trackSelector, decode, config, false);
    }

    static void setDecodePreferences(DecodeTrackSelector trackSelector, int decode, EffectiveConfig config, boolean forceSoftware) {
        int audioDecode = forceSoftware || (decode == PlayerEngine.SOFT && config.preferSoftwareAudio) ? PlayerEngine.SOFT : PlayerEngine.HARD;
        int videoDecode = forceSoftware || (decode == PlayerEngine.SOFT && config.preferSoftwareVideo) ? PlayerEngine.SOFT : PlayerEngine.HARD;
        trackSelector.setRendererDecodePreferences(audioDecode, videoDecode);
    }

    static RenderersFactory buildRenderersFactory(EffectiveConfig config) {
        return buildRenderersFactory(null, config);
    }

    static RenderersFactory buildRenderersFactory(AudioProcessor audioProcessor, EffectiveConfig config) {
        DefaultRenderersFactory factory = new DefaultRenderersFactory(App.get()) {
            @Override
            protected AudioSink buildAudioSink(@NonNull Context context, boolean enableFloatOutput, boolean enableAudioOutputPlaybackParams) {
                return ExoUtil.buildAudioSink(context, enableFloatOutput, enableAudioOutputPlaybackParams, audioProcessor, config);
            }

            @Override
            protected void buildAudioRenderers(@NonNull Context context, int extensionRendererMode, @NonNull androidx.media3.exoplayer.mediacodec.MediaCodecSelector mediaCodecSelector, boolean enableDecoderFallback, @NonNull AudioSink audioSink, @NonNull android.os.Handler eventHandler, @NonNull androidx.media3.exoplayer.audio.AudioRendererEventListener eventListener, @NonNull java.util.ArrayList<androidx.media3.exoplayer.Renderer> out) {
                super.buildAudioRenderers(context, extensionRendererMode, mediaCodecSelector, enableDecoderFallback, audioSink, eventHandler, eventListener, out);
                if (!config.audioDecoderFallback) return;
                try {
                    out.add(new androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer(eventHandler, eventListener, audioSink));
                } catch (Throwable ignored) {
                }
            }
        };
        return factory
                .setEnableDecoderFallback(config.audioDecoderFallback)
                .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
                .setDolbyVisionOutputPolicy(config.dolbyVisionOutputPolicy);
    }

    private static AudioSink buildAudioSink(Context context, boolean enableFloatOutput, boolean enableAudioOutputPlaybackParams, AudioProcessor audioProcessor, EffectiveConfig config) {
        DefaultAudioSink.Builder builder = new DefaultAudioSink.Builder(context).setEnableFloatOutput(enableFloatOutput).setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams);
        if (!config.audioPassthrough) builder.setAudioOutputProvider(new AudioTrackAudioOutputProvider.Builder(null).build());
        if (audioProcessor != null) builder.setAudioProcessors(new AudioProcessor[]{audioProcessor});
        return builder.build();
    }
}
