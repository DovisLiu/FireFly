package com.firefly.tv.ui.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.firefly.tv.Product;
import com.firefly.tv.bean.Keep;
import com.firefly.tv.databinding.AdapterVodBinding;
import com.firefly.tv.utils.EpisodeNameUtil;
import com.firefly.tv.utils.ImgUtil;
import com.firefly.tv.utils.ResUtil;

public class KeepAdapter extends BaseDiffAdapter<Keep, KeepAdapter.ViewHolder> {

    private final OnClickListener listener;
    private int width, height;
    private boolean delete;

    public KeepAdapter(OnClickListener listener) {
        this.listener = listener;
        setLayoutSize();
    }

    public interface OnClickListener {

        void onItemClick(Keep item);

        void onItemDelete(Keep item);

        boolean onLongClick();
    }

    private void setLayoutSize() {
        int space = ResUtil.dp2px(48) + ResUtil.dp2px(16 * (Product.getColumn() - 1));
        int base = ResUtil.getScreenWidth() - space;
        width = base / Product.getColumn();
        height = (int) (width / 0.75f);
    }

    public boolean isDelete() {
        return delete;
    }

    public void setDelete(boolean delete) {
        this.delete = delete;
        notifyItemRangeChanged(0, getItemCount());
    }

    private void setClickListener(View root, Keep item) {
        root.setOnLongClickListener(view -> listener.onLongClick());
        root.setOnClickListener(view -> {
            if (isDelete()) listener.onItemDelete(item);
            else listener.onItemClick(item);
        });
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ViewHolder holder = new ViewHolder(AdapterVodBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        holder.binding.getRoot().getLayoutParams().width = width;
        holder.binding.image.getLayoutParams().height = height;
        return holder;
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Keep item = getItem(position);
        setClickListener(holder.itemView, item);
        holder.binding.name.setText(item.getVodName());
        // β35 模块 A：左上＝新列原文、空则回落旧列解析集号（与首页行 KeepPresenter 同尺）；
        // 原「右上站点名」角标取消——getSiteName() 不再进卡面，改 GONE；右下备注保持不显。
        String show = item.getVodShowRemarks();
        // β8 R1＋R2＋R3（乙案）：vodShowRemarks 非空→显原文（不清洗不截断，与 β35 现状逐字一致）；
        // 该列空→回落详情页选集格同款 episodeLabel（角标与详情页同字样，无集号也上屏）；再为空才 GONE。
        // R89（β24·R10）：收藏非历史容器＝左上取消；右上＝唯一评分角标（site，无评分显 0 不隐藏）。
        holder.binding.year.setText("");
        // β8 裁2：显隐判据走 `trim().isEmpty()`（任一档取到的文本若是纯空白就不留空胶囊），setText 仍是未 trim 原值⇒与详情页逐字一致。
        // 不用 String.isBlank()：那是 API 30＋，本包 minSdk 24、电视 Android 9／API 28，属 β27 同型的运行期 NoSuchMethodError 坑。
        holder.binding.year.setVisibility(View.GONE);
        holder.binding.site.setText(com.firefly.tv.utils.BackdropDiscovery.scoreText(item.getVodName(), 0d));
        holder.binding.site.setTag(com.firefly.tv.R.id.rating_watch_name, item.getVodName());   // R93（手测⑦）
        holder.binding.site.setVisibility(View.VISIBLE);
        holder.binding.remark.setVisibility(View.GONE);
        holder.binding.delete.setVisibility(!delete ? View.GONE : View.VISIBLE);
        ImgUtil.load(item.getVodName(), item.getVodPic(), holder.binding.image);
    }

    public class ViewHolder extends RecyclerView.ViewHolder {

        private final AdapterVodBinding binding;

        public ViewHolder(@NonNull AdapterVodBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
            setFocusListener();
        }

        private void setFocusListener() {
            itemView.setOnFocusChangeListener((v, hasFocus) -> {
                if (hasFocus) {
                    v.animate().scaleX(ResUtil.FOCUS_SCALE).scaleY(ResUtil.FOCUS_SCALE).setDuration(150).start();
                    v.setTranslationZ(10f);
                    v.setSelected(true);
                } else {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(150).start();
                    v.setTranslationZ(0f);
                    v.setSelected(false);
                }
            });
        }
    }
}
