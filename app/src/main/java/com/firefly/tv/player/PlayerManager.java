package com.firefly.tv.player;

import android.net.Uri;
import android.os.SystemClock;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaChapter;
import androidx.media3.common.MediaEdition;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.common.Tracks;
import androidx.media3.common.VideoSize;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.danmaku.DanmakuConfig;

import com.firefly.tv.App;
import com.firefly.tv.Constant;
import com.firefly.tv.R;
import com.firefly.tv.bean.Danmaku;
import com.firefly.tv.bean.Result;
import com.firefly.tv.bean.Sub;
import com.firefly.tv.bean.Track;
import com.firefly.tv.impl.ParseCallback;
import com.firefly.tv.player.codec.CodecCapabilityCache;
import com.firefly.tv.player.config.EffectiveConfig;
import com.firefly.tv.player.diag.PlaybackMetrics;
import com.firefly.tv.player.effect.PlayerEffectManager;
import com.firefly.tv.player.effect.audio.AudioEffectBands;
import com.firefly.tv.player.engine.PlayerEngine;
import com.firefly.tv.player.engine.PlayerEngineFactory;
import com.firefly.tv.player.exo.CacheMaintenance;
import com.firefly.tv.player.media.PlaySpec;
import com.firefly.tv.player.parse.ParseJob;
import com.firefly.tv.player.track.TrackUtil;
import com.firefly.tv.setting.DanmakuSetting;
import com.firefly.tv.setting.PlayerSetting;
import com.firefly.tv.setting.SpeedSetting;
import com.firefly.tv.utils.Notify;
import com.firefly.tv.utils.ResUtil;
import com.firefly.tv.utils.Util;
import com.google.common.net.HttpHeaders;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class PlayerManager implements ParseCallback {

    private final PlayerEffectManager effects;
    private final Runnable runnable;
    private final Callback callback;
    private EffectiveConfig config;
    private PendingPreload pendingPreload;
    private PlayerEngine engine;
    private VideoSize videoSize;
    private ParseJob parseJob;
    private PlaySpec spec;
    private Player player;

    private DanmakuConfig danmakuConfig;
    private long pendingStartPositionMs;
    private boolean danmakuEnabled;
    private boolean initTrack;
    private int retry;
    private int decode;
    private boolean forceSoftware;
    private long diagnosticAttemptToken = -1;
    private Player.Listener diagnosticListener;
    private PlayerEngine.Type sessionEngineOverride;
    private boolean softwareFallbackUsed;
    private boolean engineSwitchUsed;

    public PlayerManager(Callback callback) {
        this.callback = callback;
        this.config = EffectiveConfig.fromCurrentSettings();
        this.decode = PlayerEngine.HARD;
        this.runnable = this::onPlayTimeout;
        this.pendingStartPositionMs = C.TIME_UNSET;
        this.engine = PlayerEngineFactory.create(decode, listener, config);
        this.effects = new PlayerEffectManager(() -> engine);
        this.danmakuConfig = DanmakuSetting.getConfig();
        this.danmakuEnabled = DanmakuSetting.isShow();
        this.player = engine.getPlayer();
        bindDiagnosticListener(-1);
    }

    public void release() {
        App.removeCallbacks(runnable);
        if (player != null) {
            player.removeListener(listener);
            if (diagnosticListener != null) player.removeListener(diagnosticListener);
        }
        if (engine != null) engine.release();
        engine = null;
        player = null;
        diagnosticAttemptToken = -1;
    }

    public Player getPlayer() {
        return player;
    }

    public EffectiveConfig getEffectiveConfig() {
        return config;
    }

    private void setPlayer(Player player) {
        this.player = player;
        bindDiagnosticListener(diagnosticAttemptToken);
        callback.onPlayerRebuild(player);
    }

    private void bindDiagnosticListener(long attemptToken) {
        if (player == null) return;
        if (diagnosticListener != null) player.removeListener(diagnosticListener);
        diagnosticListener = new AttemptDiagnosticListener(attemptToken);
        player.addListener(diagnosticListener);
    }

    public Tracks getCurrentTracks() {
        return player.getCurrentTracks();
    }

    @Nullable
    public Format getSelectedVideoFormat() {
        if (player == null) return null;
        Format format = player instanceof ExoPlayer ? ((ExoPlayer) player).getVideoFormat() : null;
        if (format != null) return format;
        for (Tracks.Group group : player.getCurrentTracks().getGroups()) {
            if (group.getType() != C.TRACK_TYPE_VIDEO) continue;
            for (int i = 0; i < group.length; i++) {
                if (group.isTrackSelected(i)) return group.getTrackFormat(i);
            }
        }
        return null;
    }

    public int getAudioChannelCount() {
        return engine == null ? Format.NO_VALUE : engine.getAudioChannelCount();
    }

    public List<MediaChapter> getCurrentMediaChapters() {
        return player.getCurrentMediaChapters();
    }

    public List<MediaEdition> getCurrentMediaEditions() {
        return player.getCurrentMediaEditions();
    }

    public MediaItem getCurrentMediaItem() {
        return player.getCurrentMediaItem();
    }

    public int getPlaybackState() {
        return player.getPlaybackState();
    }

    public boolean isPlaying() {
        return player.isPlaying();
    }

    public boolean isReleased() {
        return player == null;
    }

    public String getUrl() {
        return spec != null ? spec.getUrl() : null;
    }

    public String getKey() {
        return spec != null ? spec.getKey() : null;
    }

    public List<Danmaku> getDanmakus() {
        return spec != null ? spec.getDanmakus() : List.of();
    }

    private void notifyDanmakuSourceChanged() {
        callback.onDanmakuSourceChanged(getSelectedDanmakuUri());
    }

    public MediaMetadata getMetadata() {
        return spec != null ? spec.getMetadata() : null;
    }

    public String getMediaTitle() {
        MediaMetadata metadata = getMetadata();
        if (metadata == null) return "";
        CharSequence title = !TextUtils.isEmpty(metadata.displayTitle) ? metadata.displayTitle : metadata.title;
        if (TextUtils.isEmpty(title)) title = metadata.artist;
        return TextUtils.isEmpty(title) ? "" : title.toString();
    }

    public void setMetadata(@NonNull MediaMetadata metadata) {
        if (spec == null || metadata.equals(spec.getMetadata())) return;
        spec.setMetadata(metadata);
        if (TextUtils.isEmpty(spec.getUrl())) return;
        MediaItem current = player.getCurrentMediaItem();
        if (current != null) player.replaceMediaItem(player.getCurrentMediaItemIndex(), current.buildUpon().setMediaMetadata(metadata).build());
    }

    public Map<String, String> getHeaders() {
        return spec == null || spec.getHeaders() == null ? new HashMap<>() : spec.getHeaders();
    }

    public float getSpeed() {
        return player.getPlaybackParameters().speed;
    }

    public boolean isEmpty() {
        return spec == null || TextUtils.isEmpty(spec.getUrl());
    }

    public boolean hasPlaySpec() {
        return spec != null;
    }

    public boolean canPreloadNext() {
        return config.nextEpisodePreloadEnabled && CacheMaintenance.isReady() && engine != null && engine.getType() == PlayerEngine.Type.EXO;
    }

    public boolean isPortrait() {
        return getVideoHeight() > getVideoWidth();
    }

    public boolean isLandscape() {
        return getVideoWidth() > getVideoHeight();
    }

    public boolean isLive() {
        return player.getCurrentMediaItem() != null && player.isCurrentMediaItemLive();
    }

    public boolean isVod() {
        return player.getCurrentMediaItem() != null && !player.isCurrentMediaItemLive();
    }

    public boolean haveTrack(int type) {
        return TrackUtil.count(getCurrentTracks(), type) > 0;
    }

    public boolean haveEdition() {
        return !getCurrentMediaEditions().isEmpty();
    }

    public boolean haveChapter() {
        return !getCurrentMediaChapters().isEmpty();
    }

    public boolean haveDanmaku() {
        return spec != null && spec.getSelectedDanmaku() != null;
    }

    public boolean canSetOpening(long position, long duration) {
        return position > 0 && duration > 0 && position <= Constant.getOpEdLimit(duration);
    }

    public boolean canSetEnding(long position, long duration) {
        return position > 0 && duration > 0 && duration - position <= Constant.getOpEdLimit(duration);
    }

    public int getVideoWidth() {
        return videoSize == null ? 0 : videoSize.width;
    }

    public int getVideoHeight() {
        return videoSize == null ? 0 : videoSize.height;
    }

    public long getPosition() {
        return player.getCurrentPosition();
    }

    public String getSizeText() {
        return (getVideoWidth() == 0 && getVideoHeight() == 0) ? "" : getVideoWidth() + " x " + getVideoHeight();
    }

    public String getDecodeText() {
        return ResUtil.getStringArray(R.array.select_decode)[effectiveDecode()];
    }

    private int effectiveDecode() {
        if (forceSoftware) return PlayerEngine.SOFT;
        if (decode != PlayerEngine.SOFT) return PlayerEngine.HARD;
        if (engine != null && engine.getType() == PlayerEngine.Type.MPV) return PlayerEngine.SOFT;
        return config.preferSoftwareAudio || config.preferSoftwareVideo ? PlayerEngine.SOFT : PlayerEngine.HARD;
    }

    public boolean canSetAudioSetting() {
        return effects.canSetAudioSetting();
    }

    public AudioEffectBands getAudioSettingBands() {
        return effects.getAudioSettingBands();
    }

    public int getAudioSettingError() {
        return effects.getAudioSettingError();
    }

    public boolean canSetVideoSetting() {
        return effects.canSetVideoSetting();
    }

    public int getVideoSettingError() {
        return effects.getVideoSettingError();
    }

    public boolean supportsVideoSharpness() {
        return effects.supportsVideoSharpness();
    }

    public int getEngine() {
        return isMpvEngine() ? PlayerSetting.ENGINE_MPV : PlayerSetting.ENGINE_EXO;
    }

    public void setEngine(int targetEngine) {
        PlayerSetting.putEngine(targetEngine);
        EffectiveConfig next = EffectiveConfig.fromCurrentSettings();
        boolean unchanged = next.equals(config) && PlayerEngineFactory.matches(engine, spec, next, null);
        sessionEngineOverride = null;
        engineSwitchUsed = false;
        softwareFallbackUsed = false;
        retry = 0;
        if (unchanged) return;
        PlaybackSnapshot snapshot = PlaybackSnapshot.capture(player);
        config = next;
        rebuildEngine();
        if (!isEmpty()) {
            startCurrent(snapshot.positionMs());
            snapshot.restore(player);
        }
    }

    public String getPositionTime(long delta) {
        return Util.timeMs(Math.clamp(getPosition() + delta, 0, Math.max(0, getDuration())));
    }

    public long getDuration() {
        return player.getDuration();
    }

    public String getDurationTime() {
        return Util.timeMs(Math.max(0, getDuration()));
    }

    /** 外挂字幕编码检测：非 UTF-8 文件统一转为 UTF-8 回写，EXO/MPV 双端生效 */
    private void normalizeSubtitleCharset(Sub sub) {
        if (sub == null) return;
        try {
            String url = sub.getUrl();
            if (url == null || !url.startsWith("file:")) return;
            java.io.File file = new java.io.File(java.net.URI.create(url).getPath());
            if (!file.isFile() || file.length() == 0 || file.length() > 4L * 1024 * 1024) return;
            byte[] bytes = java.nio.file.Files.readAllBytes(file.toPath());
            int head = (int) Math.min(bytes.length, 65536);
            byte[] headBytes = java.util.Arrays.copyOf(bytes, head);
            java.nio.charset.Charset detected = com.firefly.tv.player.subs.SubtitleCharsetDetector.INSTANCE.detectCharset(headBytes, 0, head, sub.getLang());
            if (detected == null || java.nio.charset.StandardCharsets.UTF_8.name().equalsIgnoreCase(detected.name())) return;
            String text = com.firefly.tv.player.subs.SubtitleCharsetDetector.INSTANCE.decode(bytes, 0, bytes.length, sub.getLang());
            java.nio.file.Files.write(file.toPath(), text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (Throwable e) {
            // 检测/转码失败不影响原字幕播放
        }
    }

    public void setSub(Sub sub) {
        normalizeSubtitleCharset(sub);
        if (spec != null) spec.setSub(sub);
        if (engine.addSubtitle(sub)) play();
        else startCurrent();
    }

    public void setFormat(String format) {
        if (spec != null) spec.setFormat(format);
        startCurrent();
    }

    public void selectChapter(MediaChapter chapter) {
        player.selectChapter(chapter);
    }

    public void selectEdition(MediaEdition edition) {
        player.selectEdition(edition);
    }

    public void setDanmakuConfig(DanmakuConfig config) {
        danmakuConfig = config;
        callback.onDanmakuConfigChanged(danmakuConfig);
    }

    public void setDanmakuEnabled(boolean enabled) {
        if (danmakuEnabled == enabled) return;
        danmakuEnabled = enabled;
        callback.onDanmakuEnabledChanged(danmakuEnabled);
    }

    public void setSubtitleSettingStyle() {
        if (engine != null) engine.setSubtitleStyle();
    }

    public void sendDanmaku(String text) {
        callback.onDanmakuSent(text);
    }

    public float setSpeed(float speed) {
        if (!player.isCommandAvailable(Player.COMMAND_SET_SPEED_AND_PITCH)) return getSpeed();
        player.setPlaybackParameters(player.getPlaybackParameters().withSpeed(SpeedSetting.clamp(speed)));
        return getSpeed();
    }

    public float toggleSpeed() {
        return setSpeed(getSpeed() == 1 ? SpeedSetting.getLongPress() : 1);
    }

    public boolean supportsSkipSilence() {
        return effects.supportsSkipSilence();
    }

    public boolean isSkipSilence() {
        return effects.isSkipSilence();
    }

    public void setSkipSilenceEnabled(boolean enabled) {
        effects.setSkipSilenceEnabled(enabled);
    }

    public void setTrack(List<Track> tracks) {
        if (!tracks.isEmpty()) TrackUtil.setTrackSelection(player, tracks);
    }

    public void setVideoSetting(int preset) {
        effects.setVideoSetting(preset);
    }

    public void refreshVideoSetting() {
        effects.refreshVideoSetting();
    }

    public void previewVideoSetting(boolean original) {
        effects.previewVideoSetting(original);
    }

    public void setAudioSetting(int preset) {
        effects.setAudioSetting(preset);
    }

    public void refreshAudioSetting() {
        effects.refreshAudioSetting();
    }

    public void previewAudioSetting(boolean original) {
        effects.previewAudioSetting(original);
    }

    private boolean isMpvEngine() {
        return engine != null && engine.getType() == PlayerEngine.Type.MPV;
    }

    public void play() {
        player.play();
    }

    public void pause() {
        player.pause();
    }

    public void stop() {
        engine.stop();
        stopParse();
    }

    public void clearMediaItems() {
        player.clearMediaItems();
    }

    public boolean isRepeatOne() {
        return player.getRepeatMode() == Player.REPEAT_MODE_ONE;
    }

    public void setRepeatOne(boolean repeat) {
        player.setRepeatMode(repeat ? Player.REPEAT_MODE_ONE : Player.REPEAT_MODE_OFF);
    }

    public void replay(long positionMs) {
        if (positionMs == C.TIME_UNSET) player.seekToDefaultPosition();
        else player.seekTo(positionMs);
        player.play();
    }

    public void seekTo(long time) {
        player.seekTo(time);
    }

    public long getTextOffsetMs() {
        return player.isCommandAvailable(Player.COMMAND_GET_TEXT_OFFSET) ? player.getTextOffsetMs() : 0;
    }

    public void setTextOffsetMs(long offsetMs) {
        if (player.isCommandAvailable(Player.COMMAND_SET_TEXT_OFFSET)) player.setTextOffsetMs(offsetMs);
    }

    public long getAudioOffsetMs() {
        return player.isCommandAvailable(Player.COMMAND_GET_AUDIO_OFFSET) ? player.getAudioOffsetMs() : 0;
    }

    public void setAudioOffsetMs(long offsetMs) {
        if (player.isCommandAvailable(Player.COMMAND_SET_AUDIO_OFFSET)) player.setAudioOffsetMs(offsetMs);
    }

    public void reset() {
        App.removeCallbacks(runnable);
        retry = 0;
    }

    private void refreshEffectiveConfig() {
        EffectiveConfig next = EffectiveConfig.fromCurrentSettings();
        if (config.equals(next)) return;
        config = next;
        rebuildEngine();
    }

    private void rebuildEngine() {
        PlayerEngine old = engine;
        player.removeListener(listener);
        if (diagnosticListener != null) player.removeListener(diagnosticListener);
        engine = PlayerEngineFactory.create(decode, listener, config);
        setPlayer(engine.getPlayer());
        pendingPreload = null;
        old.release();
    }

    private void resetSessionFallbackState() {
        retry = 0;
        softwareFallbackUsed = false;
        forceSoftware = false;
        engineSwitchUsed = false;
        sessionEngineOverride = null;
        CodecCapabilityCache.get().clear();
    }

    public void clear() {
        spec = null;
    }

    public boolean preload(PlaySpec spec, long startPositionMs) {
        if (!canPreloadNext() || spec == null || !PlayerEngineFactory.matches(engine, spec, config, sessionEngineOverride)) return false;
        pendingPreload = new PendingPreload(spec.checkUa(), Math.max(0, startPositionMs));
        startPreloadIfReady();
        return true;
    }

    public void clearPreload() {
        pendingPreload = null;
        if (engine != null) engine.clearPreload();
    }

    public void resetTrack() {
        TrackUtil.reset(player);
    }

    public void toggleDecode() {
        setDecode(isHard() ? PlayerEngine.SOFT : PlayerEngine.HARD);
    }

    private void handleDecodeError(PlaybackException e) {
        if (!config.decodeRetry) {
            callback.onError(engine.getErrorMessage(e));
            return;
        }
        if (engineSwitchUsed && engine.getType() == PlayerEngine.Type.MPV) {
            callback.onError(engine.getErrorMessage(e));
            return;
        }
        if (maybeSoftwareFallback(e)) return;
        if (++retry > 1) {
            if (canSwitchToMpv(e)) switchToMpv();
            else callback.onError(engine.getErrorMessage(e));
        } else retryDecode(isHard() ? PlayerEngine.SOFT : PlayerEngine.HARD, false);
    }

    private void retryDecode(int decode, boolean forceSoftware) {
        setDecode(decode, forceSoftware);
        PlaybackSnapshot snapshot = PlaybackSnapshot.capture(player);
        startCurrent(snapshot.positionMs());
        snapshot.restore(player);
    }

    private void setDecode(int decode) {
        setDecode(decode, false);
    }

    private void setDecode(int decode, boolean forceSoftware) {
        this.decode = decode;
        this.forceSoftware = forceSoftware;
        engine.setDecode(decode, forceSoftware);
        updateDecodeDiagnostics();
        callback.onDecodeChanged();
    }

    private void updateDecodeDiagnostics() {
        int effective = effectiveDecode();
        PlaybackMetrics.get().onDecodeMode(diagnosticAttemptToken, effective == PlayerEngine.SOFT ? "SOFT" : "HARD", forceSoftware);
    }

    private boolean maybeSoftwareFallback(PlaybackException e) {
        if (softwareFallbackUsed || engine == null || player == null) return false;
        Format video = getSelectedVideoFormat();
        if (video == null && (e.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED || e.errorCode == PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED)) {
            for (Tracks.Group group : player.getCurrentTracks().getGroups()) {
                if (group.getType() == C.TRACK_TYPE_VIDEO && group.length > 0) {
                    video = group.getTrackFormat(0);
                    break;
                }
            }
        }
        if (video == null || video.sampleMimeType == null || MimeTypes.VIDEO_DOLBY_VISION.equals(video.sampleMimeType)) return false;
        CodecCapabilityCache.Support support = CodecCapabilityCache.get().get(video.sampleMimeType, video.drmInitData != null, config.tunneling, config.dolbyVisionOutputPolicy);
        if (support != CodecCapabilityCache.Support.SOFTWARE_ONLY) return false;
        softwareFallbackUsed = true;
        retryDecode(PlayerEngine.SOFT, true);
        return true;
    }

    private boolean canSwitchToMpv(PlaybackException e) {
        if (!canSwitchToMpvForAction()) return false;
        return switch (e.errorCode) {
            case PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED, PlaybackException.ERROR_CODE_DECODING_FAILED,
                    PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED, PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
                    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED, PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED -> true;
            default -> false;
        };
    }

    private void switchToMpv() {
        if (!canSwitchToMpvForAction()) return;
        PlaybackSnapshot snapshot = PlaybackSnapshot.capture(player);
        App.removeCallbacks(runnable);
        PlayerEngine old = engine;
        player.removeListener(listener);
        if (diagnosticListener != null) player.removeListener(diagnosticListener);
        sessionEngineOverride = PlayerEngine.Type.MPV;
        engineSwitchUsed = true;
        engine = PlayerEngineFactory.create(decode, PlayerEngine.Type.MPV, listener, config);
        setPlayer(engine.getPlayer());
        pendingPreload = null;
        old.clearPreload();
        old.release();
        retry = 0;
        initTrack = false;
        setMediaItem(Constant.TIMEOUT_PLAY, snapshot.positionMs());
        snapshot.restore(player);
        notifyDanmakuSourceChanged();
        callback.onDecodeChanged();
    }

    private boolean canSwitchToMpvForAction() {
        return config.autoSwitchEngine && PlayerEngineFactory.isMpvReady() && !engineSwitchUsed && engine != null && engine.getType() == PlayerEngine.Type.EXO && spec != null && spec.getDrm() == null && !"smb".equals(com.firefly.tv.utils.UrlUtil.scheme(spec.getUrl()));
    }

    private boolean isHard() {
        return effectiveDecode() == PlayerEngine.HARD;
    }

    private void onPlayTimeout() {
        callback.onError(ResUtil.getString(R.string.error_play_timeout));
        stop();
    }

    private void ensureEngine(PlaySpec spec) {
        if (PlayerEngineFactory.matches(engine, spec, config, sessionEngineOverride)) return;
        PlayerEngine old = engine;
        player.removeListener(listener);
        if (diagnosticListener != null) player.removeListener(diagnosticListener);
        engine = PlayerEngineFactory.create(decode, spec, listener, config, sessionEngineOverride);
        setPlayer(engine.getPlayer());
        old.release();
    }

    public void browse(PlaySpec spec, long startPositionMs) {
        reset();
        clear();
        stopParse();
        start(spec, Constant.TIMEOUT_PLAY, startPositionMs);
    }

    public void start(PlaySpec spec, long timeout) {
        start(spec, timeout, C.TIME_UNSET);
    }

    public void start(PlaySpec spec, long timeout, long startPositionMs) {
        refreshEffectiveConfig();
        PlaybackMetrics.get().newSession();
        resetSessionFallbackState();
        diagnosticAttemptToken = -1;
        bindDiagnosticListener(-1);
        this.spec = spec;
        setMediaItem(timeout, startPositionMs);
    }

    public void parse(String key, Result result, boolean useParse, MediaMetadata metadata) {
        parse(key, result, useParse, metadata, C.TIME_UNSET);
    }

    public void parse(String key, Result result, boolean useParse, MediaMetadata metadata, long startPositionMs) {
        refreshEffectiveConfig();
        PlaybackMetrics.get().newSession();
        resetSessionFallbackState();
        diagnosticAttemptToken = -1;
        bindDiagnosticListener(-1);
        stopParse();
        pendingStartPositionMs = startPositionMs;
        spec = PlaySpec.fromParse(result, key, metadata);
        parseJob = ParseJob.create(this).start(result, useParse);
    }

    private void stopParse() {
        if (parseJob != null) parseJob.stop();
        parseJob = null;
        pendingStartPositionMs = C.TIME_UNSET;
    }

    private void setMediaItem(long timeout, long startPositionMs) {
        if (spec == null || spec.getUrl() == null) return;
        ensureEngine(spec.checkUa());
        pendingPreload = null;
        initTrack = false;
        diagnosticAttemptToken = PlaybackMetrics.get().newAttempt(engine.getType().name());
        engine.setDiagnosticAttemptToken(diagnosticAttemptToken);
        updateDecodeDiagnostics();
        bindDiagnosticListener(diagnosticAttemptToken);
        engine.start(spec, startPositionMs);
        notifyDanmakuSourceChanged();
        App.post(runnable, timeout);
        callback.onPrepare();
    }

    private void startCurrent() {
        startCurrent(getPosition());
    }

    private void startCurrent(long startPositionMs) {
        setMediaItem(Constant.TIMEOUT_PLAY, startPositionMs);
    }

    private void startPreloadIfReady() {
        PendingPreload preload = pendingPreload;
        if (preload == null || player.getPlaybackState() != Player.STATE_READY) return;
        pendingPreload = null;
        engine.preload(preload.spec(), preload.startPositionMs());
    }

    @Nullable
    public Uri getSelectedDanmakuUri() {
        Danmaku item = spec != null ? spec.getSelectedDanmaku() : null;
        return item == null ? null : item.getUri();
    }

    public void setDanmaku(Danmaku item) {
        if (spec == null) return;
        spec.selectDanmaku(item);
        notifyDanmakuSourceChanged();
    }

    public void toggleDanmaku(Danmaku item) {
        if (spec == null) return;
        spec.toggleDanmaku(item);
        notifyDanmakuSourceChanged();
    }

    public void addDanmaku(Danmaku item) {
        if (spec != null) spec.addDanmaku(item);
    }

    @Override
    public void onParseSuccess(Map<String, String> headers, String url, String from) {
        if (!TextUtils.isEmpty(from)) Notify.show(ResUtil.getString(R.string.parse_from, from));
        if (headers != null) headers.remove(HttpHeaders.RANGE);
        if (spec != null) spec.setHeaders(headers);
        if (spec != null) spec.setUrl(url);
        startCurrent(pendingStartPositionMs);
        pendingStartPositionMs = C.TIME_UNSET;
    }

    @Override
    public void onParseError() {
        pendingStartPositionMs = C.TIME_UNSET;
        callback.onError(ResUtil.getString(R.string.error_play_parse));
    }

    public interface Callback {

        void onPrepare();

        void onTracksChanged();

        void onDecodeChanged();

        void onMediaOptionsChanged();

        void onError(String msg);

        void onPlayerRebuild(Player newPlayer);

        void onDanmakuSourceChanged(Uri uri);

        void onDanmakuConfigChanged(DanmakuConfig config);

        void onDanmakuEnabledChanged(boolean enabled);

        void onDanmakuSent(String text);
    }

    private record PendingPreload(PlaySpec spec, long startPositionMs) {
    }

    private record PlaybackSnapshot(long positionMs, boolean playWhenReady, PlaybackParameters playbackParameters, int repeatMode, float volume, long audioOffsetMs, long textOffsetMs) {

        private static PlaybackSnapshot capture(Player player) {
            float volume = player.isCommandAvailable(Player.COMMAND_GET_VOLUME) ? player.getVolume() : Float.NaN;
            long audioOffsetMs = player.isCommandAvailable(Player.COMMAND_GET_AUDIO_OFFSET) ? player.getAudioOffsetMs() : C.TIME_UNSET;
            long textOffsetMs = player.isCommandAvailable(Player.COMMAND_GET_TEXT_OFFSET) ? player.getTextOffsetMs() : C.TIME_UNSET;
            return new PlaybackSnapshot(player.getCurrentPosition(), player.getPlayWhenReady(), player.getPlaybackParameters(), player.getRepeatMode(), volume, audioOffsetMs, textOffsetMs);
        }

        private void restore(Player player) {
            if (player.isCommandAvailable(Player.COMMAND_SET_SPEED_AND_PITCH)) player.setPlaybackParameters(playbackParameters);
            if (player.isCommandAvailable(Player.COMMAND_SET_REPEAT_MODE)) player.setRepeatMode(repeatMode);
            if (!Float.isNaN(volume) && player.isCommandAvailable(Player.COMMAND_SET_VOLUME)) player.setVolume(volume);
            if (audioOffsetMs != C.TIME_UNSET && player.isCommandAvailable(Player.COMMAND_SET_AUDIO_OFFSET)) player.setAudioOffsetMs(audioOffsetMs);
            if (textOffsetMs != C.TIME_UNSET && player.isCommandAvailable(Player.COMMAND_SET_TEXT_OFFSET)) player.setTextOffsetMs(textOffsetMs);
            if (player.isCommandAvailable(Player.COMMAND_PLAY_PAUSE)) player.setPlayWhenReady(playWhenReady);
        }
    }

    private final class AttemptDiagnosticListener implements Player.Listener {

        private final long attemptToken;

        AttemptDiagnosticListener(long attemptToken) {
            this.attemptToken = attemptToken;
        }

        @Override
        public void onPlaybackStateChanged(int state) {
            PlaybackMetrics.get().onPlaybackStateChanged(attemptToken, state);
        }

        @Override
        public void onRenderedFirstFrame() {
            PlaybackMetrics.get().onRenderedFirstFrame(attemptToken, SystemClock.elapsedRealtime());
        }

        @Override
        public void onPlayerError(@NonNull PlaybackException e) {
            PlaybackMetrics.get().onError(attemptToken, String.valueOf(e.errorCode));
        }
    }

    private final Player.Listener listener = new Player.Listener() {

        @Override
        public void onPlaybackStateChanged(int state) {
            if (state == Player.STATE_READY || state == Player.STATE_ENDED) App.removeCallbacks(runnable);
            if (state == Player.STATE_ENDED) CacheMaintenance.converge();
            if (state == Player.STATE_READY) startPreloadIfReady();
        }

        @Override
        public void onVideoSizeChanged(@NonNull VideoSize size) {
            videoSize = size;
        }

        @Override
        public void onTracksChanged(@NonNull Tracks tracks) {
            if (tracks.isEmpty() || initTrack) return;
            setTrack(Track.find(getKey()));
            callback.onTracksChanged();
            initTrack = true;
        }

        @Override
        public void onMediaChaptersChanged(@NonNull List<MediaChapter> chapters) {
            callback.onMediaOptionsChanged();
        }

        @Override
        public void onMediaEditionsChanged(@NonNull List<MediaEdition> editions) {
            callback.onMediaOptionsChanged();
        }

        @Override
        public void onPlayerError(@NonNull PlaybackException e) {
            if (spec == null) return;
            PlayerEngine.ErrorAction action = engine.handleError(e);
            long nextAttemptToken = engine.getDiagnosticAttemptToken();
            if (nextAttemptToken != diagnosticAttemptToken) {
                diagnosticAttemptToken = nextAttemptToken;
                bindDiagnosticListener(nextAttemptToken);
            }
            if (action != PlayerEngine.ErrorAction.RECOVERED) App.removeCallbacks(runnable);
            switch (action) {
                case DECODE -> handleDecodeError(e);
                case SWITCH_ENGINE -> {
                    if (canSwitchToMpvForAction()) switchToMpv();
                    else callback.onError(engine.getErrorMessage(e));
                }
                case RECOVERED -> notifyDanmakuSourceChanged();
                case FATAL -> callback.onError(engine.getErrorMessage(e));
            }
        }
    };
}
