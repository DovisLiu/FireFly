package com.firefly.tv.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;

import androidx.viewbinding.ViewBinding;

import com.firefly.tv.App;
import com.firefly.tv.R;
import com.firefly.tv.databinding.ActivitySettingDisplayBinding;
import com.firefly.tv.event.RefreshEvent;
import com.firefly.tv.setting.PlayerSetting;
import android.util.Log;

import com.firefly.tv.setting.Setting;
import com.firefly.tv.utils.BackdropDiscovery;
import com.firefly.tv.utils.Clock;
import com.firefly.tv.utils.Notify;
import com.firefly.tv.ui.base.BaseActivity;
import com.firefly.tv.utils.ResUtil;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

public class SettingDisplayActivity extends BaseActivity {

    private ActivitySettingDisplayBinding mBinding;
    private String[] size;

    public static void start(Activity activity) {
        activity.startActivity(new Intent(activity, SettingDisplayActivity.class));
    }

    @Override
    protected ViewBinding getBinding() {
        return mBinding = ActivitySettingDisplayBinding.inflate(getLayoutInflater());
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        mBinding.clockToggle.requestFocus();   // R105（round105-B7）：图片尺寸移末行＝初焦改新顶行（时间显示）
        mBinding.sizeText.setText((size = ResUtil.getStringArray(R.array.select_size))[PlayerSetting.getSize()]);
        // R78（§12）：外观模式行整行移除——TV 恒定深色（App.applyThemeMode leanback 支路）
        mBinding.clockToggleText.setText(Setting.getSwitch(Setting.isClockVisible()));   // R72（手测⑨-2）
    }

    @Override
    protected void initEvent() {
        mBinding.size.setOnClickListener(this::setSize);
        mBinding.clockToggle.setOnClickListener(this::setClockVisible);   // R72：与内嵌面板同款开关
    }

    /** R72（手测⑨-2）：与 SettingActivity.setClockVisible 同一语义——开/关 默认开，点选即生效不需重启。 */
    private void setClockVisible(View view) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.setting_clock)
                .setSingleChoiceItems(ResUtil.getStringArray(R.array.select_clock), Setting.isClockVisible() ? 0 : 1,
                        (dialog, which) -> {
                            boolean on = which == 0;
                            Setting.putClockVisible(on);
                            mBinding.clockToggleText.setText(Setting.getSwitch(on));
                            Clock.applyVisible();
                            Log.d("FireFlySetting", "clock visible=" + (on ? 1 : 0));
                            dialog.dismiss();
                        })
                .setNegativeButton(R.string.dialog_negative, null)
                .show();
    }

    /** R62（v10②，刘先生确认）：轮播开启（home_hero≠off 且横版≠off）＝「图片尺寸」置灰不可改＋提示；
     *  关轮播后恢复可调——全程不改 PlayerSetting 存储值（Product 侧只做生效值覆盖）。 */
    private boolean heroLockSize() {
        return !BackdropDiscovery.MODE_OFF.equals(Setting.getBackdropMode())
                && !Setting.HERO_OFF.equals(Setting.getHomeHeroMode());
    }

    @Override
    protected void onResume() {
        super.onResume();
        mBinding.size.setAlpha(heroLockSize() ? 0.4f : 1.0f);   // 锁定态置灰（与轮播行置灰同款口径）
    }

    private void setSize(View view) {
        if (heroLockSize()) {
            Notify.show(getString(R.string.setting_size_hero_locked));
            Log.d("FireFlySetting", "size locked hero=on");
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.setting_size)
                .setSingleChoiceItems(size, PlayerSetting.getSize(), (dialog, which) -> {
                    PlayerSetting.putSize(which);
                    mBinding.sizeText.setText(size[which]);
                    RefreshEvent.size();
                    dialog.dismiss();
                })
                .setNegativeButton(R.string.dialog_negative, null)
                .show();
    }

    // R78（§12）：onAppearance 整条删除——显示子页同内嵌面板口径，无外观行。
}
