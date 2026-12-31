package com.firefly.tv.utils;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * R89（β24·R7）：评分徽标自绘（CATTV 文字徽标样式借鉴＝纯代码自绘，零图片素材零源码拷贝）——
 * 圆角胶囊底＋居中白色字样：TMDB 蓝绿底「TMDB」；豆瓣绿底「豆」。作为 ImageSpan 嵌入
 * 元信息 CharSequence 行内（轮播两行/详情页一行/详情弹窗同口径共用单源 {@link #spannable}）。
 * 度量按 10sp 文本行高自算（徽标高＝字号×1.5，宽＝文字宽＋左右内衬），基线对齐随 Span 默认。
 */
public final class BadgeDrawable extends Drawable {

    /** 规格定稿色：TMDB 徽标蓝绿；豆瓣徽标绿。 */
    private static final int COLOR_TMDB = Color.rgb(9, 132, 166);
    private static final int COLOR_DOUBAN = Color.rgb(44, 141, 12);

    private final Paint mFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final String mLabel;
    private final float mRadius;
    private final int mTextSize;
    private final int mPadH;

    private BadgeDrawable(String label, int bg, int textSizePx, int padHPx, int padVPx) {
        mLabel = label;
        mFill.setColor(bg);
        mText.setColor(Color.WHITE);
        mText.setTextSize(textSizePx);
        mText.setTypeface(Typeface.DEFAULT_BOLD);
        mText.setTextAlign(Paint.Align.CENTER);
        mTextSize = textSizePx;
        mPadH = padHPx;
        mRadius = Math.max(4f, textSizePx * 0.35f);
        Rect tb = new Rect();
        mText.getTextBounds(mLabel, 0, mLabel.length(), tb);
        int h = Math.max(tb.height(), (int) (mText.getFontMetrics().descent - mText.getFontMetrics().ascent)) + padVPx * 2;
        int w = (int) mText.measureText(mLabel) + mPadH * 2;
        setBounds(0, 0, w, h);
    }

    /** TMDB 蓝绿底「TMDB」徽标（字号 px 由调用侧按视图 sp 同档传入）。 */
    public static BadgeDrawable tmdb(int textSizePx) {
        return new BadgeDrawable("TMDB", COLOR_TMDB, (int) (textSizePx * 0.82f), textSizePx / 2, textSizePx / 5);
    }

    /** 豆瓣绿底「豆」徽标（规格 3 定稿字样）。 */
    public static BadgeDrawable douban(int textSizePx) {
        return new BadgeDrawable("豆", COLOR_DOUBAN, (int) (textSizePx * 0.82f), (int) (textSizePx * 0.3f), textSizePx / 5);
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        Rect b = getBounds();
        canvas.drawRoundRect(new RectF(b), mRadius, mRadius, mFill);
        Paint.FontMetrics fm = mText.getFontMetrics();
        float base = b.height() / 2f - (fm.ascent + fm.descent) / 2f;
        canvas.drawText(mLabel, b.width() / 2f, base, mText);
    }

    @Override
    public void setAlpha(int alpha) {
        mFill.setAlpha(alpha);
        mText.setAlpha(alpha);
    }

    @Override
    public void setColorFilter(@Nullable ColorFilter colorFilter) {
        mFill.setColorFilter(colorFilter);
        mText.setColorFilter(colorFilter);
    }

    @Override
    public int getOpacity() {
        return android.graphics.PixelFormat.TRANSLUCENT;
    }

    /**
     * R91（追加 3）：intrinsic 尺寸回正——Drawable 基类默认返回 -1，MetaRow.badge() 以
     * getIntrinsicWidth/Height 重设 bounds 时把构造定尺打回 (-1,-1)＝徽标被裁成空壳/贴行错位
     * （r90 后手测「图标显示不全、与分数不在一行」根因）。override 回 bounds 尺寸＝单一事实源。
     */
    @Override
    public int getIntrinsicWidth() {
        return getBounds().width();
    }

    @Override
    public int getIntrinsicHeight() {
        return getBounds().height();
    }
}
