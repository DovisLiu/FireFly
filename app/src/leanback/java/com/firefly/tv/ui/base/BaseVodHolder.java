package com.firefly.tv.ui.base;

import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.leanback.widget.Presenter;

import com.firefly.tv.R;
import com.firefly.tv.bean.Vod;

public abstract class BaseVodHolder extends Presenter.ViewHolder {

    private final View mCard;

    /** R78（§9）：统一选中档＝海报**底缘固定**上向左右对称放大（行级聚焦缩放已退役＝无双放大）。
     *  R89（β24·R6）：1.10×→**1.05×**（手测 3 定稿＝放大收敛、上探量约减半；elevation 12dp 层级方案沿保）。 */
    public static final float SEL_SCALE = 1.05f;

    /**
     * R89（β24·R6）：行内聚焦时未选海报轻微压暗遮罩＝黑 15%（12–18% 区间取中，单源此处）；
     * 选中海报 elevation 6dp 轻微投影（非描边非外框；行/grid clipChildren=false 已放行＝可见）。
     */
    private static final android.graphics.drawable.ColorDrawable DIM_MASK =
            new android.graphics.drawable.ColorDrawable(0x26000000);
    private static final float SEL_ELEVATION_DP = 6f;
    private static int sDelBg = -1;   // R105（A2）：删除遮罩底色惰性解析单源（black_50）
    private static int sTextPrimary;
    private static int sTextSecondary;
    private static boolean sColorsResolved;

    public BaseVodHolder(View view) {
        super(view);
        mCard = view;
        // R78（§9）：旧「整卡 ResUtil.FOCUS_SCALE 缩放」退役（与 leanback 行级聚焦叠加＝双重放大根因之一），
        // 焦点视觉统一收敛为 applySel＝图底缘 pivot 1.10×＋片名加粗；外框 selector_vod 随布局 foreground 删除。
        view.setOnFocusChangeListener((v, hasFocus) -> applySel(v, hasFocus));
    }

    /**
     * R78（§9）统一选中态单点实现（HistoryPresenter.ViewHolder 非本类子类，同源复用此静态）。
     * pivot＝图片宽中点×高底缘 ⇒ 向上＋左右对称生长、底缘恒定不位移邻卡；on＝1.10×＋加粗，off＝逐字复位。
     * R84（④）：角标随图同步——year/site/remark/progress 与 image 同锚（RelativeLayout 兄弟节点，旧实现只
     * 缩放 image＝选中时角标错位根因）。统一锚点＝image 底缘中点（root 坐标系），各叠层 pivot＝锚点−自身
     * left/top ⇒ 视觉上「图＋角标」整张海报一起底缘锚定 1.10×，片名只加粗不缩放，delete 遮罩不入组
     * （删除态按钮与 name 对齐拉伸＝保持原位，非本轮范围）。
     */
    public static void applySel(View root, boolean on) {
        if (root == null) return;
        View image = root.findViewById(R.id.image);
        if (image != null) {
            float cx = image.getLeft() + image.getWidth() / 2f;
            float cy = image.getTop() + image.getHeight();
            scaleSel(image, cx, cy, on);
            // R89（β24·R6）：选中海报轻微投影（elevation，非描边非外框；行与 grid 均已放行裁剪）。
            float el = on ? SEL_ELEVATION_DP * root.getResources().getDisplayMetrics().density : 0f;
            image.setElevation(el);
            int[] overlays = {R.id.year, R.id.site, R.id.remark, R.id.progress};
            for (int id : overlays) {
                View v = root.findViewById(id);
                // 仅收「与 image 同层直接兄弟」的海报叠层（adapter_vod/_rect）；
                // _list 形态的 remark 是右侧文本列（异层）＝不入组，防止横条卡版式被拉坏。
                // R93（追加·手测9）：角标 elevation 随 image 同抬——旧只抬 image（6dp＞角标 0dp），
                // Z 序压过文档序＝选中时右上评分/左上第z集/进度被海报盖住根因。同 Z＝兄弟文档序角标在上。
                if (v != null && v.getParent() == image.getParent()) {
                    scaleSel(v, cx, cy, on);
                    v.setElevation(el);
                }
            }
        }
        // R105（round105-A2 最终口径）：删除态＝选中卡**不显示删除遮罩（不暗化）但保留垃圾桶**、
        // 未选卡＝遮罩＋垃圾桶。旧 bug 根因＝选中时 image elevation 6dp 压过 delete（Z=0）＝选中卡
        // 垃圾桶被放大海报盖住不显示（R93-N9 同族 Z 序问题，delete 当时按 R84 口径排除在组外）。
        // 修＝delete 随 image 同抬 Z（仍不入缩放组＝原位拉伸口径沿 R84），聚焦帧背景转透明去遮罩。
        View del = root.findViewById(R.id.delete);
        if (del != null) {
            float elDel = on ? SEL_ELEVATION_DP * root.getResources().getDisplayMetrics().density : 0f;
            del.setElevation(elDel);
            if (del.getVisibility() == View.VISIBLE)
                del.setBackgroundColor(on ? 0x00000000 : delBg(root));
        }
        dimRow(root, on);                              // R89（β24·R6）：行内其余海报压暗／离焦复位
        View name = root.findViewById(R.id.name);
        if (name instanceof TextView) {
            TextView tv = (TextView) name;
            tv.getPaint().setFakeBoldText(on);
            resolveColors(tv.getContext());            // R89（β24·R6）：选中提亮＝主色，未选＝次级色
            tv.setTextColor(on ? sTextPrimary : sTextSecondary);
            name.invalidate();
        }
    }

    /**
     * R89（β24·R6）：行级压暗收口＝同父容器（grid 行）全部兄弟卡 image foreground 统一设定。
     * 行间/行内移动天然互不残留：本卡聚焦＝其余压暗；本卡失焦（含焦点去了他行）＝整行复位；
     * 他卡聚焦＝由他卡自己的事件收口。**新建/回收**的子件由 bind 默认态（无 foreground）与 resetSel 兜底。
     */
    private static void dimRow(View root, boolean dimOthers) {
        android.view.ViewParent parent = root.getParent();
        if (!(parent instanceof ViewGroup)) return;
        ViewGroup row = (ViewGroup) parent;
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            View img = child.findViewById(R.id.image);
            if (img == null) continue;
            // R105（round105-B8）：选中卡细白框＝image foreground（只框图像区不含文字、
            // 不改布局/pitch）；未选卡压暗遮罩沿 R89。离焦/回收复位沿旧（null）。
            img.setForeground(child == root ? (dimOthers ? selFrame(img) : null) : (dimOthers ? DIM_MASK : null));
        }
    }

    /** R105（round105-B8）：全站海报选中细白框单源＝1dp(≈2px)、70% 半透明白、圆角随海报
     *  （Vod.Grid 12dp 同源）；实例常量无状态可跨 view 共享 foreground。 */
    private static android.graphics.drawable.GradientDrawable sSelFrame;

    private static android.graphics.drawable.GradientDrawable selFrame(View host) {
        if (sSelFrame == null) {
            float d = host.getResources().getDisplayMetrics().density;
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
            g.setCornerRadius(12f * d);
            g.setStroke(Math.max(1, Math.round(d)), 0xB3FFFFFF);
            sSelFrame = g;
        }
        return sSelFrame;
    }

    /** R89（β24·R6）：主题文字色惰性解析（一次缓存；TV 恒深色基线下两值稳定）。 */
    private static void resolveColors(android.content.Context context) {
        if (sColorsResolved) return;
        android.util.TypedValue tv = new android.util.TypedValue();
        context.getTheme().resolveAttribute(android.R.attr.textColorPrimary, tv, true);
        sTextPrimary = tv.resourceId != 0 ? context.getColor(tv.resourceId) : context.getColor(android.R.color.white);
        context.getTheme().resolveAttribute(android.R.attr.textColorSecondary, tv, true);
        sTextSecondary = tv.resourceId != 0 ? context.getColor(tv.resourceId) : context.getColor(android.R.color.darker_gray);
        sColorsResolved = true;
    }

    /** R84（④）：单视图绕「整图底缘中点」锚定缩放——pivot 换算到视图自身坐标系。 */
    private static void scaleSel(View v, float cx, float cy, boolean on) {
        v.setPivotX(cx - v.getLeft());
        v.setPivotY(cy - v.getTop());
        v.animate().scaleX(on ? SEL_SCALE : 1f).scaleY(on ? SEL_SCALE : 1f).setDuration(150).start();
    }

    /** R105（A2）：删除遮罩底色单源＝adapter_vod 族 @color/black_50（与 XML 初值同源）。 */
    private static int delBg(View v) {
        if (sDelBg < 0) sDelBg = v.getContext().getResources().getColor(R.color.black_50);
        return sDelBg;
    }

    /** R78（§9）：回收复位单点——VodPresenter.onUnbindViewHolder 调用（跨包不可直取 itemView）。 */
    public void resetSel() {
        applySel(mCard, false);
    }

    public abstract void initView(Vod item);

    public abstract void unbind();
}
