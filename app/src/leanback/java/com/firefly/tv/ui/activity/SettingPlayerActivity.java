package com.firefly.tv.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;

import androidx.viewbinding.ViewBinding;

import com.firefly.tv.R;
import com.firefly.tv.databinding.ActivitySettingPlayerBinding;
import com.firefly.tv.impl.BufferListener;
import com.firefly.tv.impl.UaListener;
import com.firefly.tv.player.PlayerManager;
import com.firefly.tv.player.config.EffectiveConfig;
import com.firefly.tv.player.mpv.MpvUtil;
import com.firefly.tv.server.Server;
import com.firefly.tv.service.PlaybackService;
import com.firefly.tv.setting.PerformanceSetting;
import com.firefly.tv.setting.PlayerSetting;
import com.firefly.tv.setting.Setting;
import com.firefly.tv.ui.base.BaseActivity;
import com.firefly.tv.ui.dialog.BufferDialog;
import com.firefly.tv.ui.dialog.MpvConfDialog;
import com.firefly.tv.ui.dialog.UaDialog;
import com.firefly.tv.utils.ResUtil;

public class SettingPlayerActivity extends BaseActivity implements UaListener, BufferListener {

    private ActivitySettingPlayerBinding mBinding;
    private String[] render;
    private String[] scale;
    private String[] engine;

    public static void start(Activity activity) {
        activity.startActivity(new Intent(activity, SettingPlayerActivity.class));
    }

    @Override
    protected ViewBinding getBinding() {
        return mBinding = ActivitySettingPlayerBinding.inflate(getLayoutInflater());
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        setVisible();
        setPlaybackModeText();
        refreshPerformanceTexts();
        mBinding.engine.requestFocus();
        mBinding.adblockText.setText(Setting.getSwitch(Setting.isAdblock()));
        mBinding.mpvVulkanText.setText(Setting.getSwitch(PlayerSetting.isMpvVulkan()));
        mBinding.mpvGpuNextText.setText(Setting.getSwitch(PlayerSetting.isMpvGpuNext()));
        mBinding.backgroundText.setText(Setting.getSwitch(PlayerSetting.isBackgroundOn()));
        mBinding.scaleText.setText((scale = ResUtil.getStringArray(R.array.select_scale))[PlayerSetting.getScale()]);
    }

    @Override
    protected void initEvent() {
        mBinding.engine.setOnClickListener(this::setEngine);
        mBinding.lightweight.setOnClickListener(this::setLightweight);
        mBinding.adaptiveDowngrade.setOnClickListener(this::setAdaptiveDowngrade);
        mBinding.forceHighest.setOnClickListener(this::setForceHighest);
        mBinding.decodeRetry.setOnClickListener(this::setDecodeRetry);
        mBinding.autoSwitchEngine.setOnClickListener(this::setAutoSwitchEngine);
        mBinding.frameRateMatching.setOnClickListener(this::setFrameRateMatching);
        mBinding.audioDecoderFallback.setOnClickListener(this::setAudioDecoderFallback);
        mBinding.decode.setOnClickListener(this::onDecodeSetting);
        mBinding.adblock.setOnClickListener(this::setAdblock);
        mBinding.mpvConf.setOnClickListener(this::onMpvConf);
        mBinding.mpvGpuNext.setOnClickListener(this::setMpvGpuNext);
        mBinding.mpvVulkan.setOnClickListener(this::setMpvVulkan);
        mBinding.render.setOnClickListener(this::setRender);
        mBinding.scale.setOnClickListener(this::setScale);
        mBinding.background.setOnClickListener(this::onBackground);
        mBinding.buffer.setOnClickListener(this::onBuffer);
        mBinding.preload.setOnClickListener(this::onPreloadSetting);
        mBinding.ua.setOnClickListener(this::onUa);
    }

    private EffectiveConfig sessionConfig() {
        PlaybackService service = Server.get().getService();
        PlayerManager player = service == null ? null : service.player();
        return player == null ? null : player.getEffectiveConfig();
    }

    private boolean isLightweight(EffectiveConfig config) {
        return config == null ? PerformanceSetting.isLightweight() : config.lightweight;
    }

    private void refreshPerformanceTexts() {
        EffectiveConfig config = sessionConfig();
        boolean lightweight = isLightweight(config);
        mBinding.lightweightText.setText(Setting.getSwitch(lightweight));
        mBinding.adaptiveDowngradeText.setText(Setting.getSwitch(config == null ? PerformanceSetting.isAdaptiveDowngrade() : config.adaptiveDowngrade));
        mBinding.forceHighestText.setText(lightweight ? getString(R.string.player_perf_lightweight_takeover) : Setting.getSwitch(config == null ? PerformanceSetting.isForceHighest() : config.forceHighest));
        mBinding.decodeRetryText.setText(Setting.getSwitch(config == null ? PerformanceSetting.isDecodeRetry() : config.decodeRetry));
        mBinding.autoSwitchEngineText.setText(Setting.getSwitch(config == null ? PerformanceSetting.isAutoSwitchEngine() : config.autoSwitchEngine));
        mBinding.frameRateMatchingText.setText(Setting.getSwitch(config == null ? PerformanceSetting.isFrameRateMatching() : config.frameRateMatching));
        mBinding.audioDecoderFallbackText.setText(Setting.getSwitch(config == null ? PerformanceSetting.isAudioDecoderFallback() : config.audioDecoderFallback));
        mBinding.bufferText.setText(lightweight ? getString(R.string.player_perf_lightweight_takeover) : String.valueOf(PlayerSetting.getBuffer()));
    }

    private void setLightweight(View view) {
        PerformanceSetting.putLightweight(!PerformanceSetting.isLightweight());
        setPlaybackModeText();
        refreshPerformanceTexts();
    }

    private void setAdaptiveDowngrade(View view) {
        PerformanceSetting.putAdaptiveDowngrade(!PerformanceSetting.isAdaptiveDowngrade());
        refreshPerformanceTexts();
    }

    private void setForceHighest(View view) {
        if (isLightweight(sessionConfig())) {
            refreshPerformanceTexts();
            return;
        }
        PerformanceSetting.putForceHighest(!PerformanceSetting.isForceHighest());
        refreshPerformanceTexts();
    }

    private void setDecodeRetry(View view) {
        PerformanceSetting.putDecodeRetry(!PerformanceSetting.isDecodeRetry());
        refreshPerformanceTexts();
    }

    private void setAutoSwitchEngine(View view) {
        PerformanceSetting.putAutoSwitchEngine(!PerformanceSetting.isAutoSwitchEngine());
        refreshPerformanceTexts();
    }

    private void setFrameRateMatching(View view) {
        PerformanceSetting.putFrameRateMatching(!PerformanceSetting.isFrameRateMatching());
        refreshPerformanceTexts();
    }

    private void setAudioDecoderFallback(View view) {
        PerformanceSetting.putAudioDecoderFallback(!PerformanceSetting.isAudioDecoderFallback());
        refreshPerformanceTexts();
    }

    private void setVisible() {
        EffectiveConfig config = sessionConfig();
        boolean exo = config == null ? PlayerSetting.isExo() : config.engineType == PlayerSetting.ENGINE_EXO;
        boolean vulkan = !exo && MpvUtil.isVulkanSupported();
        if (PlayerSetting.isBackgroundPiP()) PlayerSetting.putBackground(1);
        mBinding.mpvConf.setVisibility(exo ? View.GONE : View.VISIBLE);
        mBinding.mpvVulkan.setVisibility(vulkan ? View.VISIBLE : View.GONE);
        mBinding.mpvGpuNext.setVisibility(exo ? View.GONE : View.VISIBLE);
        mBinding.adblock.setVisibility(exo ? View.VISIBLE : View.GONE);
        mBinding.buffer.setVisibility(exo ? View.VISIBLE : View.GONE);
    }

    private void setEngine(View view) {
        int index = (PlayerSetting.getEngine() + 1) % engine.length;
        PlayerSetting.putEngine(index);
        setPlaybackModeText();
        setVisible();
    }

    private void onMpvConf(View view) {
        MpvConfDialog.show(this);
    }

    private void setMpvGpuNext(View view) {
        PlayerSetting.putMpvGpuNext(!PlayerSetting.isMpvGpuNext());
        mBinding.mpvGpuNextText.setText(Setting.getSwitch(PlayerSetting.isMpvGpuNext()));
    }

    private void setMpvVulkan(View view) {
        PlayerSetting.putMpvVulkan(!PlayerSetting.isMpvVulkan());
        mBinding.mpvVulkanText.setText(Setting.getSwitch(PlayerSetting.isMpvVulkan()));
    }

    private void setRender(View view) {
        if (isLightweight(sessionConfig())) {
            setPlaybackModeText();
            refreshPerformanceTexts();
            return;
        }
        int index = (PlayerSetting.getRender() + 1) % render.length;
        PlayerSetting.putRender(index);
        setPlaybackModeText();
    }

    private void setPlaybackModeText() {
        engine = ResUtil.getStringArray(R.array.select_engine);
        render = ResUtil.getStringArray(R.array.select_render);
        EffectiveConfig config = sessionConfig();
        mBinding.engineText.setText(engine[config == null ? PlayerSetting.getEngine() : config.engineType]);
        mBinding.renderText.setText(isLightweight(config) ? getString(R.string.player_perf_lightweight_takeover) : render[config == null ? PlayerSetting.getRender() : config.renderType]);
    }

    private void setScale(View view) {
        int index = (PlayerSetting.getScale() + 1) % scale.length;
        mBinding.scaleText.setText(scale[index]);
        PlayerSetting.putScale(index);
    }

    private void onBuffer(View view) {
        if (isLightweight(sessionConfig())) {
            refreshPerformanceTexts();
            return;
        }
        BufferDialog.show(this);
    }

    @Override
    public void setBuffer(int times) {
        if (isLightweight(sessionConfig())) {
            refreshPerformanceTexts();
            return;
        }
        mBinding.bufferText.setText(String.valueOf(times));
        PlayerSetting.putBuffer(times);
    }

    private void onBackground(View view) {
        PlayerSetting.putBackground(PlayerSetting.isBackgroundOn() ? 0 : 1);
        mBinding.backgroundText.setText(Setting.getSwitch(PlayerSetting.isBackgroundOn()));
    }

    private void setAdblock(View view) {
        Setting.putAdblock(!Setting.isAdblock());
        mBinding.adblockText.setText(Setting.getSwitch(Setting.isAdblock()));
    }

    private void onPreloadSetting(View view) {
        SettingPreloadActivity.start(this);
    }

    private void onDecodeSetting(View view) {
        SettingDecodeActivity.start(this);
    }

    private void onUa(View view) {
        UaDialog.show(this);
    }

    @Override
    public void setUa(String ua) {
        Setting.putUa(ua);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (mBinding != null) {
            setPlaybackModeText();
            refreshPerformanceTexts();
            setVisible();
        }
    }
}
