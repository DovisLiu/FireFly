package com.firefly.tv.ui.fragment;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.viewbinding.ViewBinding;

import com.firefly.tv.R;
import com.firefly.tv.databinding.FragmentSettingPreloadBinding;
import com.firefly.tv.player.PlayerManager;
import com.firefly.tv.player.config.EffectiveConfig;
import com.firefly.tv.server.Server;
import com.firefly.tv.service.PlaybackService;
import com.firefly.tv.setting.PerformanceSetting;
import com.firefly.tv.setting.PlayerSetting;
import com.firefly.tv.setting.PreloadSetting;
import com.firefly.tv.setting.Setting;
import com.firefly.tv.ui.activity.HomeActivity;
import com.firefly.tv.ui.base.BaseFragment;
import com.firefly.tv.ui.custom.GlassEdgeDrawable;
import com.firefly.tv.ui.dialog.PreloadDialog;
import com.firefly.tv.utils.FileUtil;

public class SettingPreloadFragment extends BaseFragment {

    private FragmentSettingPreloadBinding mBinding;

    public static SettingPreloadFragment newInstance() {
        return new SettingPreloadFragment();
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return mBinding = FragmentSettingPreloadBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        refresh();
    }

    @Override
    protected void initEvent() {
        // β82 第4条＋Q1＝甲：子页是真正的三级页，箭头回设置主页（位置表里的 1），
        // 与既有分类记忆／BACK 口径同源，不动 FragmentStateManager 的位置表。
        mBinding.toolbar.setNavigationOnClickListener(v -> ((HomeActivity) requireActivity()).change(1));
        mBinding.preload.setOnClickListener(this::setPreload);
        mBinding.preloadNext.setOnClickListener(this::setPreloadNext);
        mBinding.decoderPrewarm.setOnClickListener(this::setDecoderPrewarm);
        mBinding.preloadSize.setOnClickListener(view -> PreloadDialog.show(this, PreloadDialog.SIZE));
        mBinding.preloadTime.setOnClickListener(view -> PreloadDialog.show(this, PreloadDialog.TIME));
        mBinding.preloadThread.setOnClickListener(view -> PreloadDialog.show(this, PreloadDialog.THREADS));
        // β34 B1：二级页各选项行挂与一级同款方向性玻璃边。
        mBinding.preload.setForeground(new GlassEdgeDrawable(requireContext(), R.color.glass_edge_bright, R.color.glass_edge_dim, R.dimen.radius_setting_row));
        mBinding.preloadNext.setForeground(new GlassEdgeDrawable(requireContext(), R.color.glass_edge_bright, R.color.glass_edge_dim, R.dimen.radius_setting_row));
        mBinding.decoderPrewarm.setForeground(new GlassEdgeDrawable(requireContext(), R.color.glass_edge_bright, R.color.glass_edge_dim, R.dimen.radius_setting_row));
        mBinding.preloadSize.setForeground(new GlassEdgeDrawable(requireContext(), R.color.glass_edge_bright, R.color.glass_edge_dim, R.dimen.radius_setting_row));
        mBinding.preloadTime.setForeground(new GlassEdgeDrawable(requireContext(), R.color.glass_edge_bright, R.color.glass_edge_dim, R.dimen.radius_setting_row));
        mBinding.preloadThread.setForeground(new GlassEdgeDrawable(requireContext(), R.color.glass_edge_bright, R.color.glass_edge_dim, R.dimen.radius_setting_row));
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

    @Override
    public void onHiddenChanged(boolean hidden) {
        if (!hidden) refresh();
    }
}
