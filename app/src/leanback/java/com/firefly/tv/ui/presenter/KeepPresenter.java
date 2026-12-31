package com.firefly.tv.ui.presenter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.leanback.widget.Presenter;

import com.bumptech.glide.Glide;
import com.firefly.tv.Product;
import com.firefly.tv.bean.Keep;
import com.firefly.tv.databinding.AdapterVodRectBinding;
import com.firefly.tv.utils.BackdropDiscovery;
import com.firefly.tv.utils.EpisodeNameUtil;
import com.firefly.tv.utils.ImgUtil;
import com.firefly.tv.utils.ResUtil;

/**
 * TV 2.0 首页「我的收藏」行（竖版海报卡）。
 * Keep 无更新数/评分数据源，按 v1.9 方案如实降级：不带角标。
 */
public class KeepPresenter extends Presenter {

    private final OnClickListener listener;
    private int width, height;
    // T-303（A 派单：照抄历史链、不写第二套）：删除态标志位与 HistoryPresenter:21 同构——
    // 按 Presenter 实例存，不按行、不按页面全局。
    private boolean delete;

    public interface OnClickListener {

        void onItemClick(Keep item);

        // T-303：删除态下 OK 的分流与长按。**签名带 item** 是有意的——
        // HistoryPresenter.OnClickListener#onLongClick() 是无参的，两者在 HomeActivity 里构成合法重载；
        // 若这里也用无参签名，两个接口的同名同签名方法会被同一实现同时满足 ⇒ 收藏长按会误进历史删除态。
        void onItemDelete(Keep item);

        boolean onLongClick(Keep item);
    }

    /** T-303：与 HistoryPresenter:44-50 同一份语义。 */
    public boolean isDelete() {
        return delete;
    }

    public void setDelete(boolean delete) {
        this.delete = delete;
    }

    /** T-303：照 HistoryPresenter:52-58 逐句同构（长按进删除态；删除态下 OK＝删除，否则＝进详情）。 */
    private void setClickListener(View root, Keep item) {
        root.setOnLongClickListener(view -> listener.onLongClick(item));
        root.setOnClickListener(view -> {
            if (isDelete()) listener.onItemDelete(item);
            else listener.onItemClick(item);
        });
    }

    public KeepPresenter(OnClickListener listener) {
        this.listener = listener;
        int space = ResUtil.dp2px(48) + ResUtil.dp2px(16 * (Product.getColumn() - 1));
        int base = ResUtil.getScreenWidth() - space;
        width = base / Product.getColumn();
        height = (int) (width / 0.75f);
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent) {
        ViewHolder holder = new ViewHolder(AdapterVodRectBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        holder.binding.getRoot().getLayoutParams().width = width;
        holder.binding.image.getLayoutParams().height = height;
        return holder;
    }

    @Override
    public void onBindViewHolder(@NonNull Presenter.ViewHolder viewHolder, Object object) {
        Keep item = (Keep) object;
        // R114（round114-项④）：收藏卡根 keyed tag（同 VodPresenter 口径＝bind 覆盖防脏）。
        viewHolder.view.setTag(com.firefly.tv.R.id.tag_vod, com.firefly.tv.ui.base.VodTag.of(item));
        ViewHolder holder = (ViewHolder) viewHolder;
        setClickListener(holder.view, item);
        holder.binding.name.setText(item.getVodName());
        // β83 第6条（Q3 甲）：收藏行左上角标，与 HistoryPresenter 同一节点（year 位）；源名不进卡面。
        // β35 模块 A：左上优先显新列 vodShowRemarks 原文（与网格卡同文本口径）；老记录该列空 ⇒ 回落旧列取值。
        // 写法与 mobile KeepAdapter 同一条尺。
        String show = item.getVodShowRemarks();
        // β8 R1＋R2＋R3（乙案）：vodShowRemarks 非空→显原文（不清洗不截断，与 β35 现状逐字一致）；
        // 该列空→回落详情页选集格同款 episodeLabel（角标与详情页同字样，无集号也上屏）；再为空才 GONE。
        String label = show == null || show.isEmpty() ? EpisodeNameUtil.episodeLabel(item.getVodRemarks()) : show;
        // R89（β24·R10）：收藏非历史容器＝左上角标一律取消（label 仅保留解析不占位）；
        // 右上＝唯一评分角标（site 节点；Keep 无源侧评分列＝0 起跳豆瓣→TMDB→0）。
        holder.binding.year.setText("");
        // β8 裁2：显隐判据走 `trim().isEmpty()`（任一档取到的文本若是纯空白就不留空胶囊），setText 仍是未 trim 原值⇒与详情页逐字一致。
        // 不用 String.isBlank()：那是 API 30＋，本包 minSdk 24、电视 Android 9／API 28，属 β27 同型的运行期 NoSuchMethodError 坑。
        holder.binding.year.setVisibility(View.GONE);
        holder.binding.site.setVisibility(View.GONE);
        // R89（β24·R10）：右上唯一评分角标＝remark 节点（与 VodRectHolder 同单源同节点）；无评分显 0 不隐藏。
        holder.binding.remark.setText(BackdropDiscovery.scoreText(item.getVodName(), 0d));
        holder.binding.remark.setTag(com.firefly.tv.R.id.rating_watch_name, item.getVodName());   // R93（手测⑦）
        holder.binding.remark.setVisibility(View.VISIBLE);
        // T-303：删除态遮罩的可见性重绑与 HistoryPresenter:81 同一写法（同一视觉＝同一节点语义）。
        holder.binding.delete.setVisibility(!delete ? View.GONE : View.VISIBLE);
        ImgUtil.load(item.getVodName(), item.getVodPic(), holder.binding.image);
    }

    @Override
    public void onUnbindViewHolder(@NonNull Presenter.ViewHolder viewHolder) {
        ViewHolder holder = (ViewHolder) viewHolder;
        Glide.with(holder.binding.image).clear(holder.binding.image);
    }

    public static class ViewHolder extends Presenter.ViewHolder {

        private final AdapterVodRectBinding binding;

        public ViewHolder(@NonNull AdapterVodRectBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
