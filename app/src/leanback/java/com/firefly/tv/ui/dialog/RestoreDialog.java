package com.firefly.tv.ui.dialog;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.text.TextUtils;
import android.util.Log;
import android.view.FocusFinder;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.fragment.app.FragmentActivity;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.firefly.tv.R;
import com.firefly.tv.databinding.DialogRestoreBinding;
import com.firefly.tv.db.AppDatabase;
import com.firefly.tv.impl.Callback;
import com.firefly.tv.ui.adapter.RestoreAdapter;
import com.firefly.tv.ui.custom.SpaceItemDecoration;
import com.firefly.tv.utils.FileChooser;
import com.firefly.tv.utils.Notify;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.File;

public class RestoreDialog extends BaseAlertDialog implements RestoreAdapter.OnClickListener {

    private DialogRestoreBinding binding;
    private RestoreAdapter adapter;
    private Callback callback;

    // 导入：系统文件选择器任选位置（网盘/Download/其他设备传来的 .bk.gz），不限于 /sdcard/TV/
    private final ActivityResultLauncher<Intent> launcher = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
        if (result.getResultCode() != Activity.RESULT_OK || result.getData() == null || result.getData().getData() == null) return;
        String path = FileChooser.getPathFromUri(result.getData().getData());
        if (TextUtils.isEmpty(path)) {
            Notify.show(R.string.backup_import_fail);
            return;
        }
        restore(new File(path));
    });

    public static RestoreDialog create() {
        return new RestoreDialog();
    }

    public RestoreDialog callback(Callback callback) {
        this.callback = callback;
        return this;
    }

    public void show(FragmentActivity activity) {
        show(activity.getSupportFragmentManager(), null);
    }

    @Override
    protected ViewBinding getBinding() {
        return binding = DialogRestoreBinding.inflate(getLayoutInflater());
    }

    @Override
    protected MaterialAlertDialogBuilder getBuilder() {
        return builder().setView(getBinding().getRoot());
    }

    @Override
    protected void initView() {
        adapter = new RestoreAdapter(this);
        binding.recycler.setAdapter(adapter);
        binding.recycler.setItemAnimator(null);
        binding.recycler.setHasFixedSize(false);
        binding.recycler.addItemDecoration(new SpaceItemDecoration(1, 16));
    }

    @Override
    protected void initEvent() {
        binding.importButton.setOnClickListener(v -> FileChooser.from(launcher).show());
    }

    @Override
    public void onItemClick(File item) {
        restore(item);
    }

    private void restore(File file) {
        AppDatabase.restore(file, callback);
        dismiss();
    }

    @Override
    public void onDeleteClick(File item) {
        if (adapter.remove(item) == 0) dismiss();
    }

    @Override
    public void onStart() {
        super.onStart();
        // 列表为空不再自动关闭：保留导入入口
        setWidth(0.4f);
        // β4 / T-218 要求 3＋4：恢复列表对话框的**越界 UP/DOWN 吃掉并留痕**（C 原先只能看到
        // `WindowManager: Unhandled key`，无法取证）。写在 RestoreDialog 而非基类：基类
        // `BaseAlertDialog` 在 `app/src/main/**`（共享手机 flavor），碰 main 就要先报并出手机包
        // ⇒ 只进这一个 leanback 对话框；二维码 `ConfigDialog` 按 A 指令完全不动。
        // R126（round126-项①）v17 方案废弃：`View.focusSearch` 在 RecyclerView 条目语境纵向
        // **恒返 null**——滚动轴被 LinearLayoutManager.onInterceptFocusSearch 拦截（行容器不可聚焦
        // ＝focusableOnly 寻的无内部候选；View.focusSearch 对 next==self 归 null）＝C round125
        // 六连按全 edge eaten 直证；且默认 DPAD 纵向路径（onKeyDown→moveFocus→同一 focusSearch）
        // 同样失败＝放行也移不动。改**显式纵向导航**：FocusFinder.findNextFocus(decor, focus, dir)
        // 绕开 RV 拦截直查弹窗全树，命中＝requestFocus 落焦＋动态留痕（to/row 读回非硬编码）；
        // 未命中且焦点在列表＝目标行 scrollToPosition＋≤3 拍等布局后按同列（文本↔文本、删除↔删除）
        // 落焦＝多条目超可见高度可达屏外行；仍无落点＝真越界＝edge eaten 账＋吃。UP/DOWN 一律
        // 由本闸处置＝焦点不逃出弹窗、不丢焦、不悬挂；LEFT/RIGHT/ENTER/BACK 不在闸内零变。
        if (getDialog() != null && binding != null) {
            final ViewGroup decor = binding.getRoot();   // 弹窗内容根（dialog_restore 顶层）＝FocusFinder 寻的树（含列表＋导入按钮）
            getDialog().setOnKeyListener((dialog, keyCode, event) -> {
                boolean up = keyCode == KeyEvent.KEYCODE_DPAD_UP;
                boolean down = keyCode == KeyEvent.KEYCODE_DPAD_DOWN;
                if (!up && !down) return false;
                if (event.getAction() == KeyEvent.ACTION_UP) return true;   // 同键抬起一并消费＝不二次投递
                return moveVertical(decor, up ? View.FOCUS_UP : View.FOCUS_DOWN, up ? "up" : "down");
            });
        }
    }

    /** R126：纵向显式导航闸＝findNextFocus 直查→未中且焦点在列表走屏外行滚动落焦→仍无＝真越界留痕；全路径 return true（焦点不出弹窗）。 */
    private boolean moveVertical(ViewGroup decor, int direction, String dir) {
        View focus = getDialog() == null ? null : getDialog().getCurrentFocus();
        int row = posOf(focus);
        if (focus != null) {
            View next = FocusFinder.getInstance().findNextFocus(decor, focus, direction);
            if (next != null && next != focus && next.requestFocus()) {
                Log.d("FireFlyFocus", "focusMove from=restoreDialog to=" + who(next)
                        + " row=" + posOf(next) + " vis=true mode=dialog moved key=" + dir);
                return true;
            }
            if (next == null && row >= 0 && adapter != null) {
                // 屏外条目＝可视树无候选：显式滚到目标行再落焦（同列语义：文本/删除跟列）
                int target = direction == View.FOCUS_UP ? row - 1 : row + 1;
                if (target >= 0 && target < adapter.getItemCount()) {
                    final int col = focus.getId() == R.id.delete ? 1 : 0;
                    binding.recycler.scrollToPosition(target);
                    focusOffScreen(target, col, 1, dir);
                    return true;
                }
            }
        }
        Log.d("FireFlyFocus", "focusMove from=restoreDialog to=none row=" + row
                + " vis=true mode=dialog edge eaten key=" + dir);
        return true;
    }

    /** R126：滚动后落焦＝目标行 ViewHolder 未就位（布局下一帧）＝≤3 拍重试；行内按列取件，缺件退任一可焦件。 */
    private void focusOffScreen(int target, int col, int attempt, String dir) {
        RecyclerView.ViewHolder vh = binding.recycler.findViewHolderForAdapterPosition(target);
        if (vh != null) {
            View t = vh.itemView.findViewById(R.id.text);
            View d = vh.itemView.findViewById(R.id.delete);
            View want = col == 1 ? d : t;
            if (want == null) want = t != null ? t : d;
            if (want != null && want.requestFocus()) {
                Log.d("FireFlyFocus", "focusMove from=restoreDialog to=scroll:" + who(want)
                        + " row=" + target + " vis=true mode=dialog moved key=" + dir);
                return;
            }
        }
        if (attempt < 3) {
            binding.recycler.post(() -> focusOffScreen(target, col, attempt + 1, dir));
            return;
        }
        Log.d("FireFlyFocus", "focusMove from=restoreDialog to=none row=" + target
                + " vis=true mode=dialog edge eaten key=" + dir);
    }

    /** R126：焦点件→列表行位（非列表件＝-1＝导入按钮/标题栏）＝沿父链到 recycler 直接子项取 holder。 */
    private int posOf(View v) {
        if (binding == null || v == null) return -1;
        View row = v;
        while (row != null && row.getParent() != binding.recycler) {
            android.view.ViewParent p = row.getParent();
            row = (p instanceof View) ? (View) p : null;
        }
        if (row == null) return -1;
        RecyclerView.ViewHolder vh = binding.recycler.getChildViewHolder(row);
        return vh == null ? -1 : vh.getAdapterPosition();
    }

    /** R126：落点动态名＝row（条目文本）/del（行内删除图标）/import（导入按钮）＝账上 to 非硬编码。 */
    private static String who(View v) {
        if (v == null) return "none";
        if (v.getId() == R.id.importButton) return "import";
        if (v.getId() == R.id.delete) return "del";
        if (v.getId() == R.id.text) return "row";
        return "other";
    }
}
