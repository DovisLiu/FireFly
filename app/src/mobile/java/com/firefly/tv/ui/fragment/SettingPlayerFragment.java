package com.firefly.tv.ui.fragment;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.viewbinding.ViewBinding;

import com.firefly.tv.R;
import com.firefly.tv.databinding.FragmentSettingPlayerBinding;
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
import com.firefly.tv.ui.activity.HomeActivity;
import com.firefly.tv.ui.base.BaseFragment;
import com.firefly.tv.ui.custom.GlassEdgeDrawable;
import com.firefly.tv.ui.dialog.BufferDialog;
import com.firefly.tv.ui.dialog.MpvConfDialog;
import com.firefly.tv.ui.dialog.UaDialog;
import com.firefly.tv.utils.ResUtil;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

public class SettingPlayerFragment extends BaseFragment implements UaListener, BufferListener {

    private FragmentSettingPlayerBinding mBinding;
    private String[] background;
    private String[] render;
    private String[] scale;
    private String[] engine;

    public static SettingPlayerFragment newInstance() {
        return new SettingPlayerFragment();
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return mBinding = FragmentSettingPlayerBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        setVisible();
        setPlaybackModeText();
        refreshPerformanceTexts();
        mBinding.adblockText.setText(Setting.getSwitch(Setting.isAdblock()));
        mBinding.mpvVulkanText.setText(Setting.getSwitch(PlayerSetting.isMpvVulkan()));
        mBinding.mpvGpuNextText.setText(Setting.getSwitch(PlayerSetting.isMpvGpuNext()));
        mBinding.scaleText.setText((scale = ResUtil.getStringArray(R.array.select_scale))[PlayerSetting.getScale()]);
        mBinding.backgroundText.setText((background = ResUtil.getStringArray(R.array.select_background))[PlayerSetting.getBackground()]);
    }

    @Override
    protected void initEvent() {
        // β82 第4条＋Q1＝甲：子页是真正的三级页，箭头回设置主页（位置表里的 1），
        // 与既有分类记忆／BACK 口径同源，不动 FragmentStateManager 的位置表。
        mBinding.toolbar.setNavigationOnClickListener(v -> ((HomeActivity) requireActivity()).change(1));
        mBinding.engine.setOnClickListener(this::setEngine);
        mBinding.lightweight.setOnClickListener(this::setLightweight);
        mBinding.adaptiveDowngrade.setOnClickListener(this::setAdaptiveDowngrade);
        mBinding.forceHighest.setOnClickListener(this::setForceHighest);
        mBinding.decodeRetry.setOnClickListener(this::setDecodeRetry);
        mBinding.autoSwitchEngine.setOnClickListener(this::setAutoSwitchEngine);
        mBinding.frameRateMatching.setOnClickListener(this::setFrameRateMatching);
        mBinding.audioDecoderFallback.setOnClickListener(this::setAudioDecoderFallback);
        mBinding.decode.setOnClickListener(this::onDecode);
        mBinding.adblock.setOnClickListener(this::setAdblock);
        mBinding.mpvConf.setOnClickListener(this::onMpvConf);
        mBinding.mpvGpuNext.setOnClickListener(this::setMpvGpuNext);
        mBinding.mpvVulkan.setOnClickListener(this::setMpvVulkan);
        mBinding.render.setOnClickListener(this::setRender);
        mBinding.scale.setOnClickListener(this::onScale);
        mBinding.background.setOnClickListener(this::onBackground);
        mBinding.buffer.setOnClickListener(this::onBuffer);
        mBinding.preload.setOnClickListener(this::onPreload);
        mBinding.ua.setOnClickListener(this::onUa);
        // β34 B1：二级页各选项行挂与一级同款方向性玻璃边（色对随主题翻，圆角 radius_setting_row）。
        mBinding.engine.setForeground(new GlassEdgeDrawable(requireContext(), R.color.glass_edge_bright, R.color.glass_edge_dim, R.dimen.radius_setting_row));
        mBinding.lightweight.setForeground(new GlassEdgeDrawable(requireContext(), R.color.glass_edge_bright, R.color.glass_edge_dim, R.dimen.radius_setting_row));
        mBinding.adaptiveDowngrade.setForeground(new GlassEdgeDrawable(requireContext(), R.color.glass_edge_bright, R.color.glass_edge_dim, R.dimen.radius_setting_row));
        mBinding.forceHighest.setForeground(new GlassEdgeDrawable(requireContext(), R.color.glass_edge_bright, R.color.glass_edge_dim, R.dimen.radius_setting_row));
        mBinding.decodeRetry.setForeground(new GlassEdgeDrawable(requireContext(), R.color.glass_edge_bright, R.color.glass_edge_dim, R.dimen.radius_setting_row));
        mBinding.autoSwitchEngine.setForeground(new GlassEdgeDrawable(requireContext(), R.color.glass_edge_bright, R.color.glass_edge_dim, R.dimen.radius_setting_row));
        mBinding.frameRateMatching.setForeground(new GlassEdgeDrawable(requireContext(), R.color.glass_edge_bright, R.color.glass_edge_dim, R.dimen.radius_setting_row));
        mBinding.audioDecoderFallback.setForeground(new GlassEdgeDrawable(requireContext(), R.color.glass_edge_bright, R.color.glass_edge_dim, R.dimen.radius_setting_row));
        mBinding.decode.setForeground(new GlassEdgeDrawable(requireContext(), R.color.glass_edge_bright, R.color.glass_edge_dim, R.dimen.radius_setting_row));
        mBinding.adblock.setForeground(new GlassEdgeDrawable(requireContext(), R.color.glass_edge_bright, R.color.glass_edge_dim, R.dimen.radius_setting_row));
        mBinding.mpvConf.setForeground(new GlassEdgeDrawable(requireContext(), R.color.glass_edge_bright, R.color.glass_edge_dim, R.dimen.radius_setting_row));
        mBinding.mpvGpuNext.setForeground(new GlassEdgeDrawable(requireContext(), R.color.glass_edge_bright, R.color.glass_edge_dim, R.dimen.radius_setting_row));
        mBinding.mpvVulkan.setForeground(new GlassEdgeDrawable(requireContext(), R.color.glass_edge_bright, R.color.glass_edge_dim, R.dimen.radius_setting_row));
        mBinding.render.setForeground(new GlassEdgeDrawable(requireContext(), R.color.glass_edge_bright, R.color.glass_edge_dim, R.dimen.radius_setting_row));
        mBinding.scale.setForeground(new GlassEdgeDrawable(requireContext(), R.color.glass_edge_bright, R.color.glass_edge_dim, R.dimen.radius_setting_row));
        mBinding.background.setForeground(new GlassEdgeDrawable(requireContext(), R.color.glass_edge_bright, R.color.glass_edge_dim, R.dimen.radius_setting_row));
        mBinding.buffer.setForeground(new GlassEdgeDrawable(requireContext(), R.color.glass_edge_bright, R.color.glass_edge_dim, R.dimen.radius_setting_row));
        mBinding.preload.setForeground(new GlassEdgeDrawable(requireContext(), R.color.glass_edge_bright, R.color.glass_edge_dim, R.dimen.radius_setting_row));
        mBinding.ua.setForeground(new GlassEdgeDrawable(requireContext(), R.color.glass_edge_bright, R.color.glass_edge_dim, R.dimen.radius_setting_row));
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

    private void onScale(View view) {
        new MaterialAlertDialogBuilder(requireActivity()).setTitle(R.string.player_scale).setNegativeButton(R.string.dialog_negative, null).setSingleChoiceItems(scale, PlayerSetting.getScale(), (dialog, which) -> {
            mBinding.scaleText.setText(scale[which]);
            PlayerSetting.putScale(which);
            dialog.dismiss();
        }).show();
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
        new MaterialAlertDialogBuilder(requireActivity()).setTitle(R.string.player_background).setNegativeButton(R.string.dialog_negative, null).setSingleChoiceItems(background, PlayerSetting.getBackground(), (dialog, which) -> {
            mBinding.backgroundText.setText(background[which]);
            PlayerSetting.putBackground(which);
            dialog.dismiss();
        }).show();
    }

    private void setAdblock(View view) {
        Setting.putAdblock(!Setting.isAdblock());
        mBinding.adblockText.setText(Setting.getSwitch(Setting.isAdblock()));
    }

    private void onPreload(View view) {
        ((HomeActivity) requireActivity()).change(4);
    }

    private void onDecode(View view) {
        ((HomeActivity) requireActivity()).change(5);
    }

    private void onUa(View view) {
        UaDialog.show(this);
    }

    @Override
    public void setUa(String ua) {
        Setting.putUa(ua);
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        if (!hidden) initView();
    }
}
