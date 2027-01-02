package com.github.lutzluca.btrbz.data;

import java.io.BufferedInputStream;
import java.io.Closeable;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpHeaders;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.GZIPInputStream;

/** Shared bounded HTTP response stream with optional gzip decoding and body read deadlines. */
public final class BoundedHttpStreams {

    private BoundedHttpStreams() {}

    public static ScheduledExecutorService createDeadlineScheduler(String threadName) {
        var scheduler = new ScheduledThreadPoolExecutor(1, runnable -> {
            var thread = new Thread(runnable, threadName);
            thread.setDaemon(true);
            return thread;
        });
        scheduler.setRemoveOnCancelPolicy(true);
        return scheduler;
    }

    public static BodyDeadline armBodyDeadline(
        Closeable target,
        Duration timeout,
        ScheduledExecutorService scheduler
    ) {
        var timedOut = new AtomicBoolean();
        long delayMs = Math.max(1L, timeout.toMillis());
        ScheduledFuture<?> future = scheduler.schedule(() -> {
            timedOut.set(true);
            try {
                target.close();
            } catch (IOException _) {
                // Best-effort abort of stalled response body.
            }
        }, delayMs, TimeUnit.MILLISECONDS);
        return new BodyDeadline(timedOut, future, delayMs);
    }

    public static InputStream openBounded(
        InputStream raw,
        HttpHeaders headers,
        long limit
    ) throws IOException {
        try {
            InputStream decoded = isGzipEncoded(headers)
                ? new GZIPInputStream(new BufferedInputStream(raw), 8192)
                : new BufferedInputStream(raw);
            return new BoundedInputStream(decoded, limit);
        } catch (IOException | RuntimeException err) {
            try {
                raw.close();
            } catch (IOException | RuntimeException suppressed) {
                err.addSuppressed(suppressed);
            }
            throw err;
        }
    }

    public static InputStream openBoundedRaw(InputStream raw, long limit) {
        return new BoundedInputStream(new BufferedInputStream(raw), limit);
    }

    public static final class BodyDeadline implements AutoCloseable {

        private final AtomicBoolean timedOut;
        private final ScheduledFuture<?> future;
        private final long timeoutMs;

        private BodyDeadline(AtomicBoolean timedOut, ScheduledFuture<?> future, long timeoutMs) {
            this.timedOut = timedOut;
            this.future = future;
            this.timeoutMs = timeoutMs;
        }

        public boolean timedOut() {
            return this.timedOut.get();
        }

        public long timeoutMs() {
            return this.timeoutMs;
        }

        @Override
        public void close() {
            this.future.cancel(false);
        }
    }

    public static boolean isGzipEncoded(HttpHeaders headers) {
        for (String value : headers.allValues("Content-Encoding")) {
            if (value == null) {
                continue;
            }
            int start = 0;
            while (start <= value.length()) {
                int comma = value.indexOf(',', start);
                int end = comma < 0 ? value.length() : comma;
                String normalized = value.substring(start, end).trim().toLowerCase(Locale.ROOT);
                if ("gzip".equals(normalized) || "x-gzip".equals(normalized)) {
                    return true;
                }
                if (comma < 0) {
                    break;
                }
                start = comma + 1;
            }
        }
        return false;
    }

    private static final class BoundedInputStream extends FilterInputStream {
        private static final int SKIP_BUFFER_SIZE = 4096;

        private final long limit;
        private long count;

        private BoundedInputStream(InputStream in, long limit) {
            super(in);
            this.limit = limit;
        }

        @Override
        public int read() throws IOException {
            int value = super.read();
            if (value >= 0) {
                this.count++;
                if (this.count > this.limit) {
                    throw new IOException("Response exceeds maximum size limit of " + this.limit + " bytes");
                }
            }
            return value;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = super.read(b, off, len);
            if (n > 0) {
                this.count += n;
                if (this.count > this.limit) {
                    throw new IOException("Response exceeds maximum size limit of " + this.limit + " bytes");
                }
            }
            return n;
        }

        @Override
        public long skip(long n) throws IOException {
            if (n <= 0L) {
                return 0L;
            }
            byte[] discard = new byte[(int) Math.min(n, SKIP_BUFFER_SIZE)];
            long remaining = n;
            while (remaining > 0L) {
                int read = this.read(discard, 0, (int) Math.min(remaining, discard.length));
                if (read < 0) {
                    break;
                }
                remaining -= read;
            }
            return n - remaining;
        }
    }
}
