package com.firefly.tv.player.exo;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.preload.DefaultPreloadManager;
import androidx.media3.exoplayer.source.preload.PreloadException;
import androidx.media3.exoplayer.source.preload.PreloadManagerListener;
import androidx.media3.exoplayer.trackselection.DecodeTrackSelector;
import androidx.media3.exoplayer.trackselection.TrackSelector;

import com.firefly.tv.App;
import com.firefly.tv.player.config.EffectiveConfig;

import java.util.ArrayList;
import java.util.List;

final class ExoPlayerSession {

    private static final String TAG = ExoPlayerSession.class.getSimpleName();
    private static final int MAX_PRELOAD_BUFFER_BYTES = 64 * 1024 * 1024;
    private static final long PRELOAD_DURATION_MS = 10_000;

    private final DecodeTrackSelectorFactory trackSelectorFactory;
    private final DefaultPreloadManager preloadManager;
    private final ExoPlayer player;

    @Nullable
    private PreloadRequest preloadRequest;

    ExoPlayerSession(int decode, Player.Listener listener, AudioProcessor audioProcessor, EffectiveConfig config) {
        this.trackSelectorFactory = new DecodeTrackSelectorFactory(decode, config);
        DefaultPreloadManager.Builder builder = new DefaultPreloadManager.Builder(App.get(), ignored -> DefaultPreloadManager.PreloadStatus.specifiedRangeLoaded(getPreloadStartPositionMs(), PRELOAD_DURATION_MS)).setMediaSourceFactorySupplier(ExoMediaSourceFactory.supplier(config)).setRenderersFactory(ExoUtil.buildRenderersFactory(audioProcessor, config)).setTrackSelectorFactory(trackSelectorFactory).setLoadControl(ExoUtil.buildLoadControl(MAX_PRELOAD_BUFFER_BYTES, config));
        this.preloadManager = builder.build();
        this.preloadManager.addListener(new PreloadListener());
        this.player = ExoUtil.buildPlayer(listener, builder, config);
    }

    ExoPlayer player() {
        return player;
    }

    void setDecode(int decode) {
        setDecode(decode, false);
    }

    void setDecode(int decode, boolean forceSoftware) {
        trackSelectorFactory.setDecode(decode, forceSoftware);
    }

    void preload(MediaItem mediaItem, long startPositionMs) {
        PreloadRequest request = new PreloadRequest(mediaItem, Math.max(0, startPositionMs));
        if (request.equals(preloadRequest)) return;
        clearPreload();
        preloadRequest = request;
        try {
            preloadManager.add(request.mediaItem(), 0);
            preloadManager.invalidate();
        } catch (Throwable error) {
            preloadRequest = null;
            Log.w(TAG, "Preload start failed");
        }
    }

    @Nullable
    MediaSource usePreloadedMediaSource(MediaItem mediaItem) {
        PreloadRequest request = preloadRequest;
        if (request != null && mediaItem.equals(request.mediaItem())) {
            try {
                return preloadManager.getMediaSource(request.mediaItem());
            } catch (Throwable error) {
                clearPreload();
                return null;
            }
        }
        clearPreload();
        return null;
    }

    void clearPreload() {
        PreloadRequest request = preloadRequest;
        if (request == null) return;
        preloadRequest = null;
        try {
            preloadManager.remove(request.mediaItem());
        } catch (Throwable ignored) {
        }
    }

    void release() {
        preloadRequest = null;
        preloadManager.release();
        player.release();
    }

    private boolean isPreloaded(MediaItem mediaItem) {
        return preloadRequest != null && mediaItem.equals(preloadRequest.mediaItem());
    }

    private long getPreloadStartPositionMs() {
        return preloadRequest == null ? 0 : preloadRequest.startPositionMs();
    }

    private final class PreloadListener implements PreloadManagerListener {

        @Override
        public void onCompleted(@NonNull MediaItem mediaItem) {
            if (isPreloaded(mediaItem)) Log.d(TAG, "Preload completed");
        }

        @Override
        public void onError(PreloadException exception) {
            if (!isPreloaded(exception.mediaItem)) return;
            Log.w(TAG, "Preload failed");
            clearPreload();
        }
    }

    private record PreloadRequest(MediaItem mediaItem, long startPositionMs) {
    }

    private static final class DecodeTrackSelectorFactory implements TrackSelector.Factory {

        private final List<DecodeTrackSelector> trackSelectors = new ArrayList<>(2);
        private final EffectiveConfig config;
        private int decode;
        private boolean forceSoftware;

        private DecodeTrackSelectorFactory(int decode, EffectiveConfig config) {
            this.decode = decode;
            this.config = config;
        }

        @NonNull
        @Override
        public TrackSelector createTrackSelector(@NonNull Context context) {
            DecodeTrackSelector trackSelector = ExoUtil.buildTrackSelector(decode, config, forceSoftware);
            trackSelectors.add(trackSelector);
            return trackSelector;
        }

        private void setDecode(int decode, boolean forceSoftware) {
            this.decode = decode;
            this.forceSoftware = forceSoftware;
            for (DecodeTrackSelector trackSelector : trackSelectors) ExoUtil.setDecodePreferences(trackSelector, decode, config, forceSoftware);
        }
    }
}
