package com.firefly.tv.ui.dialog;

import android.content.Intent;
import android.net.Uri;
import android.text.TextUtils;
import android.view.View;

import androidx.fragment.app.FragmentActivity;
import androidx.viewbinding.ViewBinding;

import com.firefly.tv.BuildConfig;
import com.firefly.tv.R;
import com.firefly.tv.bean.Notice;
import com.firefly.tv.databinding.DialogNoticeBinding;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

public class NoticeDialog extends BaseAlertDialog {

    private DialogNoticeBinding binding;
    private Notice notice;
    private int stage;

    public static NoticeDialog create() {
        return new NoticeDialog();
    }

    public NoticeDialog notice(Notice notice) {
        this.notice = notice;
        return this;
    }

    public NoticeDialog stage(int stage) {
        this.stage = stage;
        return this;
    }

    public NoticeDialog show(FragmentActivity activity) {
        show(activity.getSupportFragmentManager(), null);
        return this;
    }

    @Override
    protected ViewBinding getBinding() {
        return binding = DialogNoticeBinding.inflate(getLayoutInflater());
    }

    @Override
    protected MaterialAlertDialogBuilder getBuilder() {
        // 仅提示（stage=1）与首次安装（stage=4）阶段可点外部/返回键关闭；强制与停止阶段不可关闭
        return builder().setView(getBinding().getRoot()).setCancelable(stage == 1 || stage == 4);
    }

    @Override
    protected void initView() {
        binding.title.setText(TextUtils.isEmpty(notice.getTitle()) ? getString(R.string.notice_title) : notice.getTitle());
        binding.desc.setText(TextUtils.isEmpty(notice.getMessage()) ? getString(stage == 3 ? R.string.notice_stop : R.string.notice_message) : notice.getMessage());   // R130（round130-项3.2 追加根因）：stage=4 曾被 >=3 误归停服＝空文案显停服语
        // 按钮文案默认「确认/取消」，可由 notice.json buttonText/cancelText 覆盖
        // （新应用名称与叫法由服务器 JSON 决定，APK 内不写死任何新应用名）
        binding.download.setText(TextUtils.isEmpty(notice.getButtonText()) ? getString(R.string.notice_confirm) : notice.getButtonText());
        binding.later.setText(TextUtils.isEmpty(notice.getCancelText()) ? getString(R.string.notice_cancel) : notice.getCancelText());
        binding.later.setVisibility(stage == 1 || stage == 4 ? View.VISIBLE : View.GONE);
        binding.exit.setVisibility(stage == 3 ? View.VISIBLE : View.GONE);   // R130：仅停服显「退出应用」，stage=4 误显已修
        binding.exitRow.setVisibility(stage == 3 ? View.VISIBLE : View.GONE);   // R130：exit 随行同退＝不留 8dp 空白行
        // R130（round130-项3.2）：各阶段主按钮一律拿初始焦点——旧形只 stage>=3 requestFocus＝
        // stage=1/4 弹窗打开后全窗无焦点件＝遥控 DPAD_CENTER 无落点⇒「收下祝福」点了没反应
        // （2027 寄语 stage=4＋flow 留空场景）；download 按钮恒 VISIBLE＝聚焦安全，stage>=3 行为不变
        binding.download.requestFocus();
    }

    @Override
    protected void initEvent() {
        binding.download.setOnClickListener(this::download);
        binding.later.setOnClickListener(view -> dismiss());
        binding.exit.setOnClickListener(view -> requireActivity().finishAffinity());
    }

    private void download(View view) {
        String url = getFlowUrl();
        // 下载地址完全由 notice.json 下发（不写死兜底 URL）。R130（round130-项3.2 追加根因）：空 URL 分支旧
        // `stage < 3` 漏掉 stage=4＝主按钮点了什么都不做＝无反应直接根因；改仅 stage==3（停服）不自动关
        if (TextUtils.isEmpty(url)) {
            if (stage != 3) dismiss();
            return;
        }
        view.setEnabled(false);
        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        // 停止阶段（stage==3）弹窗常驻：从浏览器返回后 onResume 继续拦截；其余阶段（1/2/4）跳转后关闭＝R130 修正
        if (stage != 3) dismiss();
    }

    // 下载地址全部由 notice.json 下发（flowApkUrl/flowMobileUrl/flowUrl），不写死：
    // 流光侧改仓库名/改 JSON 名/改应用名都只需改服务器 JSON，1.0.8 无需再发版
    private String getFlowUrl() {
        String url = "leanback".equals(BuildConfig.FLAVOR_mode) ? notice.getFlowApkUrl() : notice.getFlowMobileUrl();
        return TextUtils.isEmpty(url) ? notice.getFlowUrl() : url;
    }
}
