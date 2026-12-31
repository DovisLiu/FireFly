package com.firefly.tv.ui.custom;

import android.content.Context;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.RelativeLayout;

import com.firefly.tv.databinding.ViewEmptyBinding;
import com.firefly.tv.databinding.ViewProgressBinding;

import java.util.ArrayList;
import java.util.List;

public class ProgressLayout extends RelativeLayout {

    private static final String TAG_PROGRESS = "ProgressLayout.TAG_PROGRESS";

    public enum State {
        CONTENT, PROGRESS, EMPTY
    }

    private List<View> mContentViews;
    private View mProgressView;
    private View mEmptyView;
    // R97（手测④）：起播早期背景层——同 TAG_PROGRESS 哨兵**不入 mContentViews**＝PROGRESS/EMPTY
    // 态不被 hideView 收走（等待页＝横版背景＋转圈，不黑屏），CONTENT 后由视频面自然覆盖。
    private View mEarlyBackdrop;
    private State mState;

    public ProgressLayout(Context context) {
        super(context);
    }

    public ProgressLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public ProgressLayout(Context context, AttributeSet attrs, int defStyle) {
        super(context, attrs, defStyle);
        init();
    }

    private void init() {
        mState = State.CONTENT;
        mContentViews = new ArrayList<>();
        initView();
    }

    private void initView() {
        mEmptyView = ViewEmptyBinding.inflate(LayoutInflater.from(getContext())).getRoot();
        mEmptyView.setTag(TAG_PROGRESS);
        mEmptyView.setVisibility(GONE);
        // R105（round105-C11）：等待层开 protected 钩子——TV 端子类注入品牌动画视图，
        // 默认仍为 view_progress 圆转圈＝mobile 行为零变化。
        mProgressView = onCreateWaitView();
        mProgressView.setTag(TAG_PROGRESS);
        mProgressView.setVisibility(GONE);
        LayoutParams params = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.addRule(CENTER_IN_PARENT);
        addView(mProgressView, params);
        addView(mEmptyView, params);
    }

    @Override
    public void addView(View child, int index, ViewGroup.LayoutParams params) {
        super.addView(child, index, params);
        if (child.getTag() == null || !child.getTag().equals(TAG_PROGRESS)) {
            mContentViews.add(child);
        }
    }

    /**
     * R97（手测④）：把早期背景挂到**整页最底层**（index 0）。打 TAG_PROGRESS 哨兵＝addView 覆写
     * 不收进 mContentViews＝三态切换不隐藏它；重复调用幂等（第二次起返回既有层，不换挂）。
     */
    public View attachEarlyBackdrop(View backdrop) {
        if (mEarlyBackdrop != null) return mEarlyBackdrop;
        backdrop.setTag(TAG_PROGRESS);
        backdrop.setFocusable(false);
        addView(backdrop, 0, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        mEarlyBackdrop = backdrop;
        return backdrop;
    }

    /** R105（C11）：等待层工厂钩子（子类可替换整页等待视觉；勿依赖子类字段）。 */
    protected View onCreateWaitView() {
        return ViewProgressBinding.inflate(LayoutInflater.from(getContext())).getRoot();
    }

    /** R105（C11）：等待层只读取（子类形态切换用）。 */
    public View getWaitView() {
        return mProgressView;
    }

    public void showProgress() {
        switchState(State.PROGRESS);
    }

    public void showEmpty() {
        switchState(State.EMPTY);
    }

    public void showContent() {
        switchState(State.CONTENT);
    }

    public void showContent(boolean flag, int size) {
        if (flag && size == 0) showEmpty();
        else showContent();
    }

    public boolean isProgress() {
        return mState == State.PROGRESS;
    }

    public boolean isContent() {
        return mState == State.CONTENT;
    }

    public boolean isEmpty() {
        return mState == State.EMPTY;
    }

    public void switchState(State state) {
        if (mState == state) return;
        mState = state;
        switch (state) {
            case CONTENT:
                mEmptyView.setVisibility(GONE);
                mProgressView.setVisibility(GONE);
                setContentVisibility(true);
                break;
            case PROGRESS:
                mEmptyView.setVisibility(GONE);
                mProgressView.setVisibility(VISIBLE);
                setContentVisibility(false);
                break;
            case EMPTY:
                mEmptyView.setVisibility(VISIBLE);
                mProgressView.setVisibility(GONE);
                setContentVisibility(false);
                break;
        }
    }

    private void setContentVisibility(boolean visible) {
        for (View view : mContentViews) {
            if (visible) showView(view);
            else hideView(view);
        }
    }

    private void showView(View view) {
        view.setAlpha(0f);
        view.setVisibility(VISIBLE);
        view.animate().alpha(1f).setDuration(100);
    }

    private void hideView(View view) {
        view.setVisibility(INVISIBLE);
    }
}
