package com.firefly.tv.player.diag;

import android.os.Debug;
import android.os.SystemClock;
import android.system.Os;
import android.system.OsConstants;

import androidx.media3.common.Player;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

public final class PlaybackMetrics {

    private static final int EVENT_LIMIT = 200;
    private static final int PROC_READ_LIMIT = 8192;
    private static final long MB = 1024L * 1024L;
    private static final AtomicLong NEXT_ATTEMPT_TOKEN = new AtomicLong();

    private final Deque<String> events = new ArrayDeque<>();
    private final Object cpuLock = new Object();
    private final Map<Long, PendingLoad> pendingLoads = new HashMap<>();
    private final Map<Integer, Bucket> byDataType = new HashMap<>();
    private final Map<Integer, Bucket> byTrackType = new HashMap<>();
    private final Bucket network = new Bucket();

    private long sessionId;
    private long attemptId;
    private long attemptToken;
    private String engine = "N/A";
    private long attemptStartElapsedMs = -1;
    private long firstFrameMs = -1;
    private long rebufferStartElapsedMs = -1;
    private long rebufferTotalMs;
    private long cacheHitEvents;
    private long cacheBytes;
    private long cacheUnattributedEvents;
    private long cacheUnattributedBytes;
    private long cacheUnavailableEvents;
    private long preloadFailures;
    private String decodeMode = "N/A";
    private boolean forceSoftware;
    private boolean adaptiveExceededVideo;
    private boolean adaptiveExceededAudio;
    private int adaptiveMaxVideoWidth = -1;
    private int adaptiveMaxVideoHeight = -1;
    private int adaptiveMaxVideoBitrate = -1;
    private int adaptiveMaxVideoFrameRate = -1;
    private int adaptiveMaxAudioChannels = -1;
    private int rebufferCount;
    private long droppedFrames;
    private boolean everReady;
    private String videoDecoder = "N/A";
    private long decoderInitMs = -1;
    private int videoWidth = -1;
    private int videoHeight = -1;
    private float videoFrameRate = -1;
    private int videoBitrate = -1;
    private String videoCodecs = "N/A";
    private String videoMime = "N/A";
    private String audioCodec = "N/A";
    private int audioChannels = -1;
    private int audioSampleRate = -1;
    private int audioBitrate = -1;
    private String audioMime = "N/A";
    private long lastCpuTicks = -1;
    private long lastCpuWallMs = -1;

    private static class Loader {
        static final PlaybackMetrics INSTANCE = new PlaybackMetrics();
    }

    public static PlaybackMetrics get() {
        return Loader.INSTANCE;
    }

    private PlaybackMetrics() {
    }

    public synchronized void newSession() {
        sessionId++;
        attemptId = 0;
        clearAttemptMetrics();
        addEventLocked("session_start");
    }

    public synchronized long newAttempt(String engine) {
        attemptId++;
        clearAttemptMetrics();
        attemptToken = NEXT_ATTEMPT_TOKEN.incrementAndGet();
        this.engine = engine == null ? "N/A" : engine;
        attemptStartElapsedMs = SystemClock.elapsedRealtime();
        addEventLocked("attempt_start:" + attemptId + ":" + this.engine);
        return attemptToken;
    }

    public synchronized long currentAttemptId() {
        return attemptId;
    }

    public synchronized long currentAttemptToken() {
        return attemptToken;
    }

    public synchronized void reset() {
        sessionId = 0;
        attemptId = 0;
        clearAttemptMetrics();
        events.clear();
        pendingLoads.clear();
        byDataType.clear();
        byTrackType.clear();
        network.clear();
        synchronized (cpuLock) {
            lastCpuTicks = -1;
            lastCpuWallMs = -1;
        }
    }

    private void clearAttemptMetrics() {
        attemptToken = 0;
        engine = "N/A";
        attemptStartElapsedMs = -1;
        firstFrameMs = -1;
        rebufferStartElapsedMs = -1;
        rebufferTotalMs = 0;
        rebufferCount = 0;
        cacheHitEvents = 0;
        cacheBytes = 0;
        cacheUnattributedEvents = 0;
        cacheUnattributedBytes = 0;
        cacheUnavailableEvents = 0;
        preloadFailures = 0;
        decodeMode = "N/A";
        forceSoftware = false;
        adaptiveExceededVideo = false;
        adaptiveExceededAudio = false;
        adaptiveMaxVideoWidth = -1;
        adaptiveMaxVideoHeight = -1;
        adaptiveMaxVideoBitrate = -1;
        adaptiveMaxVideoFrameRate = -1;
        adaptiveMaxAudioChannels = -1;
        droppedFrames = 0;
        everReady = false;
        videoDecoder = "N/A";
        decoderInitMs = -1;
        videoWidth = -1;
        videoHeight = -1;
        videoFrameRate = -1;
        videoBitrate = -1;
        videoCodecs = "N/A";
        videoMime = "N/A";
        audioCodec = "N/A";
        audioChannels = -1;
        audioSampleRate = -1;
        audioBitrate = -1;
        audioMime = "N/A";
        pendingLoads.clear();
        byDataType.clear();
        byTrackType.clear();
        network.clear();
    }

    public synchronized void onPlaybackStateChanged(long attemptToken, int state) {
        if (!isCurrentAttemptLocked(attemptToken)) return;
        if (state == Player.STATE_BUFFERING) {
            if (everReady && rebufferStartElapsedMs < 0) {
                rebufferStartElapsedMs = SystemClock.elapsedRealtime();
                rebufferCount++;
                addEventLocked("rebuffer_start:" + rebufferCount);
            }
        } else if (state == Player.STATE_READY) {
            if (!everReady) {
                everReady = true;
                addEventLocked("first_ready");
            }
            if (rebufferStartElapsedMs >= 0) finishRebufferLocked();
        } else if (state == Player.STATE_IDLE || state == Player.STATE_ENDED) {
            if (rebufferStartElapsedMs >= 0) finishRebufferLocked();
        }
    }

    private void finishRebufferLocked() {
        rebufferTotalMs += Math.max(0, SystemClock.elapsedRealtime() - rebufferStartElapsedMs);
        rebufferStartElapsedMs = -1;
        addEventLocked("rebuffer_end:" + rebufferTotalMs);
    }

    public synchronized void onRenderedFirstFrame(long attemptToken, long renderTimeMs) {
        if (!isCurrentAttemptLocked(attemptToken) || attemptStartElapsedMs < 0 || firstFrameMs >= 0 || renderTimeMs <= 0) return;
        firstFrameMs = Math.max(0, renderTimeMs - attemptStartElapsedMs);
        addEventLocked("first_frame:" + firstFrameMs);
    }

    public synchronized void onVideoDecoderInitialized(long attemptToken, String decoderName, long initializationMs) {
        if (!isCurrentAttemptLocked(attemptToken)) return;
        videoDecoder = decoderName == null || decoderName.isEmpty() ? "N/A" : decoderName;
        decoderInitMs = initializationMs;
        addEventLocked("decoder:" + videoDecoder + ":" + decoderInitMs);
    }

    public synchronized void onVideoFormat(long attemptToken, int width, int height, float frameRate, int bitrate, String codecs, String mime) {
        if (!isCurrentAttemptLocked(attemptToken)) return;
        videoWidth = width;
        videoHeight = height;
        videoFrameRate = frameRate;
        videoBitrate = bitrate;
        videoCodecs = textOrNa(codecs);
        videoMime = textOrNa(mime);
        addEventLocked("video_format:" + videoWidth + "x" + videoHeight + ":" + videoMime);
    }

    public synchronized void onAudioFormat(long attemptToken, String codec, int channels, int sampleRate, int bitrate, String mime) {
        if (!isCurrentAttemptLocked(attemptToken)) return;
        audioCodec = textOrNa(codec);
        audioChannels = channels;
        audioSampleRate = sampleRate;
        audioBitrate = bitrate;
        audioMime = textOrNa(mime);
        addEventLocked("audio_format:" + audioCodec + ":" + audioSampleRate);
    }

    public synchronized void onDroppedVideoFrames(long attemptToken, int count) {
        if (!isCurrentAttemptLocked(attemptToken) || count <= 0) return;
        droppedFrames += count;
    }

    public synchronized void onLoadStarted(long attemptToken, long loadTaskId, int dataType, int trackType) {
        if (!isCurrentAttemptLocked(attemptToken)) return;
        PendingLoad pending = new PendingLoad();
        pending.attemptToken = attemptToken;
        pending.dataType = dataType;
        pending.trackType = trackType;
        pending.startElapsedMs = SystemClock.elapsedRealtime();
        if (pendingLoads.put(loadTaskId, pending) != null) return;
        network.loads++;
        bucket(byDataType, dataType).loads++;
        bucket(byTrackType, trackType).loads++;
    }

    public synchronized void onCacheBytesRead(long attemptToken, long cachedBytes) {
        if (cachedBytes <= 0) return;
        if (attemptToken < 0) {
            cacheUnattributedEvents++;
            cacheUnattributedBytes += cachedBytes;
            addEventLocked("cache_unattributed:" + cachedBytes);
            return;
        }
        if (!isCurrentAttemptLocked(attemptToken)) return;
        cacheHitEvents++;
        cacheBytes += cachedBytes;
    }

    public synchronized void onLoadCompleted(long attemptToken, long loadTaskId, long bytesLoaded, long loadDurationMs, int dataType, int trackType) {
        PendingLoad pending = takePendingLocked(attemptToken, loadTaskId);
        if (pending == null) return;
        addLoadBytesLocked(pending.dataType, pending.trackType, bytesLoaded, loadDurationMs);
        addEventLocked("load_ok:" + loadTaskId + ":" + Math.max(0, bytesLoaded));
    }

    public synchronized void onLoadCanceled(long attemptToken, long loadTaskId) {
        if (takePendingLocked(attemptToken, loadTaskId) == null) return;
        addEventLocked("load_cancel:" + loadTaskId);
    }

    public synchronized void onLoadError(long attemptToken, long loadTaskId, long bytesLoaded, long loadDurationMs, int dataType, int trackType, String errorClass, boolean wasCanceled) {
        PendingLoad pending = takePendingLocked(attemptToken, loadTaskId);
        if (pending == null) return;
        if (wasCanceled) {
            addEventLocked("load_cancel:" + loadTaskId);
            return;
        }
        addLoadBytesLocked(pending.dataType, pending.trackType, bytesLoaded, loadDurationMs);
        network.failures++;
        bucket(byDataType, pending.dataType).failures++;
        bucket(byTrackType, pending.trackType).failures++;
        addEventLocked("load_error:" + loadTaskId + ":" + safeError(errorClass));
    }

    public synchronized void onCacheUnavailable(long attemptToken, String reason) {
        if (!isCurrentAttemptLocked(attemptToken)) return;
        cacheUnavailableEvents++;
        addEventLocked("cache_unavailable:" + safeError(reason));
    }

    public synchronized void onPreloadError(long attemptToken, String kind) {
        if (!isCurrentAttemptLocked(attemptToken)) return;
        preloadFailures++;
        addEventLocked("preload_error:" + safeError(kind));
    }

    public synchronized void onDecodeMode(long attemptToken, String mode, boolean forceSoftware) {
        if (!isCurrentAttemptLocked(attemptToken)) return;
        decodeMode = mode == null ? "N/A" : mode;
        this.forceSoftware = forceSoftware;
        addEventLocked("decode_mode:" + decodeMode + ":" + forceSoftware);
    }

    public synchronized void onAdaptivePolicy(long attemptToken, int width, int height, int bitrate, int frameRate, int audioChannels) {
        if (!isCurrentAttemptLocked(attemptToken)) return;
        adaptiveMaxVideoWidth = width;
        adaptiveMaxVideoHeight = height;
        adaptiveMaxVideoBitrate = bitrate;
        adaptiveMaxVideoFrameRate = frameRate;
        adaptiveMaxAudioChannels = audioChannels;
    }

    public synchronized void onAdaptiveExceeded(long attemptToken, String kind) {
        if (!isCurrentAttemptLocked(attemptToken)) return;
        if ("audio".equals(kind)) adaptiveExceededAudio = true;
        else adaptiveExceededVideo = true;
        addEventLocked("adaptive_exceeded:" + kind);
    }

    public synchronized void onError(long attemptToken, String code) {
        if (!isCurrentAttemptLocked(attemptToken)) return;
        addEventLocked("player_error:" + safeError(code));
    }

    private boolean isCurrentAttemptLocked(long attemptToken) {
        return attemptToken > 0 && attemptToken == this.attemptToken;
    }

    private PendingLoad takePendingLocked(long attemptToken, long loadTaskId) {
        PendingLoad pending = pendingLoads.get(loadTaskId);
        if (!isCurrentAttemptLocked(attemptToken) || pending == null || pending.attemptToken != attemptToken) {
            addEventLocked("late_load_ignored:" + loadTaskId);
            return null;
        }
        return pendingLoads.remove(loadTaskId);
    }

    private void addLoadBytesLocked(int dataType, int trackType, long bytesLoaded, long loadDurationMs) {
        long bytes = Math.max(0, bytesLoaded);
        long duration = Math.max(0, loadDurationMs);
        network.bytes += bytes;
        network.durationMs += duration;
        Bucket data = bucket(byDataType, dataType);
        Bucket track = bucket(byTrackType, trackType);
        data.bytes += bytes;
        data.durationMs += duration;
        track.bytes += bytes;
        track.durationMs += duration;
    }

    public JSONObject snapshot() throws JSONException {
        MetricsSnapshot copy = new MetricsSnapshot();
        synchronized (this) {
            copy.sessionId = sessionId;
            copy.attemptId = attemptId;
            copy.attemptToken = attemptToken;
            copy.engine = engine;
            copy.attemptStartElapsedMs = attemptStartElapsedMs;
            copy.firstFrameMs = firstFrameMs;
            copy.rebufferCount = rebufferCount;
            copy.rebufferTotalMs = currentRebufferTotalMs();
            copy.rebufferInProgress = rebufferStartElapsedMs >= 0;
            copy.droppedFrames = droppedFrames;
            copy.videoDecoder = videoDecoder;
            copy.decoderInitMs = decoderInitMs;
            copy.videoWidth = videoWidth;
            copy.videoHeight = videoHeight;
            copy.videoFrameRate = videoFrameRate;
            copy.videoBitrate = videoBitrate;
            copy.videoCodecs = videoCodecs;
            copy.videoMime = videoMime;
            copy.audioCodec = audioCodec;
            copy.audioChannels = audioChannels;
            copy.audioSampleRate = audioSampleRate;
            copy.audioBitrate = audioBitrate;
            copy.audioMime = audioMime;
            copy.cacheHitEvents = cacheHitEvents;
            copy.cacheBytes = cacheBytes;
            copy.cacheUnattributedEvents = cacheUnattributedEvents;
            copy.cacheUnattributedBytes = cacheUnattributedBytes;
            copy.cacheUnavailableEvents = cacheUnavailableEvents;
            copy.preloadFailures = preloadFailures;
            copy.decodeMode = decodeMode;
            copy.forceSoftware = forceSoftware;
            copy.adaptiveExceededVideo = adaptiveExceededVideo;
            copy.adaptiveExceededAudio = adaptiveExceededAudio;
            copy.adaptiveMaxVideoWidth = adaptiveMaxVideoWidth;
            copy.adaptiveMaxVideoHeight = adaptiveMaxVideoHeight;
            copy.adaptiveMaxVideoBitrate = adaptiveMaxVideoBitrate;
            copy.adaptiveMaxVideoFrameRate = adaptiveMaxVideoFrameRate;
            copy.adaptiveMaxAudioChannels = adaptiveMaxAudioChannels;
            copy.network = new Bucket(network);
            copy.byDataType = copyBuckets(byDataType);
            copy.byTrackType = copyBuckets(byTrackType);
            copy.events = new ArrayList<>(events);
        }

        JSONObject video = new JSONObject();
        video.put("width", copy.videoWidth);
        video.put("height", copy.videoHeight);
        video.put("frameRate", (double) copy.videoFrameRate);
        video.put("bitrate", copy.videoBitrate);
        video.put("codecs", copy.videoCodecs);
        video.put("mime", copy.videoMime);

        JSONObject audio = new JSONObject();
        audio.put("codec", copy.audioCodec);
        audio.put("channels", copy.audioChannels);
        audio.put("sampleRate", copy.audioSampleRate);
        audio.put("bitrate", copy.audioBitrate);
        audio.put("mime", copy.audioMime);

        JSONObject decoder = new JSONObject();
        decoder.put("name", copy.videoDecoder);
        decoder.put("initializationMs", copy.decoderInitMs);

        JSONObject result = new JSONObject();
        result.put("sessionId", copy.sessionId);
        result.put("attemptId", copy.attemptId);
        result.put("attemptToken", copy.attemptToken);
        result.put("engine", copy.engine);
        result.put("decodeMode", copy.decodeMode);
        result.put("forceSoftware", copy.forceSoftware);
        result.put("preloadFailures", copy.preloadFailures);
        result.put("cacheUnavailableEvents", copy.cacheUnavailableEvents);
        result.put("attemptStartElapsedMs", copy.attemptStartElapsedMs);
        result.put("firstFrameMs", copy.firstFrameMs);
        result.put("rebufferCount", copy.rebufferCount);
        result.put("rebufferTotalMs", copy.rebufferTotalMs);
        result.put("rebufferInProgress", copy.rebufferInProgress);
        result.put("droppedFrames", copy.droppedFrames);
        result.put("adaptiveExceededVideo", copy.adaptiveExceededVideo);
        result.put("adaptiveExceededAudio", copy.adaptiveExceededAudio);
        JSONObject adaptiveLimits = new JSONObject();
        adaptiveLimits.put("width", copy.adaptiveMaxVideoWidth);
        adaptiveLimits.put("height", copy.adaptiveMaxVideoHeight);
        adaptiveLimits.put("bitrate", copy.adaptiveMaxVideoBitrate);
        adaptiveLimits.put("frameRate", copy.adaptiveMaxVideoFrameRate);
        adaptiveLimits.put("audioChannels", copy.adaptiveMaxAudioChannels);
        result.put("adaptiveLimits", adaptiveLimits);
        result.put("videoDecoder", decoder);
        result.put("video", video);
        result.put("audio", audio);
        result.put("javaHeapUsedMb", javaHeapUsedMb());
        result.put("nativeHeapMb", nativeHeapMb());
        result.put("systemAvailableMb", systemAvailableMb());
        result.put("cpuPercent", sampleCpuPercent());
        result.put("threadCount", processThreadCount());
        JSONArray loadavg = readLoadavg();
        result.put("loadavg1", loadavg.optDouble(0, -1));
        result.put("loadavg5", loadavg.optDouble(1, -1));
        result.put("loadavg15", loadavg.optDouble(2, -1));
        result.put("network", networkJson(copy));
        JSONArray eventArray = new JSONArray();
        for (String event : copy.events) eventArray.put(event);
        result.put("events", eventArray);
        return result;
    }

    private long currentRebufferTotalMs() {
        if (rebufferStartElapsedMs < 0) return rebufferTotalMs;
        return rebufferTotalMs + Math.max(0, SystemClock.elapsedRealtime() - rebufferStartElapsedMs);
    }

    private JSONObject networkJson(MetricsSnapshot copy) throws JSONException {
        JSONObject result = copy.network.toJson();
        result.put("cacheHits", copy.cacheHitEvents);
        result.put("cacheBytes", copy.cacheBytes);
        result.put("cacheUnattributedEvents", copy.cacheUnattributedEvents);
        result.put("cacheUnattributedBytes", copy.cacheUnattributedBytes);
        JSONObject data = new JSONObject();
        for (Map.Entry<Integer, Bucket> entry : copy.byDataType.entrySet()) data.put(dataTypeName(entry.getKey()), entry.getValue().toJson());
        JSONObject track = new JSONObject();
        for (Map.Entry<Integer, Bucket> entry : copy.byTrackType.entrySet()) track.put(trackTypeName(entry.getKey()), entry.getValue().toJson());
        result.put("byDataType", data);
        result.put("byTrackType", track);
        return result;
    }

    private double sampleCpuPercent() {
        long wall = SystemClock.elapsedRealtime();
        long ticks = readProcessCpuTicks();
        long hz = clockTicksPerSecond();
        if (ticks < 0 || hz <= 0) return -1;
        double cpuMs = ticks * 1000.0 / hz;
        double percent = -1;
        synchronized (cpuLock) {
            if (lastCpuTicks >= 0 && lastCpuWallMs >= 0 && wall > lastCpuWallMs && ticks >= lastCpuTicks) {
                percent = (cpuMs - lastCpuTicks * 1000.0 / hz) * 100.0 / (wall - lastCpuWallMs);
            }
            lastCpuTicks = ticks;
            lastCpuWallMs = wall;
        }
        return percent;
    }

    private static long clockTicksPerSecond() {
        try {
            long hz = Os.sysconf(OsConstants._SC_CLK_TCK);
            return hz > 0 ? hz : 100;
        } catch (Throwable ignored) {
            return 100;
        }
    }

    private static long readProcessCpuTicks() {
        String stat = readSmall("/proc/self/stat", PROC_READ_LIMIT);
        if (stat == null) return -1;
        try {
            int close = stat.lastIndexOf(')');
            if (close < 0) return -1;
            String[] fields = stat.substring(close + 1).trim().split("\\s+");
            return Long.parseLong(fields[11]) + Long.parseLong(fields[12]);
        } catch (Throwable ignored) {
            return -1;
        }
    }

    private static double javaHeapUsedMb() {
        Runtime runtime = Runtime.getRuntime();
        return (runtime.totalMemory() - runtime.freeMemory()) / (double) MB;
    }

    private static double nativeHeapMb() {
        return Debug.getNativeHeapAllocatedSize() / (double) MB;
    }

    private static int processThreadCount() {
        String status = readSmall("/proc/self/status", PROC_READ_LIMIT);
        if (status != null) {
            try {
                for (String line : status.split("\n")) {
                    if (!line.startsWith("Threads:")) continue;
                    int count = Integer.parseInt(line.substring(line.indexOf(':') + 1).trim());
                    if (count > 0) return count;
                }
            } catch (RuntimeException ignored) {
            }
        }
        return Thread.activeCount();
    }

    private static double systemAvailableMb() {
        String meminfo = readSmall("/proc/meminfo", PROC_READ_LIMIT);
        if (meminfo == null) return -1;
        try {
            for (String line : meminfo.split("\n")) {
                if (!line.startsWith("MemAvailable:")) continue;
                String value = line.substring(line.indexOf(':') + 1).trim().split("\\s+")[0];
                return Long.parseLong(value) / 1024.0;
            }
        } catch (Throwable ignored) {
        }
        return -1;
    }

    private static JSONArray readLoadavg() {
        JSONArray values = new JSONArray();
        for (int i = 0; i < 3; i++) values.put(-1);
        String text = readSmall("/proc/loadavg", 256);
        if (text == null) return values;
        try {
            String[] fields = text.trim().split("\\s+");
            for (int i = 0; i < 3 && i < fields.length; i++) values.put(i, Double.parseDouble(fields[i]));
        } catch (Throwable ignored) {
        }
        return values;
    }

    private static String readSmall(String path, int limit) {
        try (FileInputStream input = new FileInputStream(path)) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[512];
            int total = 0;
            int count;
            while (total < limit && (count = input.read(buffer, 0, Math.min(buffer.length, limit - total))) >= 0) {
                if (count == 0) break;
                output.write(buffer, 0, count);
                total += count;
            }
            return output.toString("UTF-8");
        } catch (IOException | RuntimeException ignored) {
            return null;
        }
    }

    private void addEventLocked(String event) {
        String safe = event == null ? "event" : event;
        if (safe.length() > 240) safe = safe.substring(0, 240);
        events.addLast("[" + SystemClock.elapsedRealtime() + "] " + safe);
        while (events.size() > EVENT_LIMIT) events.removeFirst();
    }

    private static Bucket bucket(Map<Integer, Bucket> source, int key) {
        Bucket value = source.get(key);
        if (value == null) {
            value = new Bucket();
            source.put(key, value);
        }
        return value;
    }

    private static Map<Integer, Bucket> copyBuckets(Map<Integer, Bucket> source) {
        Map<Integer, Bucket> copy = new HashMap<>();
        for (Map.Entry<Integer, Bucket> entry : source.entrySet()) copy.put(entry.getKey(), new Bucket(entry.getValue()));
        return copy;
    }

    private static String dataTypeName(int type) {
        return switch (type) {
            case 1 -> "media";
            case 2 -> "media_initialization";
            case 3 -> "drm";
            case 4 -> "manifest";
            case 5 -> "time_synchronization";
            case 6 -> "ad";
            case 7 -> "progressive_live";
            case 8 -> "steering_manifest";
            default -> "unknown_" + type;
        };
    }

    private static String trackTypeName(int type) {
        return switch (type) {
            case 1 -> "audio";
            case 2 -> "video";
            case 3 -> "text";
            case 4 -> "image";
            case 5 -> "metadata";
            case 6 -> "camera_motion";
            default -> "unknown_" + type;
        };
    }

    private static String textOrNa(String value) {
        return value == null || value.isEmpty() ? "N/A" : value;
    }

    private static String safeError(String value) {
        if (value == null || value.isEmpty()) return "unknown";
        String simple = value.substring(value.lastIndexOf('.') + 1);
        return simple.length() > 80 ? simple.substring(0, 80) : simple;
    }

    private static final class MetricsSnapshot {
        long sessionId;
        long attemptId;
        long attemptToken;
        String engine;
        long attemptStartElapsedMs;
        long firstFrameMs;
        int rebufferCount;
        long rebufferTotalMs;
        boolean rebufferInProgress;
        long droppedFrames;
        String videoDecoder;
        long decoderInitMs;
        int videoWidth;
        int videoHeight;
        float videoFrameRate;
        int videoBitrate;
        String videoCodecs;
        String videoMime;
        String audioCodec;
        int audioChannels;
        int audioSampleRate;
        int audioBitrate;
        String audioMime;
        long cacheHitEvents;
        long cacheBytes;
        long cacheUnattributedEvents;
        long cacheUnattributedBytes;
        long cacheUnavailableEvents;
        long preloadFailures;
        String decodeMode;
        boolean forceSoftware;
        boolean adaptiveExceededVideo;
        boolean adaptiveExceededAudio;
        int adaptiveMaxVideoWidth;
        int adaptiveMaxVideoHeight;
        int adaptiveMaxVideoBitrate;
        int adaptiveMaxVideoFrameRate;
        int adaptiveMaxAudioChannels;
        Bucket network;
        Map<Integer, Bucket> byDataType;
        Map<Integer, Bucket> byTrackType;
        List<String> events;
    }

    private static final class PendingLoad {
        long attemptToken;
        int dataType;
        int trackType;
        long startElapsedMs;
    }

    private static final class Bucket {
        long loads;
        long bytes;
        long durationMs;
        long failures;

        Bucket() {
        }

        Bucket(Bucket source) {
            loads = source.loads;
            bytes = source.bytes;
            durationMs = source.durationMs;
            failures = source.failures;
        }

        void clear() {
            loads = 0;
            bytes = 0;
            durationMs = 0;
            failures = 0;
        }

        JSONObject toJson() throws JSONException {
            JSONObject value = new JSONObject();
            value.put("loads", loads);
            value.put("bytes", bytes);
            value.put("durationMs", durationMs);
            value.put("failures", failures);
            return value;
        }
    }
}
