package com.firefly.tv.utils;

public final class ReportPolicy {

    public static final int MAX_ATTEMPTS = 3;
    public static final long RETRY_FIRST_MS = 5_000L;
    public static final long RETRY_SECOND_MS = 30_000L;

    public enum Action {
        SEND,
        WAIT_NETWORK,
        SKIP
    }

    public record Decision(Action action, String skipReason) {
    }

    private ReportPolicy() {
    }

    public static int attemptsForDate(String attemptDate, int attemptCount, String today) {
        return today.equals(attemptDate) ? Math.max(0, attemptCount) : 0;
    }

    public static Decision decide(boolean hasForeground, boolean networkAvailable, String today,
                                  String lastSuccessDate, String attemptDate, int attemptCount, boolean running,
                                  long now, long retryNotBefore) {
        if (!hasForeground) return new Decision(Action.SKIP, "no_activity");
        if (today.equals(lastSuccessDate)) return new Decision(Action.SKIP, "already_reported_today");
        int attempts = attemptsForDate(attemptDate, attemptCount, today);
        if (running) return new Decision(Action.SKIP, "in_progress");
        if (attempts >= MAX_ATTEMPTS) return new Decision(Action.SKIP, "attempt_limit");
        if (!networkAvailable) return new Decision(Action.WAIT_NETWORK, "network_unavailable");
        if (retryNotBefore > now) return new Decision(Action.SKIP, "retry_wait");
        return new Decision(Action.SEND, "");
    }

    public static long retryDelayMs(int failedAttempt) {
        if (failedAttempt <= 1) return RETRY_FIRST_MS;
        if (failedAttempt == 2) return RETRY_SECOND_MS;
        return 0L;
    }

    public static boolean isSuccess(int httpCode) {
        return httpCode >= 200 && httpCode < 300;
    }

    public static String safeError(Throwable error) {
        return error == null ? "unknown" : error.getClass().getSimpleName();
    }
}
