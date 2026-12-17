package com.firefly.tv.player.exo;

import android.os.StatFs;

import com.firefly.tv.setting.PreloadSetting;
import com.firefly.tv.utils.Task;
import com.github.catvod.utils.Path;

import java.io.File;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

public final class CacheMaintenance {

    public interface Listener {
        void onReady(long budgetBytes);

        void onDisabled();

        void onError(Class<?> errorType);
    }

    private static final long RESERVE_FLOOR = 512L * 1024L * 1024L;
    private static final long MIN_CACHE_BUDGET_BYTES = 128L * 1024L * 1024L;
    private static final CacheMaintenance INSTANCE = new CacheMaintenance();
    private static final Runnable NOOP = () -> {};

    private volatile androidx.media3.datasource.cache.Cache cache;
    private volatile long budgetBytes;
    private volatile long cacheBudgetBytes;
    private volatile boolean disabled;
    private volatile boolean failed;
    private volatile Class<?> errorType;
    private volatile boolean running;
    private final List<Registration> listeners = new ArrayList<>();

    private CacheMaintenance() {
    }

    public static CacheMaintenance get() {
        return INSTANCE;
    }

    public static void prepare(Listener listener) {
        if (listener == null) get().prepareInternal(null, false);
        else prepareOnce(listener);
    }

    public static Runnable prepareOnce(Listener listener) {
        return get().register(listener);
    }

    public static void converge() {
        get().prepareInternal(null, true);
    }

    public static androidx.media3.datasource.cache.Cache getCache() {
        return get().cache;
    }

    public static boolean isReady() {
        return get().cache != null;
    }

    public static boolean isUsable() {
        CacheMaintenance current = get();
        return current.cache != null && !current.disabled && !current.failed && current.budgetBytes >= MIN_CACHE_BUDGET_BYTES;
    }

    public static boolean isDisabled() {
        return get().disabled;
    }

    public static boolean isFailed() {
        return get().failed;
    }

    public static long getBudgetBytes() {
        return get().budgetBytes;
    }

    private synchronized Runnable register(Listener listener) {
        if (listener == null) return NOOP;
        if (isUsable()) {
            notifyReady(listener, budgetBytes);
            return NOOP;
        }
        if (disabled) {
            notifyDisabled(listener);
            return NOOP;
        }
        if (failed) {
            notifyError(listener, errorType);
            return NOOP;
        }
        Registration registration = new Registration(listener);
        listeners.add(registration);
        prepareInternal(null, false);
        return registration::cancel;
    }

    private synchronized void prepareInternal(Listener listener, boolean converge) {
        if (listener != null) {
            Registration registration = new Registration(listener);
            listeners.add(registration);
        }
        if (running || (!converge && cache != null)) return;
        running = true;
        Task.execute(() -> {
            try {
                File dir = Path.exoCache();
                StatFs stat = new StatFs(dir.getAbsolutePath());
                long available = Math.max(0, stat.getAvailableBlocksLong() * stat.getBlockSizeLong());
                long total = Math.max(0, stat.getBlockCountLong() * stat.getBlockSizeLong());
                long reserve = Math.max(total / 10, RESERVE_FLOOR);
                long usable = Math.max(0, available - reserve);
                long budget = Math.min(PreloadSetting.getSizeBytes(), usable);
                budgetBytes = budget;
                if (cache != null && cacheBudgetBytes != budget) {
                    cache.release();
                    cache = null;
                    cacheBudgetBytes = 0;
                }
                if (budget < MIN_CACHE_BUDGET_BYTES) {
                    disabled = true;
                    failed = false;
                    errorType = null;
                    notifyAllDisabled();
                    return;
                }
                disabled = false;
                failed = false;
                errorType = null;
                if (cache == null) {
                    cache = new androidx.media3.datasource.cache.SimpleCache(dir,
                            new androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor(budget),
                            new androidx.media3.database.StandaloneDatabaseProvider(com.firefly.tv.App.get()));
                    cacheBudgetBytes = budget;
                }
                notifyAllReady(budget);
            } catch (Throwable error) {
                disabled = false;
                failed = true;
                errorType = error.getClass();
                cache = null;
                notifyAllError(error.getClass());
            } finally {
                running = false;
            }
        });
    }

    private synchronized void unregister(Registration registration) {
        listeners.remove(registration);
    }

    private List<Listener> drainListeners() {
        List<Listener> result = new ArrayList<>();
        synchronized (this) {
            Iterator<Registration> iterator = listeners.iterator();
            while (iterator.hasNext()) {
                Registration registration = iterator.next();
                iterator.remove();
                if (!registration.cancelled.get()) result.add(registration.listener);
            }
        }
        return result;
    }

    private void notifyAllReady(long budgetBytes) {
        for (Listener listener : drainListeners()) notifyReady(listener, budgetBytes);
    }

    private void notifyAllDisabled() {
        for (Listener listener : drainListeners()) notifyDisabled(listener);
    }

    private void notifyAllError(Class<?> errorType) {
        for (Listener listener : drainListeners()) notifyError(listener, errorType);
    }

    private static void notifyReady(Listener listener, long budgetBytes) {
        if (listener == null) return;
        try {
            listener.onReady(budgetBytes);
        } catch (Throwable ignored) {
        }
    }

    private static void notifyDisabled(Listener listener) {
        if (listener == null) return;
        try {
            listener.onDisabled();
        } catch (Throwable ignored) {
        }
    }

    private static void notifyError(Listener listener, Class<?> errorType) {
        if (listener == null) return;
        try {
            listener.onError(errorType);
        } catch (Throwable ignored) {
        }
    }

    private static final class Registration {
        final Listener listener;
        final AtomicBoolean cancelled = new AtomicBoolean();

        Registration(Listener listener) {
            this.listener = listener;
        }

        void cancel() {
            cancelled.set(true);
            INSTANCE.unregister(this);
        }
    }
}
