package com.firefly.tv.ui.presenter;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.leanback.widget.Presenter;

import com.firefly.tv.Product;
import com.firefly.tv.R;
import com.firefly.tv.bean.Style;
import com.firefly.tv.bean.Vod;
import com.firefly.tv.databinding.AdapterVodListBinding;
import com.firefly.tv.databinding.AdapterVodOvalBinding;
import com.firefly.tv.databinding.AdapterVodRectBinding;
import com.firefly.tv.ui.base.BaseVodHolder;
import com.firefly.tv.ui.base.VodTag;
import com.firefly.tv.ui.base.ViewType;
import com.firefly.tv.ui.holder.VodListHolder;
import com.firefly.tv.ui.holder.VodOvalHolder;
import com.firefly.tv.ui.holder.VodRectHolder;

public class VodPresenter extends Presenter {

    private final OnClickListener listener;
    private final Style style;
    private final int[] size;

    public VodPresenter(OnClickListener listener) {
        this(listener, Style.rect(), null);
    }

    public VodPresenter(OnClickListener listener, Style style) {
        this(listener, style, null);
    }

    /** R62（v10②）：sizeOverride＝首页轮播开启时的有效小档（7 列 233×310px）；null＝按 PlayerSetting 现值。 */
    public VodPresenter(OnClickListener listener, Style style, int[] sizeOverride) {
        this.listener = listener;
        this.style = style;
        this.size = sizeOverride != null ? sizeOverride : Product.getSpec(style);
    }

    public interface OnClickListener {

        void onItemClick(Vod item);

        boolean onLongClick(Vod item);
    }

    @NonNull
    @Override
    public Presenter.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent) {
        return switch (style.getViewType()) {
            case ViewType.LIST -> new VodListHolder(AdapterVodListBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false), listener);
            case ViewType.OVAL -> new VodOvalHolder(AdapterVodOvalBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false), listener).size(size);
            default -> new VodRectHolder(AdapterVodRectBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false), listener).size(size);
        };
    }

    @Override
    public void onBindViewHolder(@NonNull Presenter.ViewHolder viewHolder, Object object) {
        ((BaseVodHolder) viewHolder).initView((Vod) object);
        // R114（round114-项④）：卡根 keyed tag＝每次 bind 覆盖（防复用脏 tag）；
        // 返回首页焦点恢复按父链 tag 采集/身份匹配（不再依赖容器类型判断）。
        viewHolder.view.setTag(R.id.tag_vod, VodTag.of(object));
    }

    @Override
    public void onUnbindViewHolder(@NonNull Presenter.ViewHolder viewHolder) {
        viewHolder.view.setTag(R.id.tag_vod, null);   // R114：回收即清身份 tag
        ((BaseVodHolder) viewHolder).resetSel();   // R78（§9）：回收即复位放大/加粗（unbind 前先归零，防带态复用）
        ((BaseVodHolder) viewHolder).unbind();
    }
}