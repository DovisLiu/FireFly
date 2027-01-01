package com.firefly.tv;

import androidx.fragment.app.FragmentActivity;

import com.firefly.tv.bean.Notice;
import com.firefly.tv.setting.Setting;
import com.firefly.tv.ui.dialog.NoticeDialog;
import com.firefly.tv.utils.Update;
import com.firefly.tv.utils.Task;
import com.github.catvod.net.OkHttp;

public class NoticeManager {

    private Notice notice;
    private NoticeDialog dialog;
    private int stage;

    private NoticeManager() {
    }

    public static NoticeManager create() {
        return new NoticeManager();
    }

    // 启动时调用：拉取 notice.json 决定本次启动弹什么
    public void check(FragmentActivity activity) {
        Task.execute(() -> doInBackground(activity));
    }

    // stage=3（停止服务）时每次 onResume 调用：弹窗不在则补弹，防跳浏览器/回桌面绕过
    public void recheck(FragmentActivity activity) {
        if (stage != 3 || notice == null) return;
        if (dialog != null && dialog.getDialog() != null && dialog.getDialog().isShowing()) return;
        show(activity);
    }

    private void doInBackground(FragmentActivity activity) {
        stage = -1;
        notice = null;
        // 三源轮询：服务器 → Gitee → GitHub，任一拉到即用
        for (String url : Update.noticeUrls()) {
            try {
                Notice object = Notice.objectFrom(OkHttp.string(url));
                if (object != null && object.getStage() > 0) {
                    notice = object;
                    stage = object.getStage();
                    // 持久化最后已知阶段：此后断网/三源全挂仍按此阶段拦截（服务器改回低值即可解锁在线用户）
                    Setting.putNoticeStage(stage);
                    break;
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
        // 拉取失败退回最后已知阶段；从未拉到过则 0 = 静默，绝不因网络问题误弹
        if (stage < 0) stage = Setting.getNoticeStage();
        if (stage <= 0) return;
        if (notice == null) notice = new Notice(stage);
        // R130（round130-项③.1）：stage=4 属活动寄语——离线兜底的空内容弹窗一律不弹、不消耗资格
        // （等下一次成功拉取再判；旧兜底仅弹内置文案＝对「只弹一次」的活动语义是误伤，随改版收紧非放宽）
        if (stage == 4 && notice.getTitle().isEmpty() && notice.getMessage().isEmpty()) return;
        // 提示阶段每日最多弹一次；首次安装弹窗只弹一次（弹过永久记住）；强制/停止阶段每次启动都弹
        if (stage == 1 && Setting.isNoticeShownToday()) return;
        // R130（round130-项③.1，规格 §1.4＋A 追加闭区间）：stage=4 带 noticeId＝按活动 id 判重（判重只看
        // noticeShownId＝与 noticeFirstShown 解耦＝已看过旧版无 id 2027 寄语（noticeFirstShown=true）
        // 的用户升级后仍能收到首个带 noticeId 活动）；无 id＝逐字旧 noticeFirstShown 逻辑向后兼容；
        // 版本定向＝minVersionCode/maxVersionCode 闭区间（缺省/≤0 该侧不限；≥v＝min=v、>v＝min=v+1、
        // ≤v＝max=v、<v＝max=v-1、=v＝min=max=v）；区间外＝不弹也不写 id（将来升级后仍可弹一次）。
        // 注（A 2027-01-01 新规）：3.0.x 线 BETA code 逐出包 +1＝3.0.1-beta1 code 301，服务器可用
        // minVersionCode=301 定向新线；3.0.0（300）旧版不识别 noticeId 走旧 noticeFirstShown 路。
        if (stage == 4) {
            String id = notice.getNoticeId();
            if (!id.isEmpty()) {
                if (id.equals(Setting.getNoticeShownId())) return;
                int min = notice.getMinVersionCode();
                int max = notice.getMaxVersionCode();
                int code = BuildConfig.VERSION_CODE;
                if ((min > 0 && code < min) || (max > 0 && code > max)) return;
            } else if (Setting.isNoticeFirstShown()) return;
        }
        App.post(() -> show(activity));
    }

    private void show(FragmentActivity activity) {
        if (stage == 1) Setting.putNoticeShownToday();
        if (stage == 4) {
            // R130：显示时双标——noticeFirstShown 照写（旧语义兜底防异常）；带 id 活动另写
            // noticeShownId 一次（同 id 永久不再弹；换 id 可再弹＝规格 1.2-1）
            Setting.putNoticeFirstShown();
            String id = notice.getNoticeId();
            if (!id.isEmpty()) Setting.putNoticeShownId(id);
        }
        dismiss();
        dialog = NoticeDialog.create().notice(notice).stage(stage).show(activity);
    }

    private void dismiss() {
        try {
            if (dialog != null) dialog.dismiss();
        } catch (Exception ignored) {
        }
    }
}
