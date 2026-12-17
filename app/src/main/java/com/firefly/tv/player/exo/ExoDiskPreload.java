package com.firefly.tv.player.exo;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PriorityTaskManager;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.preload.DiskPreloadManager;
import androidx.media3.exoplayer.source.preload.PreCacheHelper;

import com.firefly.tv.App;
import com.firefly.tv.player.codec.CodecCapabilityCache;
import com.firefly.tv.player.config.EffectiveConfig;
import com.firefly.tv.player.diag.PlaybackMetrics;
import com.firefly.tv.utils.Task;

import java.io.IOException;
import java.util.function.LongSupplier;

public class ExoDiskPreload {

    private final PriorityTaskManager priorityTaskManager;
    private final EffectiveConfig config;
    private final LongSupplier attemptTokenSupplier;
    private final Runnable clearPending;
    private DiskPreloadManager manager;
    private MediaItem mediaItem;
    private ExoPlayer player;
    private Runnable cacheCancellation;
    private volatile int generation;
    private volatile int managerSerial;
    private volatile boolean failureRecorded;

    public ExoDiskPreload(EffectiveConfig config, LongSupplier attemptTokenSupplier, Runnable clearPending) {
        this.priorityTaskManager = new PriorityTaskManager();
        this.config = config;
        this.attemptTokenSupplier = attemptTokenSupplier;
        this.clearPending = clearPending;
    }

    public void start(ExoPlayer player, MediaItem mediaItem) {
        int current = ++generation;
        cancelCacheWait();
        stopManager();
        this.mediaItem = mediaItem;
        this.player = player;
        failureRecorded = false;
        restart(current);
    }

    public void stop() {
        generation++;
        cancelCacheWait();
        stopManager();
        player = null;
        mediaItem = null;
    }

    public void release() {
        stop();
    }

    private void restart(int current) {
        if (current != generation) return;
        cancelCacheWait();
        stopManager();
        if (player == null || mediaItem == null || !config.preloadEnabled) return;
        if (CacheMaintenance.isUsable()) {
            startManager(current);
            return;
        }
        if (CacheMaintenance.isDisabled() || CacheMaintenance.isFailed()) {
            PlaybackMetrics.get().onCacheUnavailable(attemptTokenSupplier.getAsLong(), CacheMaintenance.isDisabled() ? "disabled" : "error");
            return;
        }
        cacheCancellation = CacheMaintenance.prepareOnce(new CacheMaintenance.Listener() {
            @Override
            public void onReady(long budgetBytes) {
                postRestart(current);
            }

            @Override
            public void onDisabled() {
                postCacheUnavailable(current, "disabled");
            }

            @Override
            public void onError(Class<?> errorType) {
                postCacheUnavailable(current, "error");
            }
        });
    }

    private void postRestart(int current) {
        App.post(() -> {
            if (current != generation) return;
            cacheCancellation = null;
            restart(current);
        });
    }

    private void postCacheUnavailable(int current, String reason) {
        if (current != generation) return;
        PlaybackMetrics.get().onCacheUnavailable(attemptTokenSupplier.getAsLong(), reason);
        App.post(() -> {
            if (current == generation) cacheCancellation = null;
        });
    }

    private void startManager(int current) {
        failureRecorded = false;
        int serial = ++managerSerial;
        try {
            manager = createManager(mediaItem, current, serial);
            player.setPriorityTaskManager(priorityTaskManager);
            manager.start(player, mediaItem, createOptions());
            if (config.isDecoderPrewarmAllowed(true)) prewarmDecoders(current);
        } catch (Throwable error) {
            handleFailure(current, serial, "sync");
        }
    }

    private void handleFailure(int current, int serial, String kind) {
        if (current != generation || serial != managerSerial || failureRecorded) return;
        failureRecorded = true;
        PlaybackMetrics.get().onPreloadError(attemptTokenSupplier.getAsLong(), kind);
        App.post(() -> {
            if (current != generation) return;
            stopManager();
            clearPending.run();
        });
    }

    private void prewarmDecoders(int current) {
        Task.execute(() -> {
            if (current != generation) return;
            CodecCapabilityCache.get().get(MimeTypes.VIDEO_H264, false, config.tunneling, config.dolbyVisionOutputPolicy);
            CodecCapabilityCache.get().get(MimeTypes.VIDEO_H265, false, config.tunneling, config.dolbyVisionOutputPolicy);
            CodecCapabilityCache.get().get(MimeTypes.AUDIO_AAC, false, config.tunneling, config.dolbyVisionOutputPolicy);
            CodecCapabilityCache.get().prewarm(MimeTypes.VIDEO_H264);
            CodecCapabilityCache.get().prewarm(MimeTypes.VIDEO_H265);
            CodecCapabilityCache.get().prewarm(MimeTypes.AUDIO_AAC);
        });
    }

    private void cancelCacheWait() {
        if (cacheCancellation == null) return;
        cacheCancellation.run();
        cacheCancellation = null;
    }

    private void stopManager() {
        managerSerial++;
        if (manager == null) return;
        try {
            manager.release();
        } catch (Throwable ignored) {
        }
        manager = null;
        if (player != null) {
            try {
                player.setPriorityTaskManager(null);
            } catch (Throwable ignored) {
            }
        }
    }

    private DiskPreloadManager createManager(MediaItem mediaItem, int current, int serial) {
        return new DiskPreloadManager.Builder(CacheMaintenance.getCache(), ExoMediaSourceFactory.createUpstreamDataSourceFactory(ExoUtil.extractHeaders(mediaItem)), ExoUtil.buildRenderersFactory(config))
                .setPriorityTaskManager(priorityTaskManager)
                .setListener(new PreCacheHelper.Listener() {
                    @Override
                    public void onPrepareError(MediaItem item, IOException error) {
                        handleFailure(current, serial, "prepare");
                    }

                    @Override
                    public void onDownloadError(MediaItem item, IOException error) {
                        handleFailure(current, serial, "download");
                    }
                })
                .build();
    }

    private DiskPreloadManager.Options createOptions() {
        return DiskPreloadManager.Options.builder().setDurationMs(config.preloadDurationSeconds * 1000L).setMaxThreads(config.preloadThreads).build();
    }
}
