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
import com.firefly.tv.ui.base.BaseVodHolder;
import com.firefly.tv.utils.BackdropDiscovery;
import com.firefly.tv.utils.EpisodeNameUtil;
import com.firefly.tv.utils.ImgUtil;
import com.firefly.tv.utils.ResUtil;

public class HistoryPresenter extends Presenter {

    private final OnClickListener listener;
    // R130（round130-项①）：窄列强制档＝7 时历史竖卡与推荐容器（HomeActivity.addGrid heroEnabled 分支
    // ＝space dp48＋dp16×6、7 列 233×310 口径）同尺；0＝按 PlayerSetting 用户档位（轮播=关/横版=off 路）。
    // 旧默认/用户档非小⇒列少卡大＝首页焦点 DOWN 移不进历史竖海报区（A 已核根因）。
    private final int forcedColumn;
    private int width, height;
    private boolean delete;

    public HistoryPresenter(OnClickListener listener, int forcedColumn) {
        this.listener = listener;
        this.forcedColumn = forcedColumn;
        setLayoutSize();
    }

    public interface OnClickListener {

        void onItemClick(History item);

        void onItemDelete(History item);

        boolean onLongClick();
    }

    private void setLayoutSize() {
        int column = forcedColumn > 0 ? forcedColumn : Product.getColumn();
        int space = ResUtil.dp2px(48) + ResUtil.dp2px(16 * (column - 1));
        int base = ResUtil.getScreenWidth() - space;
        width = base / column;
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
        // R78（§9）：历史卡与推荐卡统一选中态＝底缘 pivot 1.10×＋片名加粗（共用 BaseVodHolder.applySel 单点尺）
        holder.view.setOnFocusChangeListener((v, hasFocus) -> BaseVodHolder.applySel(v, hasFocus));
        holder.binding.getRoot().getLayoutParams().width = width;
        holder.binding.image.getLayoutParams().height = height;
        return holder;
    }

    @Override
    public void onBindViewHolder(@NonNull Presenter.ViewHolder viewHolder, Object object) {
        History item = (History) object;
        // R114（round114-项④）：历史卡根 keyed tag（同 VodPresenter 口径＝bind 覆盖防脏）。
        viewHolder.view.setTag(com.firefly.tv.R.id.tag_vod, com.firefly.tv.ui.base.VodTag.of(item));
        boolean same = item.getVodName().equals(item.getVodRemarks());
        ViewHolder holder = (ViewHolder) viewHolder;
        setClickListener(holder.view, item);
        holder.binding.name.setText(item.getVodName());
        // TV 2.0：右上来源/备注隐藏（规格：片名边不加来源标签）。
        // β35 模块 A：左上不再显长集名——从集名解析集号（SxxExx 优先，再 EP／第／E）；
        // 写法与 mobile HistoryAdapter 同一条尺（各源集自己的 EpisodeNameUtil）。
        // β8 R1＋R2：左上字样＝详情页选集格同款 episodeLabel（角标与详情页同字样）；显隐只看文本空不空，
        // 解析不出集号也上屏（落回剥后原名），不再拿集号当闸门，仅 vodRemarks 为空才 GONE。
        // R89（β24·R10）：左上＝仅历史剧集「第z集」（z＝Remarks 解析集号，解析不到/电影→GONE，
        // 规格＝其他左上角标取消＝旧集名/更新备注字样随改版退役非放宽）；右上＝唯一评分角标
        // （site 节点，历史无源侧评分列＝传 0 走豆瓣→TMDB→0 三级）。
        int z = com.firefly.tv.bean.EpisodeOrder.parseNumber(item.getVodRemarks());
        String label = z > 0 ? holder.view.getContext().getString(com.firefly.tv.R.string.meta_now_ep, z) : "";
        holder.binding.year.setText(label);
        // β8 裁2：显隐判据走 `trim().isEmpty()`（纯空白不留一个只有背景的空胶囊），文本仍是未 trim 原值⇒与详情页逐字一致。
        // 不用 String.isBlank()：那是 API 30＋，本包 minSdk 24、电视 Android 9／API 28，属 β27 同型的运行期 NoSuchMethodError 坑。
        holder.binding.year.setVisibility(label.trim().isEmpty() ? View.GONE : View.VISIBLE);
        holder.binding.site.setText(BackdropDiscovery.scoreText(item.getVodName(), 0d));
        holder.binding.site.setTag(com.firefly.tv.R.id.rating_watch_name, item.getVodName());   // R93（手测⑦）
        holder.binding.site.setVisibility(View.VISIBLE);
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
        BaseVodHolder.applySel(holder.view, false);   // R78（§9）：回收即复位放大/加粗＝防带态复用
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