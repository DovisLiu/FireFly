package com.firefly.tv.bean;

import android.text.TextUtils;

import org.json.JSONObject;

public class Notice {

    // ── notice.dat 全字段中文备注（R130 刘先生追加；仅注释不改逻辑）────────────────
    // stage：公告阶段。0＝静默不弹；1＝提示可跳过（当日最多弹一次，可关闭）；2＝强制下载提示
    //   （每次启动都弹，仍可进 App）；3＝停止服务（不可关闭，BACK/外部点均不放行）；
    //   4＝一次性弹窗（旧＝首次安装只弹一次；R130 起带 noticeId＝按活动 id 每台设备只弹一次）。
    private int stage;
    // title：弹窗标题；空＝用内置「重要通知」（R.string.notice_title）。
    private String title;
    // message：正文文案，支持 \n 换行；空＝用内置文案（stage>=3 停服语，其余通用语）。
    private String message;
    // buttonText：主按钮文案（由服务器 JSON 决定新应用叫什么名，APK 内不写死）；空＝内置「确认」。
    private String buttonText;
    // cancelText：次按钮文案；空＝内置「取消」。stage=1/4 才显示次按钮。
    private String cancelText;
    // flowUrl：通用跳转地址（双端兜底）＝flowApkUrl/flowMobileUrl 均空时使用；空＝主按钮只关窗不跳转。
    private String flowUrl;
    // flowApkUrl：TV（leanback）端专用跳转地址（如下载页/仓库页），优先级高于 flowUrl。
    private String flowApkUrl;
    // flowMobileUrl：手机端专用跳转地址，优先级高于 flowUrl。
    private String flowMobileUrl;
    // R130（round130-项③.1，规格 §1.3＋A 追加）：stage=4 一次性活动新增可选字段——noticeId＝活动标识
    // （非空时按本地 noticeShownId 判重：同 id 每台设备只弹一次，换 id 可再弹；空＝回退旧
    // noticeFirstShown 一次性逻辑＝向后兼容）。注意判重只看 noticeShownId，不受 noticeFirstShown 拦截。
    private String noticeId;
    // minVersionCode：版本定向下限（含）；缺省/≤0＝无下限。语义映射：≥v＝min=v；>v＝min=v+1。
    private int minVersionCode;
    // maxVersionCode：版本定向上限（含）；缺省/≤0＝无上限。语义映射：≤v＝max=v；<v＝max=v-1；
    // =v＝min=max=v；范围＝min=a∧max=b（闭区间）。版本注（A 2027-01-01 新规）：3.0.x 线 BETA code
    // 逐出包 +1＝3.0.1-beta1 code 301，与 3.0.0（300）可用 minVersionCode=301 定向隔离。
    // 全部向后兼容：旧版 App 不识别新字段，按原 stage=4 逻辑处理，新字段可空。
    private int maxVersionCode;

    public Notice() {
    }

    // 拉取失败但有阶段缓存时的兜底构造：文案为空，弹窗用内置文案
    public Notice(int stage) {
        this.stage = stage;
    }

    // stage: 0=静默 1=提示可跳过(每日一次) 2=强制下载提示(每次启动,仍可用) 3=停止服务(不可关闭) 4=首次安装弹窗(只弹一次)
    public static Notice objectFrom(String json) {
        try {
            JSONObject object = new JSONObject(json);
            Notice notice = new Notice();
            notice.stage = object.optInt("stage", 0);
            notice.title = object.optString("title");
            notice.message = object.optString("message");
            notice.buttonText = object.optString("buttonText");
            notice.cancelText = object.optString("cancelText");
            notice.flowUrl = object.optString("flowUrl");
            notice.flowApkUrl = object.optString("flowApkUrl");
            notice.flowMobileUrl = object.optString("flowMobileUrl");
            notice.noticeId = object.optString("noticeId");
            notice.minVersionCode = object.optInt("minVersionCode", 0);
            notice.maxVersionCode = object.optInt("maxVersionCode", 0);
            return notice;
        } catch (Exception e) {
            return null;
        }
    }

    public int getStage() {
        return stage;
    }

    public String getTitle() {
        return TextUtils.isEmpty(title) ? "" : title;
    }

    public String getMessage() {
        return TextUtils.isEmpty(message) ? "" : message;
    }

    // 主按钮文案由 JSON 下发（新应用叫什么名由服务器决定），空则用内置「确定」
    public String getButtonText() {
        return TextUtils.isEmpty(buttonText) ? "" : buttonText;
    }

    // 次按钮文案同理，空则用内置「取消」
    public String getCancelText() {
        return TextUtils.isEmpty(cancelText) ? "" : cancelText;
    }

    public String getFlowUrl() {
        return flowUrl == null ? "" : flowUrl;
    }

    public String getFlowApkUrl() {
        return flowApkUrl == null ? "" : flowApkUrl;
    }

    public String getFlowMobileUrl() {
        return flowMobileUrl == null ? "" : flowMobileUrl;
    }

    // 空＝无活动标识（含离线兜底构造）⇒ 走旧 noticeFirstShown 一次性逻辑，不写/不消耗 noticeShownId
    public String getNoticeId() {
        return noticeId == null ? "" : noticeId;
    }

    public int getMinVersionCode() {
        return minVersionCode;
    }

    public int getMaxVersionCode() {
        return maxVersionCode;
    }
}
