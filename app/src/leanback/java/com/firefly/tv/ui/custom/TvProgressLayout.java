package com.firefly.tv.ui.custom;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.RelativeLayout;

/**
 * R105（round105-C11）：TV 整页等待层子类——把默认圆转圈换成品牌等待视图
 * （纯黑＋25% 横版 LOGO＋14sp 轮转点）。仅 leanback 布局引用；播放页
 * （activity_video）继续用基类＝起播/缓冲链路 R97/R8/R9 零改动。
 */
public class TvProgressLayout extends ProgressLayout {

    public TvProgressLayout(Context context) {
        super(context);
    }

    public TvProgressLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public TvProgressLayout(Context context, AttributeSet attrs, int defStyle) {
        super(context, attrs, defStyle);
    }

    {
        // 等待层全屏＝纯黑满屏底（基类默认 WRAP 居中只给圆转圈用，品牌层必须铺满）。
        View wait = getWaitView();
        if (wait != null) wait.setLayoutParams(new RelativeLayout.LayoutParams(
                RelativeLayout.LayoutParams.MATCH_PARENT, RelativeLayout.LayoutParams.MATCH_PARENT));
    }

    @Override
    protected View onCreateWaitView() {
        return new BrandWaitView(getContext());
    }

    /** B4：横版缓存底图形态＝透明底＋隐 LOGO（无圆转圈无 LOGO 叠加）；false＝品牌动画形态。 */
    public void setPlainWait(boolean plain) {
        if (getWaitView() instanceof BrandWaitView) {
            if (plain) ((BrandWaitView) getWaitView()).showPlainWaitMode();
            else ((BrandWaitView) getWaitView()).showBrandWaitMode();
        }
    }
}
