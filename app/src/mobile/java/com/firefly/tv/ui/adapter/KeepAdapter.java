package com.firefly.tv.ui.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.firefly.tv.bean.Keep;
import com.firefly.tv.databinding.AdapterVodBinding;
import com.firefly.tv.ui.custom.GlassEdgeDrawable;
import com.firefly.tv.utils.EpisodeNameUtil;
import com.firefly.tv.utils.ImgUtil;

public class KeepAdapter extends BaseDiffAdapter<Keep, KeepAdapter.ViewHolder> {

    private final OnClickListener listener;
    private int width, height;
    private boolean delete;

    public KeepAdapter(OnClickListener listener) {
        this.listener = listener;
    }

    public interface OnClickListener {

        void onItemClick(Keep item);

        void onItemDelete(Keep item);

        boolean onLongClick();
    }

    public void setSize(int[] size) {
        this.width = size[0];
        this.height = size[1];
    }

    public boolean isDelete() {
        return delete;
    }

    public void setDelete(boolean delete) {
        this.delete = delete;
        notifyItemRangeChanged(0, getItemCount());
    }

    @Override
    public void clear() {
        super.clear();
        setDelete(false);
        Keep.deleteAll();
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
        holder.binding.name.setText(item.getVodName());
        // β83 第6条（Q3 甲）：收藏行左上角标，与上面历史行、leanback 收藏档同一写法；源名不再进卡面。
        // β35 模块 A：左上优先显新列 vodShowRemarks 的**原文**（源给"更新至20"显状态、给"评分: 8.8"显评分，与网格卡同文本口径）；
        // 老记录该列为空 ⇒ 回落旧列取值。
        String show = item.getVodShowRemarks();
        // β8 R1＋R2＋R3（乙案）：vodShowRemarks 非空→显原文（不清洗不截断，与 β35 现状逐字一致）；
        // 该列空→回落详情页选集格同款 episodeLabel（角标与详情页同字样，无集号也上屏）；再为空才 GONE，不出现空角标。
        String label = show == null || show.isEmpty() ? EpisodeNameUtil.episodeLabel(item.getVodRemarks()) : show;
        holder.binding.year.setText(label);
        // β8 裁2：显隐判据走 `trim().isEmpty()`（任一档取到的文本若是纯空白就不留空胶囊），setText 仍是未 trim 原值⇒与详情页逐字一致。
        // 不用 String.isBlank()：那是 API 30＋，本包 minSdk 24，与 leanback 四处同一判据（R4）。
        holder.binding.year.setVisibility(label.trim().isEmpty() ? View.GONE : View.VISIBLE);
        holder.binding.site.setVisibility(View.GONE);
        holder.binding.remark.setVisibility(View.GONE);
        holder.binding.progress.setVisibility(View.GONE);
        holder.binding.delete.setVisibility(!delete ? View.GONE : View.VISIBLE);
        ImgUtil.load(item.getVodName(), item.getVodPic(), holder.binding.image);
        setClickListener(holder.binding, item);
    }

    private void setClickListener(AdapterVodBinding binding, Keep item) {
        // β31 B2：root 恒 onItemClick（删除态由宿主监听退态，不再在卡上分流）；垃圾桶独立监听才删除该条。
        binding.getRoot().setOnLongClickListener(view -> listener.onLongClick());
        binding.getRoot().setOnClickListener(view -> listener.onItemClick(item));
        binding.delete.setOnClickListener(view -> listener.onItemDelete(item));
    }

    public class ViewHolder extends RecyclerView.ViewHolder {

        private final AdapterVodBinding binding;

        ViewHolder(@NonNull AdapterVodBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
            // β84 玻璃批 2：收藏卡叠同一条方向性高光边（本卡＝首页那一行与收藏页共用的同一张卡，与 HistoryAdapter 那处成对）。
            // 本卡叠 5 层，顺序就地写全、不让人再去别处找＝①底板 black_20 ②海报图 ③**高光**（image 的 foreground）④左上/右上/左下三枚角标与删除覆盖层 ⑤根布局的水波。
            binding.image.setForeground(new GlassEdgeDrawable(binding.image.getContext()));
        }
    }
}
