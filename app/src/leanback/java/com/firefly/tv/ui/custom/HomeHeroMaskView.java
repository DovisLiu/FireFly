package com.firefly.tv.ui.custom;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.firefly.tv.R;

/**
 * R66（TV 3.0.0-beta14，手测②加宽）→R68（beta15，round67 B2 修）：首页大横海报的主题多层渐变蒙版——
 * 自绘四层 LinearGradient（左文字保护带**按屏坐标停靠**：屏 x≤480 实心页面底色、480→1200 宽渐变覆满
 * 文字尾缘 708 后收口，顶压暗 16%、底融入页底 34%、右缘轻渐隐 6%），**四层终点色一律取当前主题
 * {@code @color/bg_page}**（深 #14161A／浅 #DBE4EB，随 Activity 重建自动更新），保证海报边缘融入页底。
 * 历史坑（round67 实证入记忆）：LinearGradient stops 比例沿**渐变线宽**而非视图宽——停靠表必须按
 * 线宽（此处 L＝w×1152/1872）换算坐标，否则实心段覆盖误算。
 * Paint 开 dither 防渐变带（API28 无 RenderEffect，也不用——纯 Shader 原生可绘）。
 * 禁止事项（红线沿用）：不画模糊底图（heroBlur 式）、不做 XML 渐变（避开 API28 angle 校验面）、
 * 只覆盖海报矩形自身范围（非整行整屏件）。
 */
public final class HomeHeroMaskView extends View {

    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int mBg;

    // 四层停靠（比例，v10 标注）：位置/透明度表与示意 CSS 同序。
    private static final float TOP_END = 0.16f;
    private static final float BOTTOM_END = 0.34f;
    private static final float RIGHT_END = 0.06f;

    // R68（round67 B2 blocker 修，C 实测旧表根因）：旧 LEFT_END=0.48 的停靠比例按**渐变线宽**（w×0.48≈899px）
    // 而非视图宽折算，实心段（α255）实际只到视图 0.28×899≈252＝屏 ≈300，x476 后即海报全亮＝文字尾缘
    // 520–708 带全露亮部（FAIL）。新表按屏幕坐标反推视图/线宽比例**重定义**（w=1872，屏偏移 +48）：
    // 渐变线宽 L＝w×SPAN＝1152＝屏 x480..1200；屏→视图 x＝屏−48，下表停靠（视图x｜屏x｜pos=x/1152｜α）＝
    //   0｜48｜0.000｜255 ｜ 432｜480＝海报左缘｜0.375｜255（x=0..480 屏＝100% 实心页面底色，x480 无硬跳）
    //   552｜600｜0.4792｜235≈92% ｜ 672｜720｜0.5833｜204≈80%（文字尾缘 660｜708 落在 92→80% 带＝平滑渐暗）
    //   832｜880｜0.7222｜128≈50% ｜ 992｜1040｜0.8611｜51≈20% ｜ 1152｜1200｜1.000｜0。
    private static final float LEFT_SPAN = 1152f / 1872f;
    private static final float[] LEFT_POS = {0f, 0.375f, 0.4792f, 0.5833f, 0.7222f, 0.8611f, 1f};
    private static final int[] LEFT_A = {255, 255, 235, 204, 128, 51, 0};
    private static final float[] TOP_POS = {0f, 0.5f, 1f};
    private static final int[] TOP_A = {224, 82, 0};
    private static final float[] BOTTOM_POS = {0f, 0.15f, 0.32f, 0.59f, 0.82f, 1f};
    private static final int[] BOTTOM_A = {255, 245, 184, 71, 15, 0};
    private static final float[] RIGHT_POS = {0f, 1f};
    private static final int[] RIGHT_A = {71, 0};

    public HomeHeroMaskView(Context context) {
        this(context, null);
    }

    public HomeHeroMaskView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        mPaint.setDither(true);                       // 防 8bit 渐变带
        mBg = ContextCompat.getColor(context, R.color.bg_page);
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;
        int r = mBg >> 16 & 0xFF;
        int g = mBg >> 8 & 0xFF;
        int b = mBg & 0xFF;
        // ①左文字保护带（实心→透明；R68 起停靠按屏坐标重定义，见停靠表注）
        mPaint.setShader(new LinearGradient(0, 0, w * LEFT_SPAN, 0,
                colors(r, g, b, LEFT_A), LEFT_POS, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, w * LEFT_SPAN, h, mPaint);
        // ②顶部压暗
        mPaint.setShader(new LinearGradient(0, 0, 0, h * TOP_END,
                colors(r, g, b, TOP_A), TOP_POS, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, w, h * TOP_END, mPaint);
        // ③底部融入页底
        mPaint.setShader(new LinearGradient(0, h, 0, h * (1 - BOTTOM_END),
                colors(r, g, b, BOTTOM_A), BOTTOM_POS, Shader.TileMode.CLAMP));
        canvas.drawRect(0, h * (1 - BOTTOM_END), w, h, mPaint);
        // ④右缘轻渐隐
        mPaint.setShader(new LinearGradient(w, 0, w * (1 - RIGHT_END), 0,
                colors(r, g, b, RIGHT_A), RIGHT_POS, Shader.TileMode.CLAMP));
        canvas.drawRect(w * (1 - RIGHT_END), 0, w, h, mPaint);
        mPaint.setShader(null);
    }

    private static int[] colors(int r, int g, int b, int[] alphas) {
        int[] out = new int[alphas.length];
        for (int i = 0; i < alphas.length; i++) out[i] = alphas[i] << 24 | r << 16 | g << 8 | b;
        return out;
    }
}
