package com.firefly.tv.ui.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.firefly.tv.Product;
import com.firefly.tv.bean.History;
import com.firefly.tv.databinding.AdapterVodBinding;
import com.firefly.tv.utils.EpisodeNameUtil;
import com.firefly.tv.utils.ImgUtil;
import com.firefly.tv.utils.ResUtil;

public class HistoryAdapter extends BaseDiffAdapter<History, HistoryAdapter.ViewHolder> {

    private final OnClickListener listener;
    private int width, height;
    private boolean delete;

    public HistoryAdapter(OnClickListener listener) {
        this.listener = listener;
        setLayoutSize();
    }

    public interface OnClickListener {

        void onItemClick(History item);

        void onItemDelete(History item);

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

    private void setClickListener(View root, History item) {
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
        History item = getItem(position);
        setClickListener(holder.itemView, item);
        holder.binding.name.setText(item.getVodName());
        // β35 模块 A：左上＝集号（与首页行 HistoryPresenter 同尺）；原「右上站点名」角标取消——
        // getSiteName() 不再进卡面，改 GONE；右下备注保持不显。
        // β8 R1＋R2：左上字样＝详情页选集格同款 episodeLabel（前置白名单＋「第N集」＋后置尾串），角标与详情页同字样；
        // 显隐只看文本空不空——解析不出集号也上屏（落回剥后原名），仅 vodRemarks 为空才 GONE。
        // R89（β24·R10）：左上＝仅历史剧集「第z集」（与首页行 HistoryPresenter 同尺同退役口径）；
        // 右上＝唯一评分角标（site 节点，无评分显 0 不隐藏）。
        int z = com.firefly.tv.bean.EpisodeOrder.parseNumber(item.getVodRemarks());
        String label = z > 0 ? holder.itemView.getContext().getString(com.firefly.tv.R.string.meta_now_ep, z) : "";
        holder.binding.year.setText(label);
        // β8 裁2：显隐判据走 `trim().isEmpty()`（纯空白不留一个只有背景的空胶囊），文本仍是未 trim 原值⇒与详情页逐字一致。
        // 不用 String.isBlank()：那是 API 30＋，本包 minSdk 24、电视 Android 9／API 28，属 β27 同型的运行期 NoSuchMethodError 坑。
        holder.binding.year.setVisibility(label.trim().isEmpty() ? View.GONE : View.VISIBLE);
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
