package com.github.lutzluca.btrbz.data;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import lombok.extern.slf4j.Slf4j;
import net.hypixel.api.http.HypixelHttpClient;
import net.hypixel.api.http.HypixelHttpResponse;
import org.apache.http.HttpEntity;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.conn.DnsResolver;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.impl.conn.SystemDefaultDnsResolver;

/** Owns the actual HTTP operation; cancelling an SDK decoding stage cannot release its capacity. */
@Slf4j
final class BoundedBazaarHttpClient implements HypixelHttpClient {
    private static final int MIN_BUFFER_BYTES = 4 * 1024;
    private static final int INITIAL_UNKNOWN_LENGTH_BYTES = 512 * 1024;
    private static final int MAX_PREALLOCATED_BYTES = 32 * 1024 * 1024;
    private static final int MAX_BODY_BYTES = 128 * 1024 * 1024;

    private final CloseableHttpClient client;
    private final ThreadPoolExecutor worker;
    private final ScheduledExecutorService deadlines;
    private final int totalTimeoutMs;
    private final Runnable onSlotReleased;
    private final AtomicReference<HttpGet> activeRequest = new AtomicReference<>();
    private final AtomicBoolean closed = new AtomicBoolean();
    private volatile int estimatedUnknownLengthBytes = INITIAL_UNKNOWN_LENGTH_BYTES;

    BoundedBazaarHttpClient() {
        this(5_000, 15_000, 25_000);
    }

    BoundedBazaarHttpClient(int connectTimeoutMs, int socketTimeoutMs, int totalTimeoutMs) {
        this(connectTimeoutMs, socketTimeoutMs, totalTimeoutMs, SystemDefaultDnsResolver.INSTANCE);
    }

    BoundedBazaarHttpClient(int connectTimeoutMs, int socketTimeoutMs, int totalTimeoutMs, DnsResolver dnsResolver) {
        this(
            connectTimeoutMs,
            socketTimeoutMs,
            totalTimeoutMs,
            dnsResolver,
            Executors.newSingleThreadScheduledExecutor(task -> {
                var thread = new Thread(task, "bazaar-http-deadline");
                thread.setDaemon(true);
                return thread;
            }),
            () -> {});
    }

    BoundedBazaarHttpClient(
        int connectTimeoutMs,
        int socketTimeoutMs,
        int totalTimeoutMs,
        DnsResolver dnsResolver,
        ScheduledExecutorService deadlines,
        Runnable onSlotReleased
    ) {
        if (connectTimeoutMs <= 0 || socketTimeoutMs <= 0 || totalTimeoutMs <= 0) {
            throw new IllegalArgumentException("Bazaar HTTP deadlines must be positive");
        }
        this.totalTimeoutMs = totalTimeoutMs;
        this.deadlines = deadlines;
        this.onSlotReleased = onSlotReleased;
        this.client = HttpClients.custom()
            .setDnsResolver(dnsResolver)
            .setUserAgent(DEFAULT_USER_AGENT)
            .disableAutomaticRetries()
            .setMaxConnTotal(1)
            .setMaxConnPerRoute(1)
            .setDefaultRequestConfig(RequestConfig.custom()
                .setConnectTimeout(connectTimeoutMs)
                .setConnectionRequestTimeout(connectTimeoutMs)
                .setSocketTimeout(socketTimeoutMs)
                .build())
            .build();
        this.worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(1), task -> {
            var thread = new Thread(task, "bazaar-http");
            thread.setDaemon(true);
            return thread;
        });
    }

    @Override
    public CompletableFuture<HypixelHttpResponse> makeRequest(String url) {
        var request = new HttpGet(url);
        if (this.closed.get() || !this.activeRequest.compareAndSet(null, request)) {
            throw new RejectedExecutionException("Bazaar HTTP transport is closed or busy");
        }
        var result = new CompletableFuture<HypixelHttpResponse>();
        try {
            if (this.closed.get()) {
                throw new RejectedExecutionException("Bazaar HTTP transport is closed");
            }
            // Always run cleanup, even if the raw future was cancelled before this worker starts.
            this.worker.execute(new RequestTask(request, result));
        } catch (RuntimeException error) {
            request.abort();
            if (this.activeRequest.compareAndSet(request, null)) {
                this.onSlotReleased.run();
            }
            throw error;
        }
        return result;
    }

    private void performRequest(HttpGet request, CompletableFuture<HypixelHttpResponse> result) {
        ScheduledFuture<?> deadline = null;
        try {
            if (this.closed.get()) {
                result.completeExceptionally(new RejectedExecutionException("Bazaar HTTP transport is closed"));
                return;
            }
            deadline = this.deadlines.schedule(() -> {
                // Native DNS may ignore abort. Report the deadline while retaining the only physical worker.
                result.completeExceptionally(new TimeoutException("Bazaar HTTP request exceeded its total deadline"));
                request.abort();
            }, this.totalTimeoutMs, TimeUnit.MILLISECONDS);
            try (var response = this.client.execute(request)) {
                var entity = response.getEntity();
                String body = entity == null ? "" : this.readEntityUtf8(request, entity);
                result.complete(new HypixelHttpResponse(response.getStatusLine().getStatusCode(), body, null));
            }
        } catch (Throwable error) {
            // Complete the asynchronous result before cleanup cancels its remaining deadline.
            result.completeExceptionally(error);
        } finally {
            if (deadline != null) {
                deadline.cancel(false);
            }
            request.releaseConnection();
            if (this.activeRequest.compareAndSet(request, null)) {
                this.onSlotReleased.run();
            }
        }
    }

    private String readEntityUtf8(HttpGet request, HttpEntity entity) throws IOException {
        long contentLength = entity.getContentLength();
        if (contentLength > MAX_BODY_BYTES) {
            request.abort();
            throw new IOException("Bazaar HTTP response exceeded maximum size of " + MAX_BODY_BYTES + " bytes");
        }
        try {
            try (var content = entity.getContent()) {
                if (content == null) {
                    return "";
                }
                int initialCapacity = initialBufferCapacity(contentLength, this.estimatedUnknownLengthBytes);
                DecodedBody decoded;
                try {
                    decoded = readStreamUtf8(content, initialCapacity, MAX_BODY_BYTES);
                } catch (IOException | RuntimeException err) {
                    // Abort before closing so Apache HttpCore does not drain an oversized/broken stream.
                    request.abort();
                    throw err;
                }
                if (contentLength < 0 && decoded.byteLength() > 0) {
                    int withHeadroom = decoded.byteLength() + (decoded.byteLength() >>> 4);
                    this.estimatedUnknownLengthBytes = Math.clamp(
                        withHeadroom, MIN_BUFFER_BYTES, MAX_PREALLOCATED_BYTES);
                }
                return decoded.body();
            }
        } catch (IOException | RuntimeException err) {
            request.abort();
            throw err;
        }
    }

    static int initialBufferCapacity(long contentLength, int estimatedUnknownBytes) {
        if (contentLength > 0L) {
            return (int) Math.min(contentLength, MAX_PREALLOCATED_BYTES);
        }
        return Math.clamp(estimatedUnknownBytes, MIN_BUFFER_BYTES, MAX_PREALLOCATED_BYTES);
    }

    static DecodedBody readStreamUtf8(InputStream content, int initialCapacity) throws IOException {
        return readStreamUtf8(content, initialCapacity, MAX_BODY_BYTES);
    }

    static DecodedBody readStreamUtf8(InputStream content, int initialCapacity, int maxBytes) throws IOException {
        int capacity = Math.clamp(initialCapacity, Math.min(MIN_BUFFER_BYTES, maxBytes),
            Math.min(MAX_PREALLOCATED_BYTES, maxBytes));
        byte[] buffer = new byte[capacity];
        int offset = 0;
        while (true) {
            if (offset == buffer.length) {
                int extra = content.read();
                if (extra < 0) {
                    break;
                }
                if (buffer.length >= maxBytes) {
                    throw new IOException("Bazaar HTTP response exceeded maximum size of " + maxBytes + " bytes");
                }
                int nextLength = (int) Math.min((long) maxBytes, (long) buffer.length * 2L);
                buffer = Arrays.copyOf(buffer, nextLength);
                buffer[offset++] = (byte) extra;
                continue;
            }
            int read = content.read(buffer, offset, buffer.length - offset);
            if (read < 0) {
                break;
            }
            offset += read;
        }
        return new DecodedBody(offset == 0 ? "" : new String(buffer, 0, offset, StandardCharsets.UTF_8), offset);
    }

    record DecodedBody(String body, int byteLength) {}

    void abortCurrentRequest() {
        var request = this.activeRequest.get();
        if (request != null) {
            request.abort();
        }
    }

    boolean hasActiveRequest() {
        return this.activeRequest.get() != null;
    }

    @Override
    public CompletableFuture<HypixelHttpResponse> makeAuthenticatedRequest(String url) {
        return CompletableFuture.failedFuture(new UnsupportedOperationException("Bazaar requests are keyless"));
    }

    @Override
    public void shutdown() {
        if (!this.closed.compareAndSet(false, true)) {
            return;
        }
        this.abortCurrentRequest();
        this.deadlines.shutdownNow();
        try {
            this.client.close();
        } catch (IOException error) {
            log.warn("Could not close Bazaar HTTP transport", error);
        } finally {
            for (var dropped : this.worker.shutdownNow()) {
                if (dropped instanceof RequestTask task) {
                    task.cancelOnShutdown();
                }
            }
        }
    }

    private final class RequestTask implements Runnable {
        private final HttpGet request;
        private final CompletableFuture<HypixelHttpResponse> result;

        private RequestTask(HttpGet request, CompletableFuture<HypixelHttpResponse> result) {
            this.request = request;
            this.result = result;
        }

        @Override
        public void run() {
            BoundedBazaarHttpClient.this.performRequest(this.request, this.result);
        }

        private void cancelOnShutdown() {
            this.request.abort();
            this.result.completeExceptionally(new RejectedExecutionException("Bazaar HTTP transport is closed"));
            this.request.releaseConnection();
            if (BoundedBazaarHttpClient.this.activeRequest.compareAndSet(this.request, null)) {
                BoundedBazaarHttpClient.this.onSlotReleased.run();
            }
        }
    }
}
