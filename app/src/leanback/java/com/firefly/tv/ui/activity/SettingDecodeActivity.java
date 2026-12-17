package com.firefly.tv.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;

import androidx.media3.common.DolbyVisionOutputPolicy;
import androidx.viewbinding.ViewBinding;

import com.firefly.tv.R;
import com.firefly.tv.databinding.ActivitySettingDecodeBinding;
import com.firefly.tv.player.PlayerManager;
import com.firefly.tv.player.config.EffectiveConfig;
import com.firefly.tv.server.Server;
import com.firefly.tv.service.PlaybackService;
import com.firefly.tv.setting.DecodeSetting;
import com.firefly.tv.setting.PerformanceSetting;
import com.firefly.tv.setting.PlayerSetting;
import com.firefly.tv.setting.Setting;
import com.firefly.tv.ui.base.BaseActivity;
import com.firefly.tv.utils.ResUtil;

public class SettingDecodeActivity extends BaseActivity {

    private ActivitySettingDecodeBinding mBinding;

    public static void start(Activity activity) {
        activity.startActivity(new Intent(activity, SettingDecodeActivity.class));
    }

    @Override
    protected ViewBinding getBinding() {
        return mBinding = ActivitySettingDecodeBinding.inflate(getLayoutInflater());
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        EffectiveConfig config = sessionConfig();
        boolean exo = config == null ? PlayerSetting.isExo() : config.engineType == PlayerSetting.ENGINE_EXO;
        (exo ? mBinding.tunnel : mBinding.audioPassThrough).requestFocus();
        setVisible();
        refresh();
    }

    @Override
    protected void initEvent() {
        mBinding.aac.setOnClickListener(this::setAAC);
        mBinding.tunnel.setOnClickListener(this::setTunnel);
        mBinding.audioPrefer.setOnClickListener(this::setAudioPrefer);
        mBinding.videoPrefer.setOnClickListener(this::setVideoPrefer);
        mBinding.dolbyVisionOutput.setOnClickListener(this::setDolbyVisionOutput);
        mBinding.audioPassThrough.setOnClickListener(this::setAudioPassThrough);
    }

    private void setVisible() {
        EffectiveConfig config = sessionConfig();
        boolean exo = config == null ? PlayerSetting.isExo() : config.engineType == PlayerSetting.ENGINE_EXO;
        mBinding.aac.setVisibility(exo ? View.VISIBLE : View.GONE);
        mBinding.tunnel.setVisibility(exo ? View.VISIBLE : View.GONE);
        mBinding.audioPrefer.setVisibility(exo ? View.VISIBLE : View.GONE);
        mBinding.videoPrefer.setVisibility(exo ? View.VISIBLE : View.GONE);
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
        mBinding.aacText.setText(lightweight ? takeover : Setting.getSwitch(config == null ? DecodeSetting.isPreferAAC() : config.preferAac));
        mBinding.tunnelText.setText(lightweight ? takeover : Setting.getSwitch(config == null ? DecodeSetting.isTunnel() : config.tunneling));
        mBinding.audioPreferText.setText(lightweight ? takeover : Setting.getSwitch(config == null ? DecodeSetting.isAudioPrefer() : config.preferSoftwareAudio));
        mBinding.videoPreferText.setText(lightweight ? takeover : Setting.getSwitch(config == null ? DecodeSetting.isVideoPrefer() : config.preferSoftwareVideo));
        mBinding.dolbyVisionOutputText.setText(ResUtil.getStringArray(R.array.select_dolby_vision_output)[DecodeSetting.getDolbyVisionOutputPolicy()]);
        mBinding.audioPassThroughText.setText(lightweight ? takeover : Setting.getSwitch(config == null ? DecodeSetting.isAudioPassThrough() : config.audioPassthrough));
    }

    private void setTunnel(View view) {
        EffectiveConfig config = sessionConfig();
        boolean exo = config == null ? PlayerSetting.isExo() : config.engineType == PlayerSetting.ENGINE_EXO;
        if (!exo || isLightweight(config)) {
            refresh();
            return;
        }
        DecodeSetting.putTunnel(!DecodeSetting.isTunnel());
        refresh();
    }

    private void setAudioPassThrough(View view) {
        if (isLightweight(sessionConfig())) {
            refresh();
            return;
        }
        DecodeSetting.putAudioPassThrough(!DecodeSetting.isAudioPassThrough());
        refresh();
    }

    private void setAudioPrefer(View view) {
        if (isLightweight(sessionConfig())) {
            refresh();
            return;
        }
        DecodeSetting.putAudioPrefer(!DecodeSetting.isAudioPrefer());
        refresh();
    }

    private void setVideoPrefer(View view) {
        if (isLightweight(sessionConfig())) {
            refresh();
            return;
        }
        DecodeSetting.putVideoPrefer(!DecodeSetting.isVideoPrefer());
        refresh();
    }

    private void setDolbyVisionOutput(View view) {
        int mode = (DecodeSetting.getDolbyVisionOutputPolicy() + 1) % (DolbyVisionOutputPolicy.ASSUME_UNSUPPORTED + 1);
        DecodeSetting.putDolbyVisionOutputPolicy(mode);
        mBinding.dolbyVisionOutputText.setText(ResUtil.getStringArray(R.array.select_dolby_vision_output)[mode]);
    }

    private void setAAC(View view) {
        if (isLightweight(sessionConfig())) {
            refresh();
            return;
        }
        DecodeSetting.putPreferAAC(!DecodeSetting.isPreferAAC());
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (mBinding != null) {
            setVisible();
            refresh();
        }
    }
}
