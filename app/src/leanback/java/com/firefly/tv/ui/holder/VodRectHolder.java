package com.firefly.tv.ui.holder;

import androidx.annotation.NonNull;

import com.bumptech.glide.Glide;
import com.firefly.tv.bean.Vod;
import com.firefly.tv.utils.BackdropDiscovery;
import com.firefly.tv.databinding.AdapterVodRectBinding;
import com.firefly.tv.ui.base.BaseVodHolder;
import com.firefly.tv.ui.presenter.VodPresenter;
import com.firefly.tv.utils.ImgUtil;

public class VodRectHolder extends BaseVodHolder {

    private final VodPresenter.OnClickListener listener;
    private final AdapterVodRectBinding binding;

    public VodRectHolder(@NonNull AdapterVodRectBinding binding, VodPresenter.OnClickListener listener) {
        super(binding.getRoot());
        this.binding = binding;
        this.listener = listener;
    }

    public VodRectHolder size(int[] size) {
        binding.image.getLayoutParams().height = size[1];
        binding.getRoot().getLayoutParams().width = size[0];
        return this;
    }

    @Override
    public void initView(Vod item) {
        binding.name.setText(item.getName());
        // R89（β24·R10）：右上唯一评分角标（remark 节点承载）＝四级回退 豆瓣→TMDB→源侧→"0"，
        // 无评分固定显示 0 **不隐藏**（原右上更新备注/分辨率标签按规格一律替换＝随改版修订非放宽）；
        // 左上年份角标取消（规格：其他左上角标全部取消）；site 源名沿保隐藏。
        binding.remark.setText(BackdropDiscovery.scoreText(item.getName(), item.getDoubanScore()));
        binding.remark.setTag(com.firefly.tv.R.id.rating_watch_name, item.getName());   // R93（手测⑦）：评分就地刷新角标
        binding.site.setVisibility(android.view.View.GONE);
        binding.year.setVisibility(android.view.View.GONE);
        binding.name.setVisibility(item.getNameVisible());
        binding.remark.setVisibility(android.view.View.VISIBLE);
        binding.getRoot().setOnClickListener(v -> listener.onItemClick(item));
        binding.getRoot().setOnLongClickListener(v -> listener.onLongClick(item));
        ImgUtil.load(item.getName(), item.getPic(), binding.image);
    }

    @Override
    public void unbind() {
        Glide.with(binding.image).clear(binding.image);
    }
}
