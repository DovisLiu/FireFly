package com.firefly.tv.ui.custom;

import android.content.Context;
import android.util.AttributeSet;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;
import androidx.leanback.widget.HorizontalGridView;
import androidx.leanback.widget.OnChildViewHolderSelectedListener;
import androidx.leanback.widget.VerticalGridView;
import androidx.recyclerview.widget.RecyclerView;

import com.firefly.tv.R;
import com.firefly.tv.utils.KeyUtil;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

public class CustomVerticalGridView extends VerticalGridView {

    private static final int CARRY_UP_DELAY = 25;
    private static final int CARRY_UP_RETRY = 3;

    private List<View> views;
    private boolean pressDown;
    private boolean moveTop;
    // β9 R4 只读留痕：上一次 carryUp 的实际成因与当时的行号（只给日志用，不参与任何判定）。
    private String carryStatus = "not-called";
    private int carryOriginRow = -1;
    // β10 R2/R3：显形分类栏已挂起（滚动中不切，等 IDLE 再切，避免动画中重排造成海报重叠）。
    private boolean headerShowPending;
    // β10 R2：向上滚到顶即显形；dy<0 表示内容下移＝视口往上走，只在 UP 方向触发，下翻隐藏行为不受影响。
    private final RecyclerView.OnScrollListener headerScrollListener = new RecyclerView.OnScrollListener() {
        @Override
        public void onScrolled(@NonNull RecyclerView parent, int dx, int dy) {
            if (dy < 0) requestShowHeader();
        }

        @Override
        public void onScrollStateChanged(@NonNull RecyclerView parent, int newState) {
            if (newState == RecyclerView.SCROLL_STATE_IDLE && headerShowPending) requestShowHeader();
        }
    };

    public CustomVerticalGridView(@NonNull Context context) {
        this(context, null);
    }

    public CustomVerticalGridView(@NonNull Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public CustomVerticalGridView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyle) {
        super(context, attrs, defStyle);
        setMoveTop(true);
        addOnScrollListener(headerScrollListener);
    }

    @Override
    protected void initAttributes(@NonNull Context context, @Nullable AttributeSet attrs) {
        super.initAttributes(context, attrs);
        setOnChildViewHolderSelectedListener(new OnChildViewHolderSelectedListener() {
            @Override
            public void onChildViewHolderSelected(@NonNull RecyclerView parent, @Nullable ViewHolder child, int position, int subposition) {
                if (pressDown && position == 1) hideHeader();
                // β9 R5：原 `pressUp && position == 0 → showHeader()` 是死分支（页内 UP 由 Activity 先接管，
                // 本视图的 dispatchKeyEvent 永远收不到 UP 的 ACTION_DOWN，pressUp 永不置 true）。
                // 删掉该分支与 pressUp 字段；显形改由 requestShowHeader()（β10 R2：网格已滚到顶即显形）承担。
            }
        });
    }

    public void setHeader(FragmentActivity activity, int... layoutIds) {
        if (activity != null) views = Arrays.stream(layoutIds).mapToObj(id -> (View) activity.findViewById(id)).filter(Objects::nonNull).toList();
    }

    public void setMoveTop(boolean moveTop) {
        this.moveTop = moveTop;
    }

    public void hideHeader() {
        if (views != null) for (View view : views) view.setVisibility(View.GONE);
    }

    public void showHeader() {
        if (views != null) for (View view : views) view.setVisibility(View.VISIBLE);
    }

    public boolean isHeaderVisible() {
        if (views != null) for (View view : views) if (view.getId() == R.id.recycler && view.getVisibility() == View.VISIBLE) return true;
        return false;
    }

    @Override
    public boolean dispatchKeyEvent(@NonNull KeyEvent event) {
        // β9 R5：标志成对复位——原来只在 ACTION_DOWN 赋值、抬起不复位，
        // 陈旧的 pressDown 会让 carryUp 交焦到 position==1 时误触发 hideHeader()（把分类栏藏掉）。
        if (!KeyUtil.isActionDown(event)) {
            pressDown = false;
            return super.dispatchKeyEvent(event);
        }
        if (KeyUtil.isBackKey(event)) return moveTop && moveToTop();
        pressDown = KeyUtil.isDownKey(event);
        // β10 R3：下键一到，作废任何挂起的显形——否则滚动收尾（IDLE）时会把刚被下翻隐藏的分类栏又放回来。
        if (pressDown) headerShowPending = false;
        return super.dispatchKeyEvent(event);
    }

    public boolean moveToTop() {
        if (views == null || getSelectedPosition() == 0 || getAdapter() == null || getAdapter().getItemCount() == 0) return false;
        for (View view : views) if (view.getId() == R.id.recycler) view.requestFocus();
        scrollToPosition(0);
        showHeader();
        return true;
    }

    /**
     * β39 / beta69 问题1（A 派单：点播页上翻越行）。
     * 根因：连续下翻后上一行已被回收，系统的几何焦点搜索没有落点 ⇒ 焦点原地 ⇒ 共享探针
     * {@code NavOverlay.probeUp} 如实判 {@code focus == down} 为 edge-unchanged ⇒ 交导航，
     * 用户看到的就是"按一次上键跳到顶部导航"。
     * 修法：由**页面自己的内容网格**把上一行请回布局（β10 R1：只有目标行已回收才动 scrollToPosition；
     * 目标行已在布局内时不预滚，直接交焦由 RecyclerView／leanback 平滑滚），下一帧再把焦点交过去；
     * 探针与 NavOverlay 的判据一字未动（它服务所有页面），只是这一把 UP 在到达探针之前已在页内到位。
     * 本方法只在"焦点确实在本网格内、且不是最上一行"时接管；position==0 返回 false，
     * 交回 {@code VodActivity} 逐级回退到分类栏（β9 R3：有筛选行时 position==0 正是筛选行最上一行）。
     * β9 R1/R2：行内逐行（target=position-1，筛选行与海报行同一把尺），交焦定位到 target 行，
     * 几何搜索只决定列且必须校验落点行号 == target，越界即不交焦。
     * {@code filterRowCount} 只用于留痕（判断"海报首行→筛选行"这一步），行为不依赖它。
     * 挂载面：目前只有 {@code fragment_type.xml} 的内容网格用本视图（TypeFragment），不牵其他页。
     */
    public boolean carryUp(int filterRowCount) {
        pressDown = false;   // β9 R5：页内接管的这一把不是下键滚动，不许触发 hideHeader() 把分类栏藏掉
        carryStatus = "row-null";
        carryOriginRow = -1;
        View row = getFocusedChild();
        if (row == null) return false;
        RecyclerView.ViewHolder holder = findContainingViewHolder(row);
        if (holder == null) {
            carryStatus = "holder-null";
            return false;
        }
        int position = holder.getAbsoluteAdapterPosition();
        carryOriginRow = position;
        if (position <= 0) {
            carryStatus = "first-row";
            Log.d("FireFlyFocus", "up carry=skip pos=" + position + " firstVis=" + firstVisiblePosition() + " -> bar");
            return false;
        }
        carryStatus = "take";
        int target = position - 1;
        // β10 R1：目标行已在布局内（holder 已 attach）⇒ **不调 scrollToPosition**，交焦后由 RecyclerView／leanback 平滑滚，
        // 上翻才有与下翻同样的缓动；只有目标行已回收（holder 不在布局内）才用 scrollToPosition 兜底。
        // 两条 β9 硬约束一字未削弱：target 仍恒 = position-1；交焦仍必须校验落点行号 == target。
        RecyclerView.ViewHolder attached = findViewHolderForAdapterPosition(target);
        boolean laidOut = attached != null && attached.itemView.getParent() == this;
        if (!laidOut) scrollToPosition(target);
        Log.d("FireFlyFocus", "up carry=take pos=" + position + " target=" + target + " originRow=" + position
                + " firstVis=" + firstVisiblePosition() + " sel=" + getSelectedPosition()
                + " scroll=" + (laidOut ? "anim" : "fallback")
                + (position == filterRowCount ? " step=first-row -> filter row=" + target : ""));
        focusRow(target, CARRY_UP_RETRY);
        return true;
    }

    // β9 R2：交焦**定位到 target 行**——几何 focusSearch(UP) 只用来决定列，
    // 且必须校验落点行号 == target；越界即不交焦（宁可保持原焦点），杜绝"一次上键跳两行"。
    // 延帧时的 origin 行号照样打出来（R4 坐实用）：若 scrollToPosition 已把 origin 推走，这里会看得见。
    private void focusRow(int target, int left) {
        postDelayed(() -> {
            RecyclerView.ViewHolder next = findViewHolderForAdapterPosition(target);
            if (next == null) {
                if (left > 0) focusRow(target, left - 1);
                else Log.d("FireFlyFocus", "up carry=failed target=" + target + " reason=not-laid-out firstVis=" + firstVisiblePosition());
                return;
            }
            View origin = findFocus();
            int originRow = rowPositionOf(origin);
            Log.d("FireFlyFocus", "up focusRow target=" + target + " originRow=" + originRow + " left=" + left);
            View dest = origin == null ? null : origin.focusSearch(View.FOCUS_UP);
            int geometryLand = rowPositionOf(dest);
            boolean moved;
            if (dest != null && dest != origin && geometryLand == target) {
                moved = dest.requestFocus();               // 甲：列沿用几何，行号已校验 == target
            } else {
                moved = focusInRow(next.itemView, origin);  // 几何越界 ⇒ 落点限制在 target 行内
            }
            int land = rowPositionOf(findFocus());
            if (moved) requestShowHeader();                 // β10 R2：网格已滚到顶就显形（β9 R5「落回第 0 行显形」被它覆盖）
            Log.d("FireFlyFocus", "up carry=done target=" + target + " moved=" + moved + " land=" + land
                    + " geometryLand=" + geometryLand + " firstVis=" + firstVisiblePosition()
                    + " focus=" + (findFocus() == null ? "null" : findFocus().getId()));
        }, CARRY_UP_DELAY);
    }

    /** β9 R4 只读：上一次 {@link #carryUp(int)} 的实际成因（row-null／holder-null／first-row／take），仅供日志留痕。 */
    public String carryStatus() {
        return carryStatus;
    }

    /** β9 R4 只读：上一次 {@link #carryUp(int)} 看到的行号（取不到为 -1），仅供日志留痕。 */
    public int carryOriginRow() {
        return carryOriginRow;
    }

    private int rowPositionOf(View view) {
        if (view == null) return -1;
        RecyclerView.ViewHolder holder = findContainingViewHolder(view);
        return holder == null ? -1 : holder.getAbsoluteAdapterPosition();
    }

    private int columnOf(View view) {
        return view != null && view.getParent() instanceof ViewGroup parent ? parent.indexOfChild(view) : -1;
    }

    /**
     * β9 R2 甲：落点限制在 target 行内——先取 origin 同列的卡片（行容器是 leanback {@code ListRowView}，
     * 卡片在它内部的 {@code HorizontalGridView} 里，所以要下钻一层），再退到行本身，最后行内首个可聚焦子视图。
     * 任何一步都只在 target 行内取，绝不越过 target。
     */
    private boolean focusInRow(View rowView, View origin) {
        if (rowView == null) return false;
        int column = columnOf(origin);
        ViewGroup cards = rowView instanceof ViewGroup group ? findCardRow(group) : null;
        if (cards != null) {
            if (column >= 0 && column < cards.getChildCount()) {
                View same = cards.getChildAt(column);
                if (same != null && same.requestFocus()) return true;
            }
            for (int i = 0; i < cards.getChildCount(); i++) {
                if (cards.getChildAt(i).requestFocus()) return true;
            }
        }
        return rowView.requestFocus();
    }

    /** 行内卡片容器（leanback {@code ListRowView} 里的 {@code HorizontalGridView}）；找不到返回 null。 */
    private ViewGroup findCardRow(ViewGroup root) {
        for (int i = 0; i < root.getChildCount(); i++) {
            View child = root.getChildAt(i);
            if (child instanceof HorizontalGridView) return (ViewGroup) child;
            if (child instanceof ViewGroup group) {
                ViewGroup found = findCardRow(group);
                if (found != null) return found;
            }
        }
        return null;
    }

    /**
     * β10 R2/R3：网格已滚到顶（首可见行 == 0）即显形分类栏，不再等焦点落到第 0 行；
     * 滚动进行中先挂起，等 {@code SCROLL_STATE_IDLE} 再切，避免动画中重排造成那一帧海报重叠。
     * 下翻隐藏（{@code pressDown && position == 1}）不动：显形只在 UP 方向触发，且下键一到就作废挂起。
     */
    private void requestShowHeader() {
        if (firstVisiblePosition() != 0) {
            headerShowPending = false;
            return;
        }
        if (getScrollState() == RecyclerView.SCROLL_STATE_IDLE) {
            headerShowPending = false;
            showHeader();
        } else {
            headerShowPending = true;
        }
    }

    /**
     * β10 ★替换 β9 口径：leanback 的 {@code GridLayoutManager} 继承 {@code RecyclerView.LayoutManager}，
     * **不是** androidx {@code LinearLayoutManager} 的子类（javap 实证，见 beta10-firstvisible-selfcheck.log），
     * β9 的 {@code instanceof LinearLayoutManager} 恒 false ⇒ 首可见行恒 -1，R2 判定无法生效。
     * leanback 该 LM 与 {@code BaseGridView} 都没有公开首可见行 API，故改由已挂载子视图推算：
     * 取所有已挂载行里最小的 adapter 行号（与 {@link #rowPositionOf(View)} 同一口径，与子视图顺序无关）。
     */
    private int firstVisiblePosition() {
        int first = -1;
        for (int i = 0; i < getChildCount(); i++) {
            int position = rowPositionOf(getChildAt(i));
            if (position >= 0 && (first < 0 || position < first)) first = position;
        }
        return first;
    }
}
