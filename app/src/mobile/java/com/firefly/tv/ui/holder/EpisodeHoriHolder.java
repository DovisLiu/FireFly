package com.firefly.tv.ui.holder;

import androidx.annotation.NonNull;

import com.firefly.tv.bean.Episode;
import com.firefly.tv.databinding.AdapterEpisodeHoriBinding;
import com.firefly.tv.ui.adapter.EpisodeAdapter;
import com.firefly.tv.ui.base.BaseEpisodeHolder;
import com.firefly.tv.utils.EpisodeNameUtil;
import com.firefly.tv.utils.ResUtil;

public class EpisodeHoriHolder extends BaseEpisodeHolder {

    private final EpisodeAdapter.OnClickListener listener;
    private final AdapterEpisodeHoriBinding binding;
    private final int maxWidth;

    public EpisodeHoriHolder(@NonNull AdapterEpisodeHoriBinding binding, EpisodeAdapter.OnClickListener listener) {
        super(binding.getRoot());
        this.binding = binding;
        this.listener = listener;
        this.maxWidth = ResUtil.getScreenWidth() - ResUtil.dp2px(32);
    }

    @Override
    public void initView(Episode item) {
        binding.text.setMaxWidth(maxWidth);
        binding.text.setSelected(item.isSelected());
        // β35 模块 B：改走 util 的完整四步（SxxExx 优先⇒第N集），与宫格卡同一把尺；剥完为空回落原名（绝不显示空卡）
        String label = EpisodeNameUtil.episodeLabel(item.getDesc().concat(item.getName()));
        binding.text.setText(label.isEmpty() ? item.getName() : label);
        binding.text.setOnClickListener(v -> listener.onItemClick(item));
    }
}
