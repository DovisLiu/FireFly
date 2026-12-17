package com.firefly.tv.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;

import androidx.viewbinding.ViewBinding;

import com.firefly.tv.R;
import com.firefly.tv.databinding.ActivitySettingPreloadBinding;
import com.firefly.tv.player.PlayerManager;
import com.firefly.tv.player.config.EffectiveConfig;
import com.firefly.tv.server.Server;
import com.firefly.tv.service.PlaybackService;
import com.firefly.tv.setting.PerformanceSetting;
import com.firefly.tv.setting.PlayerSetting;
import com.firefly.tv.setting.PreloadSetting;
import com.firefly.tv.setting.Setting;
import com.firefly.tv.ui.base.BaseActivity;
import com.firefly.tv.ui.dialog.PreloadDialog;
import com.firefly.tv.utils.FileUtil;

public class SettingPreloadActivity extends BaseActivity {

    private ActivitySettingPreloadBinding mBinding;

    public static void start(Activity activity) {
        activity.startActivity(new Intent(activity, SettingPreloadActivity.class));
    }

    @Override
    protected ViewBinding getBinding() {
        return mBinding = ActivitySettingPreloadBinding.inflate(getLayoutInflater());
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        mBinding.preload.requestFocus();
        refresh();
    }

    @Override
    protected void initEvent() {
        mBinding.preload.setOnClickListener(this::setPreload);
        mBinding.preloadNext.setOnClickListener(this::setPreloadNext);
        mBinding.decoderPrewarm.setOnClickListener(this::setDecoderPrewarm);
        mBinding.preloadSize.setOnClickListener(view -> PreloadDialog.show(this, PreloadDialog.SIZE));
        mBinding.preloadTime.setOnClickListener(view -> PreloadDialog.show(this, PreloadDialog.TIME));
        mBinding.preloadThread.setOnClickListener(view -> PreloadDialog.show(this, PreloadDialog.THREADS));
    }

    private EffectiveConfig sessionConfig() {
        PlaybackService service = Server.get().getService();
        PlayerManager player = service == null ? null : service.player();
        return player == null ? null : player.getEffectiveConfig();
    }

    private boolean isLightweight(EffectiveConfig config) {
        return config == null ? PerformanceSetting.isLightweight() : config.lightweight;
    }

    private void refresh() {
        EffectiveConfig config = sessionConfig();
        boolean lightweight = isLightweight(config);
        String takeover = getString(R.string.player_perf_lightweight_takeover);
        mBinding.preloadText.setText(lightweight ? takeover : Setting.getSwitch(config == null ? PreloadSetting.isEnabled() : config.preloadEnabled));
        mBinding.preloadNextText.setText(lightweight ? takeover : Setting.getSwitch(config == null ? PreloadSetting.isNextEpisodeEnabled() : config.nextEpisodePreloadEnabled));
        mBinding.decoderPrewarmText.setText(lightweight ? takeover : Setting.getSwitch(config == null ? PerformanceSetting.isDecoderPrewarm() : config.decoderPrewarm));
        setPreloadThreadsText();
        setPreloadSizeText();
        setPreloadTimeText();
        setVisible(config, lightweight);
    }

    private void setVisible(EffectiveConfig config, boolean lightweight) {
        boolean exo = config == null ? PlayerSetting.isExo() : config.engineType == PlayerSetting.ENGINE_EXO;
        boolean preload = config == null ? PreloadSetting.isEnabled() : config.preloadEnabled;
        boolean next = config == null ? PreloadSetting.isNextEpisodeEnabled() : config.nextEpisodePreloadEnabled;
        boolean prewarmVisible = !lightweight && exo && preload && next;
        mBinding.preloadTime.setVisibility(!lightweight && preload ? View.VISIBLE : View.GONE);
        mBinding.preloadNext.setVisibility(!lightweight && preload && exo ? View.VISIBLE : View.GONE);
        mBinding.decoderPrewarm.setVisibility(prewarmVisible ? View.VISIBLE : View.GONE);
        mBinding.preloadSize.setVisibility(!lightweight && preload && exo ? View.VISIBLE : View.GONE);
        mBinding.preloadThread.setVisibility(!lightweight && preload && exo ? View.VISIBLE : View.GONE);
    }

    private void setPreload(View view) {
        if (isLightweight(sessionConfig())) {
            refresh();
            return;
        }
        PreloadSetting.putEnabled(!PreloadSetting.isEnabled());
        refresh();
    }

    private void setPreloadNext(View view) {
        if (isLightweight(sessionConfig())) {
            refresh();
            return;
        }
        PreloadSetting.putNextEpisodeEnabled(!PreloadSetting.isNextEpisodeEnabled());
        refresh();
    }

    private void setDecoderPrewarm(View view) {
        EffectiveConfig config = sessionConfig();
        boolean exo = config == null ? PlayerSetting.isExo() : config.engineType == PlayerSetting.ENGINE_EXO;
        boolean preload = config == null ? PreloadSetting.isEnabled() : config.preloadEnabled;
        boolean next = config == null ? PreloadSetting.isNextEpisodeEnabled() : config.nextEpisodePreloadEnabled;
        if (isLightweight(config) || !exo || !preload || !next) {
            refresh();
            return;
        }
        PerformanceSetting.putDecoderPrewarm(!PerformanceSetting.isDecoderPrewarm());
        refresh();
    }

    public void setPreload(int type, int value) {
        if (type == PreloadDialog.THREADS) {
            PreloadSetting.putThreads(value);
            setPreloadThreadsText();
        } else if (type == PreloadDialog.SIZE) {
            PreloadSetting.putSizeMb(value);
            setPreloadSizeText();
        } else if (type == PreloadDialog.TIME) {
            PreloadSetting.putTimeSeconds(value);
            setPreloadTimeText();
        }
    }

    private void setPreloadSizeText() {
        mBinding.preloadSizeText.setText(FileUtil.byteCountToDisplaySize(PreloadSetting.getSizeBytes()));
    }

    private void setPreloadTimeText() {
        mBinding.preloadTimeText.setText(getString(R.string.player_preload_time_value, PreloadSetting.getTimeSeconds()));
    }

    private void setPreloadThreadsText() {
        mBinding.preloadThreadText.setText(getString(R.string.player_preload_threads_value, PreloadSetting.getThreads()));
    }
}
