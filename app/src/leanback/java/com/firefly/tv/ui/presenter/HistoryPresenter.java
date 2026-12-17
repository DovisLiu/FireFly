package com.firefly.tv.ui.presenter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.leanback.widget.Presenter;

import com.bumptech.glide.Glide;
import com.firefly.tv.Product;
import com.firefly.tv.bean.History;
import com.firefly.tv.databinding.AdapterVodBinding;
import com.firefly.tv.utils.EpisodeNameUtil;
import com.firefly.tv.utils.ImgUtil;
import com.firefly.tv.utils.ResUtil;

public class HistoryPresenter extends Presenter {

    private final OnClickListener listener;
    private int width, height;
    private boolean delete;

    public HistoryPresenter(OnClickListener listener) {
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
    public Presenter.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent) {
        ViewHolder holder = new ViewHolder(AdapterVodBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        holder.binding.getRoot().getLayoutParams().width = width;
        holder.binding.image.getLayoutParams().height = height;
        return holder;
    }

    @Override
    public void onBindViewHolder(@NonNull Presenter.ViewHolder viewHolder, Object object) {
        History item = (History) object;
        boolean same = item.getVodName().equals(item.getVodRemarks());
        ViewHolder holder = (ViewHolder) viewHolder;
        setClickListener(holder.view, item);
        holder.binding.name.setText(item.getVodName());
        // TV 2.0：右上来源/备注隐藏（规格：片名边不加来源标签）。
        // β35 模块 A：左上不再显长集名——从集名解析集号（SxxExx 优先，再 EP／第／E）；
        // 写法与 mobile HistoryAdapter 同一条尺（各源集自己的 EpisodeNameUtil）。
        // β8 R1＋R2：左上字样＝详情页选集格同款 episodeLabel（角标与详情页同字样）；显隐只看文本空不空，
        // 解析不出集号也上屏（落回剥后原名），不再拿集号当闸门，仅 vodRemarks 为空才 GONE。
        String label = EpisodeNameUtil.episodeLabel(item.getVodRemarks());
        holder.binding.year.setText(label);
        // β8 裁2：显隐判据走 `trim().isEmpty()`（纯空白不留一个只有背景的空胶囊），文本仍是未 trim 原值⇒与详情页逐字一致。
        // 不用 String.isBlank()：那是 API 30＋，本包 minSdk 24、电视 Android 9／API 28，属 β27 同型的运行期 NoSuchMethodError 坑。
        holder.binding.year.setVisibility(label.trim().isEmpty() ? View.GONE : View.VISIBLE);
        holder.binding.site.setVisibility(View.GONE);
        holder.binding.remark.setVisibility(View.GONE);
        holder.binding.delete.setVisibility(!delete ? View.GONE : View.VISIBLE);
        // 继续观看进度条：海报与片名之间（position/duration）
        long position = item.getPosition();
        long duration = item.getDuration();
        boolean showProgress = position >= 0 && duration > 0;
        holder.binding.progress.setVisibility(showProgress ? View.VISIBLE : View.GONE);
        if (showProgress) holder.binding.progress.setProgress((int) (position * 100 / duration));
        ImgUtil.load(item.getVodName(), item.getVodPic(), holder.binding.image);
    }

    @Override
    public void onUnbindViewHolder(@NonNull Presenter.ViewHolder viewHolder) {
        ViewHolder holder = (ViewHolder) viewHolder;
        Glide.with(holder.binding.image).clear(holder.binding.image);
    }

    public static class ViewHolder extends Presenter.ViewHolder {

        private final AdapterVodBinding binding;

        public ViewHolder(@NonNull AdapterVodBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}