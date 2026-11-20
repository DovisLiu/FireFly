package com.firefly.tv.ui.holder;

import androidx.annotation.NonNull;

import com.firefly.tv.bean.Episode;
import com.firefly.tv.databinding.AdapterEpisodeGridBinding;
import com.firefly.tv.ui.adapter.EpisodeAdapter;
import com.firefly.tv.ui.base.BaseEpisodeHolder;
import com.firefly.tv.utils.EpisodeNameUtil;

public class EpisodeGridHolder extends BaseEpisodeHolder {

    private final EpisodeAdapter.OnClickListener listener;
    private final AdapterEpisodeGridBinding binding;

    public EpisodeGridHolder(@NonNull AdapterEpisodeGridBinding binding, EpisodeAdapter.OnClickListener listener) {
        super(binding.getRoot());
        this.binding = binding;
        this.listener = listener;
    }

    @Override
    public void initView(Episode item) {
        binding.text.setSelected(item.isSelected());
        binding.text.setText(EpisodeNameUtil.episodeLabel(item.getName()));
        binding.text.setOnClickListener(v -> listener.onItemClick(item));
    }
}
