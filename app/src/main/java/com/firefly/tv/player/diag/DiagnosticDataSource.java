package com.firefly.tv.player.diag;

import android.net.Uri;

import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.TransferListener;

import java.io.IOException;
import java.util.List;
import java.util.Map;

public final class DiagnosticDataSource implements DataSource {

    private static final ThreadLocal<Long> ACTIVE_ATTEMPT_TOKEN = new ThreadLocal<>() {
        @Override
        protected Long initialValue() {
            return -1L;
        }
    };

    private final DataSource delegate;
    private final long attemptToken;

    public DiagnosticDataSource(DataSource delegate, long attemptToken) {
        this.delegate = delegate;
        this.attemptToken = attemptToken;
    }

    public static long currentAttemptToken() {
        Long value = ACTIVE_ATTEMPT_TOKEN.get();
        return value == null ? -1 : value;
    }

    @Override
    public void addTransferListener(TransferListener transferListener) {
        delegate.addTransferListener(transferListener);
    }

    @Override
    public long open(DataSpec dataSpec) throws IOException {
        ACTIVE_ATTEMPT_TOKEN.set(attemptToken);
        try {
            return delegate.open(dataSpec);
        } finally {
            ACTIVE_ATTEMPT_TOKEN.remove();
        }
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
        ACTIVE_ATTEMPT_TOKEN.set(attemptToken);
        try {
            return delegate.read(buffer, offset, length);
        } finally {
            ACTIVE_ATTEMPT_TOKEN.remove();
        }
    }

    @Override
    public Uri getUri() {
        return delegate.getUri();
    }

    @Override
    public Map<String, List<String>> getResponseHeaders() {
        return delegate.getResponseHeaders();
    }

    @Override
    public void close() throws IOException {
        ACTIVE_ATTEMPT_TOKEN.set(attemptToken);
        try {
            delegate.close();
        } finally {
            ACTIVE_ATTEMPT_TOKEN.remove();
        }
    }
}
