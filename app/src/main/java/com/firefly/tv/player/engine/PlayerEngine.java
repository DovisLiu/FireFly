package com.firefly.tv.player.engine;

import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;

import com.firefly.tv.bean.Sub;
import com.firefly.tv.player.config.EffectiveConfig;
import com.firefly.tv.player.effect.PlayerEffect;
import com.firefly.tv.player.media.PlaySpec;

public interface PlayerEngine {

    // Firefly media3 fork 的 C.DECODE_SOFTWARE / C.DECODE_HARDWARE（公开 AAR 无此常量，用字面量）
    int SOFT = 0;
    int HARD = 1;

    Type getType();

    EffectiveConfig getEffectiveConfig();

    default void setDiagnosticAttemptToken(long attemptToken) {
    }

    default long getDiagnosticAttemptToken() {
        return -1;
    }

    Player getPlayer();

    int getAudioChannelCount();

    void release();

    void setDecode(int decode);

    default void setDecode(int decode, boolean forceSoftware) {
        setDecode(decode);
    }

    default PlayerEffect getEffect() {
        return PlayerEffect.NONE;
    }

    void start(PlaySpec spec, long startPositionMs);

    default void preload(PlaySpec spec, long startPositionMs) {
    }

    default void clearPreload() {
    }

    void stop();

    default void setSubtitleStyle() {
    }

    default boolean addSubtitle(Sub sub) {
        return false;
    }

    String getErrorMessage(PlaybackException e);

    ErrorAction handleError(PlaybackException e);

    enum ErrorAction {
        RECOVERED,
        DECODE,
        SWITCH_ENGINE,
        FATAL
    }

    enum Type {
        EXO,
        MPV
    }
}
