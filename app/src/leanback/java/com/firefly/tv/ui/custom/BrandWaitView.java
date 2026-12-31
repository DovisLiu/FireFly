package com.firefly.tv.ui.custom;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Shader;
import android.provider.Settings;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import com.firefly.tv.R;
import com.google.android.material.textview.MaterialTextView;

/**
 * R105（round105-C11）：TV 品牌启动/等待视图——替换非播放页整页黑底圆转圈（两套不叠加）。
 * 纯黑底＋透明横版 LOGO（宽＝屏宽 25% 居中）＋下方「正在加载中」＋6 半角点 300ms 轮转
 * （14sp 定宽左对齐零跳；系统动画关闭＝静态「......」）。呼吸 4.0s 1.0↔1.022、流光每
 * 4.0s 一次 1.6s 自左向右（SRC_ATOP 仅落 LOGO 不透明像素＝裁切在形状内）；单 8.0s 相位
 * 动画器派生全部时序＝无缝循环（呼吸/流光周期 4s 整除 8s）。LOGO 无淡入淡出；detach/
 * 不可见即停/暂停；全自绘零依赖。等待**结束**的页面淡切由 ProgressLayout 内容淡入承担。
 */
public class BrandWaitView extends FrameLayout {

    private static final long LOOP_MS = 8000;        // 总循环＝8s 无缝
    private static final long BREATH_MS = 4000;      // 呼吸周期 4.0s
    private static final long SWEEP_MS = 1600;       // 流光 1.6s（每 4.0s 一次）
    private static final long DOT_MS = 300;          // 点 300ms 1..6 轮现
    private static final float BREATH_MIN = 1.0f;
    private static final float BREATH_MAX = 1.022f;
    private static final int DOT_SLOT_DP = 36;       // 点区定宽（同 R8 缓冲口径，14sp 零跳）

    private final LogoView mLogo = new LogoView();
    private final MaterialTextView mDots = new MaterialTextView(getContext());
    private ValueAnimator mAnim;
    private int mShownDots = -1;
    private boolean mAnimOff;

    public BrandWaitView(Context context) {
        super(context);
        build();
    }

    public BrandWaitView(Context context, AttributeSet attrs) {
        super(context, attrs);
        build();
    }

    private void build() {
        setBackgroundColor(0xFF000000);
        setFocusable(false);
        float density = getResources().getDisplayMetrics().density;
        int logoW = (int) (getResources().getDisplayMetrics().widthPixels * 0.25f);
        LinearLayout col = new LinearLayout(getContext());
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        addView(col, new FrameLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        col.addView(mLogo, new LinearLayout.LayoutParams(logoW, logoW * 9 / 16));
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        MaterialTextView label = new MaterialTextView(getContext());
        label.setText(R.string.video_loading);
        label.setTextSize(14f);
        label.setTextColor(getContext().getColor(R.color.text_remark));
        label.setFocusable(false);
        row.addView(label, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        mDots.setTextSize(14f);
        mDots.setTextColor(getContext().getColor(R.color.text_remark));
        mDots.setGravity(Gravity.START);
        mDots.setMaxLines(1);
        mDots.setFocusable(false);
        mDots.setEllipsize(null);
        LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(
                (int) (DOT_SLOT_DP * density), LinearLayout.LayoutParams.WRAP_CONTENT);
        dp.leftMargin = (int) (4 * density);
        row.addView(mDots, dp);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rp.topMargin = (int) (20 * density);
        col.addView(row, rp);
        mAnimOff = animScale() <= 0f;
        if (mAnimOff) {
            mDots.setText("......");          // 系统动画关闭＝静态满点，无轮转
            mShownDots = 6;
        }
    }

    private float animScale() {
        try {
            return Settings.Global.getFloat(getContext().getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        } catch (Throwable t) {
            return 1f;
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        mAnimOff = animScale() <= 0f;
        if (mAnimOff) {
            mDots.setText("......");
            return;
        }
        ensureAnim();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (mAnim != null) {
            mAnim.cancel();
            mAnim = null;
            mShownDots = -1;
        }
        super.onDetachedFromWindow();
    }

    @Override
    public void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (mAnim == null) return;
        if (visibility == VISIBLE && isShown()) {
            ensureAnim();
        } else {
            mAnim.pause();
        }
    }

    private void ensureAnim() {
        if (mAnimOff) return;
        if (mAnim == null) {
            mAnim = ValueAnimator.ofFloat(0f, 1f);
            mAnim.setDuration(LOOP_MS);
            mAnim.setRepeatCount(ValueAnimator.INFINITE);
            mAnim.setInterpolator(new android.view.animation.LinearInterpolator());
            mAnim.addUpdateListener(a -> {
                long t = (long) ((float) a.getAnimatedValue() * LOOP_MS);
                long phase = t % BREATH_MS;
                double k = 0.5 - 0.5 * Math.cos(2 * Math.PI * phase / (double) BREATH_MS);
                mLogo.setBreath(BREATH_MIN + (BREATH_MAX - BREATH_MIN) * (float) k);
                mLogo.setSweep(phase < SWEEP_MS ? (float) phase / SWEEP_MS : -1f);
                // 点＝独立连续相位（uptime 时钟）：1800ms 全环不整除 8000ms 主循环，若随
                // 循环相位重置会在接缝跳点；连续时钟恒无跳变（缓冲页 mBufferDots 同款口径）。
                int d = (int) ((android.os.SystemClock.uptimeMillis() % (DOT_MS * 6)) / DOT_MS) + 1;
                if (d != mShownDots) {
                    mShownDots = d;
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < d; i++) sb.append('.');
                    mDots.setText(sb.toString());
                }
            });
        }
        if (mAnim.isPaused()) mAnim.resume();
        else if (!mAnim.isRunning()) mAnim.start();
    }

    /** B4 详情形态闸：有横版缓存底图＝隐 LOGO、底透明（文字轮转点保留）。 */
    public void showPlainWaitMode() {
        mLogo.setVisibility(GONE);
        setBackgroundColor(0x00000000);
    }

    /** 品牌动画形态＝纯黑＋25% LOGO＋文字轮转点（默认）。 */
    public void showBrandWaitMode() {
        mLogo.setVisibility(VISIBLE);
        setBackgroundColor(0xFF000000);
    }

    /** LOGO＋呼吸/流光自绘视图（无淡入淡出，缩放是唯一动形）。 */
    private final class LogoView extends View {
        private final Paint mBmp = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        private final Paint mGlow = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix mMx = new Matrix();
        private Bitmap mBitmap;
        private int[] mBox;   // R109（项③）：不透明 bbox＝可见内容裁放基准（透明画布边不占宽）
        private float mBreath = 1f;
        private float mSweep = -1f;   // <0＝本拍无流光

        LogoView() {
            super(BrandWaitView.this.getContext());
            setFocusable(false);
            mGlow.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP));
        }

        void setBreath(float s) {
            if (s != mBreath) {
                mBreath = s;
                invalidate();
            }
        }

        void setSweep(float p) {
            if (p != mSweep) {
                mSweep = p;
                invalidate();
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            if (w == 0 || h == 0) return;
            if (mBitmap == null) {
                // R109（round109-v9 集成）：改用 tight 资源 splash_lockup（763×380 无透明边＝
                // 视图宽即内容宽），不再用带画布 padding 的 logo_lockup；bbox 放图保留＝资产
                // 回退防御（tight 下变换恒等）。view 宽＝屏宽 25%、高＝宽×9/16＝承接层同位同尺。
                mBitmap = BitmapFactory.decodeResource(getResources(), R.drawable.splash_lockup);
                // R109（round109-项③）：画布若含透明边则按不透明 bbox 放，可见内容宽恒＝视图宽
                mBox = LogoFit.opaqueBox(mBitmap);
            }
            int layer = canvas.saveLayerAlpha(0, 0, w, h, 255);
            int bw = mBox != null ? mBox[2] - mBox[0] + 1 : mBitmap.getWidth();
            int bh = mBox != null ? mBox[3] - mBox[1] + 1 : mBitmap.getHeight();
            int bx = mBox != null ? mBox[0] : 0, by = mBox != null ? mBox[1] : 0;
            float s = Math.min((float) w / bw, (float) h / bh) * mBreath;
            float dx = (w - bw * s) / 2f - bx * s, dy = (h - bh * s) / 2f - by * s;
            mMx.reset();
            mMx.postScale(s, s);
            mMx.postTranslate(dx, dy);
            canvas.drawBitmap(mBitmap, mMx, mBmp);
            if (mSweep >= 0f) {
                float band = w * 0.42f;
                float x = -band + (w + 2 * band) * mSweep;
                mGlow.setShader(new LinearGradient(x, 0, x + band, 0,
                        new int[]{0x00FFFFFF, 0x59FFFFFF, 0x00FFFFFF},
                        new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
                canvas.drawRect(x, 0, x + band, h, mGlow);
            }
            canvas.restoreToCount(layer);
        }
    }
}
