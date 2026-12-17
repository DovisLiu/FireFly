package com.firefly.tv.player.codec;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.os.Build;

import androidx.annotation.Nullable;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

public final class CodecCapabilityCache {

    public enum Support {
        HARDWARE,
        SOFTWARE_ONLY,
        UNKNOWN
    }

    private static final int LIMIT = 64;
    private static final CodecCapabilityCache INSTANCE = new CodecCapabilityCache();
    private final Map<String, Support> cache = new LinkedHashMap<>();
    private final Set<String> prewarmed = new HashSet<>();

    private CodecCapabilityCache() {
    }

    public static CodecCapabilityCache get() {
        return INSTANCE;
    }

    public synchronized Support get(@Nullable String mime, boolean secure, boolean tunneling, int policy) {
        if (mime == null || mime.isEmpty()) return Support.UNKNOWN;
        String key = mime + "|" + secure + "|" + tunneling + "|" + policy;
        Support cached = cache.get(key);
        if (cached != null) return cached;
        Support result = query(mime, secure);
        if (result != Support.UNKNOWN) {
            cache.put(key, result);
            while (cache.size() > LIMIT) {
                String oldest = cache.keySet().iterator().next();
                cache.remove(oldest);
            }
        }
        return result;
    }

    public synchronized void clear() {
        cache.clear();
        prewarmed.clear();
    }

    public synchronized void prewarm(@Nullable String mime) {
        if (mime == null || mime.isEmpty() || prewarmed.contains(mime)) return;
        try {
            MediaCodecList list = new MediaCodecList(MediaCodecList.REGULAR_CODECS);
            MediaCodecInfo[] infos = list.getCodecInfos();
            if (infos == null) return;
            for (MediaCodecInfo info : infos) {
                if (info.isEncoder()) continue;
                String[] types = info.getSupportedTypes();
                if (types == null) continue;
                for (String type : types) {
                    if (!type.equalsIgnoreCase(mime)) continue;
                    MediaCodec codec = MediaCodec.createByCodecName(info.getName());
                    codec.release();
                    prewarmed.add(mime);
                    return;
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static Support query(String mime, boolean secure) {
        try {
            MediaCodecList list = new MediaCodecList(MediaCodecList.REGULAR_CODECS);
            MediaCodecInfo[] infos = list.getCodecInfos();
            if (infos == null || infos.length == 0) return Support.UNKNOWN;
            boolean matched = false;
            boolean hardware = false;
            for (MediaCodecInfo info : infos) {
                if (info.isEncoder()) continue;
                String[] types = info.getSupportedTypes();
                if (types == null) continue;
                boolean supports = false;
                for (String type : types) if (type.equalsIgnoreCase(mime)) supports = true;
                if (!supports) continue;
                MediaCodecInfo.CodecCapabilities caps = info.getCapabilitiesForType(mime);
                if (caps == null) continue;
                matched = true;
                if (isHardware(info)) {
                    hardware = true;
                    break;
                }
            }
            if (!matched) return Support.UNKNOWN;
            return hardware ? Support.HARDWARE : Support.SOFTWARE_ONLY;
        } catch (Throwable ignored) {
            return Support.UNKNOWN;
        }
    }

    private static boolean isHardware(MediaCodecInfo info) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                if (info.isSoftwareOnly()) return false;
                if (info.isHardwareAccelerated()) return true;
            } catch (Throwable ignored) {
            }
        }
        String name = info.getName().toLowerCase(java.util.Locale.ROOT);
        return !(name.startsWith("omx.google") || name.startsWith("c2.android") || name.contains("ffmpeg") || name.contains("software"));
    }
}
