package com.firefly.tv.utils;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;

import androidx.annotation.NonNull;

import com.firefly.tv.App;
import com.firefly.tv.BuildConfig;
import com.firefly.tv.setting.Setting;
import com.github.catvod.net.OkHttp;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.Response;

/**
 * 心跳上报：首个 Activity 前台且网络可用后触发，每个设备本地自然日最多成功一次。
 * 仅 HTTP 2xx 更新最后成功时间；失败按 5 秒、30 秒退避，当天总尝试不超过 3 次。
 * 日志只记录触发、结果、状态码、耗时与脱敏后的最后成功日期，不记录 URL 或设备标识。
 */
public class Report {

    private static final String TAG = "FireFlyReport";
    private static final String PING = "https://download.dovisliu.cn/firefly/ping";
    private static final Object LOCK = new Object();
    private static final ScheduledExecutorService WORKER = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "firefly-report");
        thread.setDaemon(true);
        return thread;
    });

    private static boolean hasForeground;
    private static boolean pending;
    private static boolean running;
    private static boolean networkCallbackRegistered;
    private static long retryNotBefore;
    private static String retryDate = "";
    private static ScheduledFuture<?> retryFuture;

    public static void onForeground() {
        synchronized (LOCK) {
            hasForeground = true;
        }
        WORKER.execute(() -> {
            ensureNetworkCallback();
            onTrigger("foreground");
        });
    }

    public static void onBackground() {
        synchronized (LOCK) {
            hasForeground = false;
        }
    }

    private static void ensureNetworkCallback() {
        synchronized (LOCK) {
            if (networkCallbackRegistered) return;
            networkCallbackRegistered = true;
        }
        Context context = App.get();
        if (context == null) {
            synchronized (LOCK) {
                networkCallbackRegistered = false;
            }
            log("network_register", false, 0, "skip", -1, 0, "no_context", "");
            return;
        }
        try {
            ConnectivityManager manager = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkRequest request = new NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build();
            manager.registerNetworkCallback(request, new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(@NonNull Network network) {
                    WORKER.execute(() -> onTrigger("network_available"));
                }
            });
        } catch (Exception error) {
            synchronized (LOCK) {
                networkCallbackRegistered = false;
            }
            log("network_register", false, 0, "failed", -1, 0,
                    "network_callback_register_failed", ReportPolicy.safeError(error));
        }
    }

    private static void onTrigger(String trigger) {
        String today = LocalDate.now(ZoneId.systemDefault()).toString();
        boolean retryTrigger = "retry".equals(trigger);
        boolean foreground;
        String scheduledRetryDate;
        synchronized (LOCK) {
            foreground = hasForeground;
            clearStaleRetryLocked(today);
            scheduledRetryDate = retryDate;
        }
        boolean backgroundRetry = retryTrigger && today.equals(scheduledRetryDate);
        if (!foreground && !backgroundRetry) {
            int attempts = ReportPolicy.attemptsForDate(Setting.getAttemptDate(), Setting.getAttemptCount(), today);
            log(trigger, pending, attempts, "skip", -1, 0, "no_activity", "");
            return;
        }
        boolean networkAvailable = isNetworkAvailable();
        boolean networkWait;
        ReportPolicy.Decision decision;
        synchronized (LOCK) {
            networkWait = pending || "network_available".equals(trigger);
            decision = ReportPolicy.decide(foreground || backgroundRetry, networkAvailable, today, lastSuccessDate(),
                    Setting.getAttemptDate(), Setting.getAttemptCount(), running,
                    System.currentTimeMillis(), retryNotBefore);
            if (decision.action() == ReportPolicy.Action.WAIT_NETWORK) pending = true;
            else if (decision.action() == ReportPolicy.Action.SKIP && "retry_wait".equals(decision.skipReason())) pending = true;
            else if (decision.action() == ReportPolicy.Action.SEND) pending = false;
        }
        int attempts = ReportPolicy.attemptsForDate(Setting.getAttemptDate(), Setting.getAttemptCount(), today);
        if (decision.action() == ReportPolicy.Action.SEND) {
            attempt(trigger, networkWait, attempts + 1);
            return;
        }
        String result = decision.action() == ReportPolicy.Action.WAIT_NETWORK ? "wait_network" : "skip";
        log(trigger, networkWait, attempts, result, -1, 0, decision.skipReason(), "");
    }

    private static void attempt(String trigger, boolean networkWait, int attempt) {
        String today = LocalDate.now(ZoneId.systemDefault()).toString();
        boolean networkAvailable = isNetworkAvailable();
        ReportPolicy.Decision decision;
        boolean backgroundRetry;
        synchronized (LOCK) {
            clearStaleRetryLocked(today);
            backgroundRetry = "retry".equals(trigger) && today.equals(retryDate);
            decision = ReportPolicy.decide(hasForeground || backgroundRetry, networkAvailable, today, lastSuccessDate(),
                    Setting.getAttemptDate(), Setting.getAttemptCount(), false,
                    System.currentTimeMillis(), retryNotBefore);
        }
        int currentAttempts = ReportPolicy.attemptsForDate(Setting.getAttemptDate(), Setting.getAttemptCount(), today);
        if (decision.action() != ReportPolicy.Action.SEND) {
            String result = decision.action() == ReportPolicy.Action.WAIT_NETWORK ? "wait_network" : "skip";
            log(trigger, networkWait, currentAttempts, result, -1, 0, decision.skipReason(), "");
            return;
        }
        attempt = currentAttempts + 1;
        synchronized (LOCK) {
            running = true;
            retryNotBefore = 0L;
            retryDate = "";
            retryFuture = null;
            Setting.putReportAttempt(today, attempt);
        }
        log(trigger, networkWait, attempt, "send", -1, 0, "", "");
        long started = SystemClock.elapsedRealtime();
        int httpCode = -1;
        String result = "failed";
        String errorName = "";
        Call call = null;
        try {
            String url = buildUrl();
            call = OkHttp.newCall(url);
            try (Response response = call.execute()) {
                httpCode = response.code();
                if (ReportPolicy.isSuccess(httpCode)) {
                    result = "success";
                } else {
                    result = "http_failure";
                }
            }
        } catch (Exception error) {
            errorName = ReportPolicy.safeError(error);
            if ((call != null && call.isCanceled()) || Thread.currentThread().isInterrupted()) {
                result = "cancelled";
            }
        } finally {
            synchronized (LOCK) {
                running = false;
                retryFuture = null;
            }
        }
        long durationMs = Math.max(0L, SystemClock.elapsedRealtime() - started);
        if ("success".equals(result)) {
            onSuccess(trigger, networkWait, attempt, httpCode, durationMs);
        } else {
            onFailure(trigger, networkWait, attempt, result, httpCode, durationMs, errorName);
        }
    }

    private static void onSuccess(String trigger, boolean networkWait, int attempt, int httpCode, long durationMs) {
        String successDate = LocalDate.now(ZoneId.systemDefault()).toString();
        synchronized (LOCK) {
            pending = false;
            retryNotBefore = 0L;
            retryDate = "";
            if (retryFuture != null) retryFuture.cancel(false);
            retryFuture = null;
            Setting.putReportSuccess(System.currentTimeMillis(), successDate);
        }
        log(trigger, networkWait, attempt, "success", httpCode, durationMs, "", "");
    }

    private static void onFailure(String trigger, boolean networkWait, int attempt, String result,
                                  int httpCode, long durationMs, String errorName) {
        long delay = ReportPolicy.retryDelayMs(attempt);
        synchronized (LOCK) {
            pending = false;
            if (delay > 0) {
                retryDate = LocalDate.now(ZoneId.systemDefault()).toString();
                retryNotBefore = System.currentTimeMillis() + delay;
                retryFuture = WORKER.schedule(() -> onTrigger("retry"), delay, TimeUnit.MILLISECONDS);
            } else {
                retryNotBefore = 0L;
                retryDate = "";
                retryFuture = null;
            }
        }
        log(trigger, networkWait, attempt, result, httpCode, durationMs, "", errorName);
    }

    private static void clearStaleRetryLocked(String today) {
        if (retryDate.isEmpty() || retryDate.equals(today)) return;
        if (retryFuture != null) retryFuture.cancel(false);
        retryFuture = null;
        retryNotBefore = 0L;
        retryDate = "";
    }

    private static boolean isNetworkAvailable() {
        try {
            Context context = App.get();
            ConnectivityManager manager = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            Network network = manager.getActiveNetwork();
            if (network == null) return false;
            NetworkCapabilities capabilities = manager.getNetworkCapabilities(network);
            return capabilities != null
                    && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    && (Build.VERSION.SDK_INT < 26
                    || capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED));
        } catch (Exception error) {
            log("network_check", false, 0, "failed", -1, 0,
                    "network_check_failed", ReportPolicy.safeError(error));
            return false;
        }
    }

    private static String lastSuccessDate() {
        String stored = Setting.getLastSuccessDate();
        if (!TextUtils.isEmpty(stored)) return stored;
        long lastPing = Setting.getLastPing();
        if (lastPing <= 0) return "";
        return Instant.ofEpochMilli(lastPing).atZone(ZoneId.systemDefault()).toLocalDate().toString();
    }

    private static String buildUrl() {
        String query = "uuid=" + getUuid()
                + "&aid=" + sha1(Util.getAndroidId())
                + "&model=" + Uri.encode(Util.getDeviceName())
                + "&ver=" + Uri.encode(BuildConfig.VERSION_NAME)
                + "&mode=" + ("leanback".equals(BuildConfig.FLAVOR_mode) ? "tv" : "phone");
        return PING + "?" + query;
    }

    private static String getUuid() {
        String uuid = Setting.getUuid();
        if (TextUtils.isEmpty(uuid)) {
            uuid = UUID.randomUUID().toString();
            Setting.putUuid(uuid);
        }
        return uuid;
    }

    private static String sha1(String text) {
        try {
            if (TextUtils.isEmpty(text) || "0000000000000000".equals(text)) return "";
            byte[] digest = MessageDigest.getInstance("SHA-1").digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) sb.append(String.format("%02x", b));
            return sb.substring(0, 16);
        } catch (Exception error) {
            log("identity_hash", false, 0, "failed", -1, 0,
                    "identity_hash_failed", ReportPolicy.safeError(error));
            return "";
        }
    }

    private static void log(String trigger, boolean networkWait, int attempt, String result, int httpCode,
                            long durationMs, String skipReason, String errorName) {
        String successDate = lastSuccessDate();
        Log.d(TAG, "stage=report trigger=" + trigger
                + " networkWait=" + networkWait
                + " attempt=" + attempt
                + " result=" + result
                + " httpCode=" + httpCode
                + " durationMs=" + durationMs
                + " skipReason=" + skipReason
                + " lastSuccessDate=" + (TextUtils.isEmpty(successDate) ? "none" : successDate)
                + (TextUtils.isEmpty(errorName) ? "" : " error=" + errorName));
    }
}
