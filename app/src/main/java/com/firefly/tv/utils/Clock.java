package com.firefly.tv.utils;

import android.view.View;
import android.widget.TextView;

import com.firefly.tv.App;
import com.firefly.tv.setting.Setting;

import java.lang.ref.WeakReference;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Timer;
import java.util.TimerTask;

public class Clock {

    // R72（手测⑨-2）：全站时钟视图弱引用注册表——创建即按设置定显隐；开关点选后 applyVisible 复判
    // 已在世页面（INVISIBLE＝占位保留布局不塌）。默认开＝mobile 零行为变化。
    private static final List<WeakReference<TextView>> VIEWS = new ArrayList<>();

    private DateTimeFormatter format;
    private Callback callback;
    private TextView view;
    private Timer timer;

    public static Clock create() {
        return new Clock();
    }

    public static Clock create(TextView view) {
        return new Clock().view(view).format("HH:mm:ss");
    }

    public Clock() {
    }

    public Clock view(TextView view) {
        this.view = view;
        if (view != null) {
            synchronized (VIEWS) {
                VIEWS.add(new WeakReference<>(view));
            }
            view.setVisibility(Setting.isClockVisible() ? View.VISIBLE : View.INVISIBLE);   // R72
        }
        return this;
    }

    /** R72（手测⑨-2）：设置变更后全站复判已注册时钟显隐（即时生效不需重启；死引用顺手清理）。 */
    public static void applyVisible() {
        boolean visible = Setting.isClockVisible();
        synchronized (VIEWS) {
            for (Iterator<WeakReference<TextView>> it = VIEWS.iterator(); it.hasNext(); ) {
                TextView v = it.next().get();
                if (v == null) {
                    it.remove();
                    continue;
                }
                v.setVisibility(visible ? View.VISIBLE : View.INVISIBLE);
            }
        }
    }

    public Clock format(String format) {
        this.format = DateTimeFormatter.ofPattern(format, Locale.getDefault());
        return this;
    }

    public void setCallback(Callback callback) {
        this.callback = callback;
    }

    public void start() {
        timer = new Timer();
        timer.schedule(new TimerTask() {
            @Override
            public void run() {
                App.post(() -> doJob());
            }
        }, 0, 1000);
    }

    private void doJob() {
        try {
            long time = System.currentTimeMillis();
            if (callback != null) callback.onTimeChanged(time);
            if (view != null) view.setText(format.format(LocalDateTime.now()));
        } catch (Exception ignored) {
        }
    }

    public Clock stop() {
        if (timer != null) timer.cancel();
        return this;
    }

    public void release() {
        if (timer != null) timer.cancel();
        if (callback != null) callback = null;
    }

    public interface Callback {

        void onTimeChanged(long time);
    }
}
