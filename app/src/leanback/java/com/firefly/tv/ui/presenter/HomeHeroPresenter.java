package com.firefly.tv.ui.presenter;

import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.leanback.widget.Presenter;

import com.firefly.tv.ui.custom.HomeHero;
import com.firefly.tv.ui.custom.HomeHeroView;

/**
 * R47（TV 3.0.0-beta5）：首页轮播行 Presenter——item＝{@link HomeHero}（唯一实例，挂适配器 index 0），
 * 视图＝{@link HomeHeroView}（自持轮播状态机与 5s/12s/800ms 钟，构造期自行展开 adapter_home_hero）。
 * R62（3.0.0-beta12，v10）：版式改大横海报＋主题蒙版＋左侧文案＋底部小海报行；本类只做装配与回调接线，
 * 不在此发起任何网络（图源链全部在 HomeHeroView 内，缓存优先）。
 */
public class HomeHeroPresenter extends Presenter {

    public interface OnClickListener {
        /** 小海报短按（非删除态）：进详情（复用 History/Keep 卡片点击语义到 DetailActivity）。 */
        void onHeroOpen(HomeHero.Item item);

        /** R62 补充令：删除态短按＝删该条历史/收藏记录（无确认弹窗，沿用行侧 delete 落库口径）。 */
        void onHeroDelete(HomeHero.Item item);
    }

    private final OnClickListener mListener;

    public HomeHeroPresenter(OnClickListener listener) {
        mListener = listener;
    }

    @NonNull
    @Override
    public Presenter.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent) {
        return new ViewHolder(new HomeHeroView(parent.getContext()));
    }

    @Override
    public void onBindViewHolder(@NonNull Presenter.ViewHolder viewHolder, Object object) {
        if (object instanceof HomeHero) ((HomeHeroView) viewHolder.view).bind((HomeHero) object, mListener);
    }

    @Override
    public void onUnbindViewHolder(@NonNull Presenter.ViewHolder viewHolder) {
        ((HomeHeroView) viewHolder.view).unbind();
    }

    public static class ViewHolder extends Presenter.ViewHolder {

        public ViewHolder(@NonNull HomeHeroView view) {
            super(view);
        }
    }
}
