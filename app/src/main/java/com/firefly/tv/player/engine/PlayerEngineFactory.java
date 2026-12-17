package com.firefly.tv.player.engine;

import static com.firefly.tv.player.engine.PlayerEngine.Type.EXO;
import static com.firefly.tv.player.engine.PlayerEngine.Type.MPV;

import androidx.media3.common.Player;

import com.firefly.tv.player.config.EffectiveConfig;
import com.firefly.tv.player.exo.ExoPlayerEngine;
import com.firefly.tv.player.media.PlaySpec;
import com.firefly.tv.player.mpv.MpvPlayerEngine;
import com.firefly.tv.player.mpv.MpvUtil;
import com.firefly.tv.setting.PlayerSetting;
import com.firefly.tv.utils.UrlUtil;

public final class PlayerEngineFactory {

    public static PlayerEngine create(int decode, Player.Listener listener, EffectiveConfig config) {
        return create(decode, resolve(config, null), listener, config);
    }

    public static PlayerEngine create(int decode, PlaySpec spec, Player.Listener listener, EffectiveConfig config, PlayerEngine.Type sessionOverride) {
        return create(decode, resolve(config, spec, sessionOverride), listener, config);
    }

    public static PlayerEngine create(int decode, PlayerEngine.Type type, Player.Listener listener, EffectiveConfig config) {
        return switch (type) {
            case EXO -> new ExoPlayerEngine(decode, listener, config);
            case MPV -> new MpvPlayerEngine(decode, listener, config);
        };
    }

    public static boolean matches(PlayerEngine engine, PlaySpec spec, EffectiveConfig config, PlayerEngine.Type sessionOverride) {
        return engine != null && engine.getType() == resolve(config, spec, sessionOverride);
    }

    public static PlayerEngine.Type resolve(EffectiveConfig config, PlaySpec spec) {
        return resolve(config, spec, null);
    }

    public static PlayerEngine.Type resolve(EffectiveConfig config, PlaySpec spec, PlayerEngine.Type sessionOverride) {
        if (requiresExo(spec)) return EXO;
        if (!isMpvReady()) return EXO;
        if (sessionOverride != null) return sessionOverride;
        return config.engineType == PlayerSetting.ENGINE_MPV ? MPV : EXO;
    }

    private static boolean requiresExo(PlaySpec spec) {
        return spec != null && (spec.getDrm() != null || "smb".equals(UrlUtil.scheme(spec.getUrl())));
    }

    public static boolean isMpvReady() {
        return MpvUtil.isAvailable();
    }
}
