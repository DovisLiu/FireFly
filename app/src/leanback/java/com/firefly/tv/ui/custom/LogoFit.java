package com.firefly.tv.ui.custom;

import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.drawable.BitmapDrawable;
import android.widget.ImageView;

/**
 * R109（round109-项③＋v9 集成）：LOGO「可见内容宽度」单口径工具——旧品牌图含 ~16% 透明画布边
 * （splash_lockup 402/480、logo_lockup 805/960），按视图宽直摆会把可见内容缩到屏宽 ≈21%≠起始窗
 * 25%。A rendered_v2 资产已整体换代为 tight 图（splash_lockup 763×380 无边、splash_start_full
 * 可见恰 480/1920），bbox 变换自然退化为恒等；本类保留＝资产再含透明边时的口径防御。
 * 裁放规则：按不透明 bbox 缩放使可见内容宽恒＝视图宽（屏宽/4），内容中心对齐视图中心。
 * 纯静态零状态，无动画零副作用。
 */
public final class LogoFit {

    private LogoFit() {
    }

    /** 不透明像素 bbox＝{x0,y0,x1,y1}（alpha>8）；全透明/空图＝null。一次性调用（调用方缓存）。 */
    public static int[] opaqueBox(Bitmap bmp) {
        if (bmp == null) return null;
        int w = bmp.getWidth(), h = bmp.getHeight();
        int[] px = new int[w * h];
        bmp.getPixels(px, 0, w, 0, 0, w, h);
        int x0 = w, y0 = h, x1 = -1, y1 = -1;
        for (int y = 0; y < h; y++) {
            int row = y * w;
            for (int x = 0; x < w; x++) {
                if ((px[row + x] >>> 24) > 8) {
                    if (x < x0) x0 = x;
                    if (x > x1) x1 = x;
                    if (y < y0) y0 = y;
                    if (y > y1) y1 = y;
                }
            }
        }
        return x1 < 0 ? null : new int[]{x0, y0, x1, y1};
    }

    /** ImageView 以「内容宽＝contentW」matrix 绘制（视图未布局时按 contentW 预算＝同尺衔接）。 */
    public static void apply(ImageView iv, int contentW) {
        if (!(iv.getDrawable() instanceof BitmapDrawable) || contentW <= 0) return;
        Bitmap bmp = ((BitmapDrawable) iv.getDrawable()).getBitmap();
        int[] box = opaqueBox(bmp);
        if (box == null) return;
        int bw = box[2] - box[0] + 1, bh = box[3] - box[1] + 1;
        float s = (float) contentW / bw;
        float vw = iv.getWidth() > 0 ? iv.getWidth() : contentW;
        float vh = iv.getHeight() > 0 ? iv.getHeight() : contentW * 9 / 16;
        Matrix m = new Matrix();
        m.postScale(s, s);
        m.postTranslate((vw - bw * s) / 2f - box[0] * s, (vh - bh * s) / 2f - box[1] * s);
        iv.setScaleType(ImageView.ScaleType.MATRIX);
        iv.setImageMatrix(m);
    }
}
