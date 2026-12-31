package com.firefly.tv.ui.custom;

import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import com.firefly.tv.R;
import com.firefly.tv.utils.BackdropDiscovery;
import com.firefly.tv.setting.Setting;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * R93（手测⑦·刘先生确认方案 A）：评分预刷新＝**可见优先＋滚动停顿补查＋到达就地刷新**。
 * 页面 attach 后：滚动停止 {@value #DWELL_MS}ms ⇒ 扫描当前可见屏＋焦点卡中评分角标（绑定时
 * tag 片名）的缓存缺失项，逐名片去重补查豆瓣评分（EXECUTOR_RATING 单线程）与 TMDB meta 评分
 * （EXECUTOR_META 单线程——总并发 ≤2、尊重连接退避/熔断、off 不发外网、超时不写负缓存，
 * 全部沿库侧既有纪律）；结果写现有缓存后**只在主线程对仍挂着该片名的可见角标 setText**——
 * 不 notifyDataSetChanged、不重绑海报；隐藏/回收节点自然不在扫描树＝自动解绑。
 * asked 闸＝进程级 LRU（同片每进程一轮），防重复外网。账走库侧（doubanRating/meta 既有行）。
 */
public final class RatingWatch {

    private static final long DWELL_MS = 450L;
    private static final int ASKED_MAX = 400;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final List<WeakReference<RecyclerView>> WATCHED = new ArrayList<>();
    private static final Map<String, Boolean> ASKED =
            new LinkedHashMap<String, Boolean>(64, 0.75f, false) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
                    return size() > ASKED_MAX;
                }
            };

    private RatingWatch() {
    }

    /** 挂载（幂等）：IDLE→停顿扫描＋首帧一轮扫描。 */
    public static void attach(RecyclerView rv) {
        if (rv == null) return;
        synchronized (WATCHED) {
            for (Iterator<WeakReference<RecyclerView>> it = WATCHED.iterator(); it.hasNext(); ) {
                RecyclerView g = it.next().get();
                if (g == null) it.remove();
                else if (g == rv) return;
            }
            WATCHED.add(new WeakReference<>(rv));
        }
        rv.addOnScrollListener(new RecyclerView.OnScrollListener() {
            private final Runnable scan = () -> scanVisible(rv);

            @Override
            public void onScrollStateChanged(RecyclerView r, int newState) {
                r.removeCallbacks(scan);
                if (newState == RecyclerView.SCROLL_STATE_IDLE) r.postDelayed(scan, DWELL_MS);
            }
        });
        rv.postDelayed(() -> scanVisible(rv), DWELL_MS);
    }

    /** 停顿扫描：缺失补查＋顺带把已回写缓存灌上屏（迟到写未上屏的兜底＝幂等 setText）。 */
    public static void scanVisible(RecyclerView rv) {
        if (rv == null || rv.getScrollState() != RecyclerView.SCROLL_STATE_IDLE) return;
        if (BackdropDiscovery.MODE_OFF.equals(Setting.getBackdropMode())) return;
        List<View> badges = new ArrayList<>();
        collect(rv, badges);
        for (View badge : badges) ensure(badge);
        refresh(rv);
    }

    private static void collect(ViewGroup v, List<View> out) {
        for (int i = 0; i < v.getChildCount(); i++) {
            View c = v.getChildAt(i);
            if (c.getTag(R.id.rating_watch_name) != null) out.add(c);
            else if (c instanceof ViewGroup) collect((ViewGroup) c, out);
        }
    }

    private static void ensure(View badge) {
        Object t = badge.getTag(R.id.rating_watch_name);
        final String name = t == null ? "" : t.toString();
        if (name.isEmpty() || BackdropDiscovery.hasRating(name)) return;
        synchronized (ASKED) {
            if (ASKED.containsKey(name)) return;
            ASKED.put(name, Boolean.TRUE);
        }
        BackdropDiscovery.fetchDoubanRating(name, "", rt -> {
            if (rt > 0) BackdropDiscovery.putDoubanRating(name, "", rt);   // 迟到也写（同纪律）
            MAIN.post(RatingWatch::refreshAll);
        });
        BackdropDiscovery.fetchMeta(name, "", 0, "", (meta, id, type, poster, state) ->
                MAIN.post(RatingWatch::refreshAll));
    }

    private static void refreshAll() {
        List<RecyclerView> live = new ArrayList<>();
        synchronized (WATCHED) {
            for (Iterator<WeakReference<RecyclerView>> it = WATCHED.iterator(); it.hasNext(); ) {
                RecyclerView rv = it.next().get();
                if (rv == null) it.remove();
                else live.add(rv);
            }
        }
        for (RecyclerView rv : live) refresh(rv);
    }

    /** 定向刷新：仅对仍挂着该片名的在屏角标 setText（值同不重发＝无闪动）。 */
    private static void refresh(RecyclerView rv) {
        List<View> badges = new ArrayList<>();
        collect(rv, badges);
        for (View badge : badges) {
            Object t = badge.getTag(R.id.rating_watch_name);
            if (t == null || !(badge instanceof TextView)) continue;
            String text = BackdropDiscovery.scoreText(t.toString(), 0d);
            if (!text.equals(((TextView) badge).getText().toString())) ((TextView) badge).setText(text);
        }
    }
}
