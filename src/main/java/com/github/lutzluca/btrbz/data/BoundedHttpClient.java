package com.github.lutzluca.btrbz.data;

import com.google.gson.stream.JsonReader;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;

/**
 * Shared JDK HTTP client wrapper for Redirect.NORMAL streaming consumers.
 * Owns one HttpClient, one deadline scheduler, bounded gzip/raw stream opening,
 * and synchronous active-request cancellation on close.
 */
public final class BoundedHttpClient implements AutoCloseable {

    private static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final long GZIP_HEADER_OVERHEAD_SLACK = 1024L;

    private final HttpClient httpClient;
    private final ScheduledExecutorService deadlines;
    private final boolean ownsHttpClient;
    private final boolean ownsDeadlines;

    private final Object lock = new Object();
    private final Set<ActiveCall> activeCalls = new HashSet<>();
    private boolean closed;

    public BoundedHttpClient() {
        this(
            HttpClient.newBuilder()
                .connectTimeout(DEFAULT_CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build(),
            BoundedHttpStreams.createDeadlineScheduler("btrbz-http-deadline"),
            true,
            true);
    }

    BoundedHttpClient(
        HttpClient httpClient,
        ScheduledExecutorService deadlines,
        boolean ownsHttpClient,
        boolean ownsDeadlines
    ) {
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient");
        this.deadlines = Objects.requireNonNull(deadlines, "deadlines");
        this.ownsHttpClient = ownsHttpClient;
        this.ownsDeadlines = ownsDeadlines;
    }

    public record BodyPolicy(long maxBytes, Duration timeout, boolean decodeGzip, boolean totalBudget) {
        public BodyPolicy {
            if (maxBytes <= 0L) {
                throw new IllegalArgumentException("maxBytes must be positive");
            }
            Objects.requireNonNull(timeout, "timeout");
            if (timeout.isZero() || timeout.isNegative()) {
                throw new IllegalArgumentException("timeout must be positive");
            }
        }

        public static BodyPolicy bodyTimeout(long maxBytes, Duration timeout, boolean decodeGzip) {
            return new BodyPolicy(maxBytes, timeout, decodeGzip, false);
        }

        public static BodyPolicy totalTimeout(long maxBytes, Duration timeout, boolean decodeGzip) {
            return new BodyPolicy(maxBytes, timeout, decodeGzip, true);
        }
    }

    @FunctionalInterface
    public interface ResponseReader<T> {
        T read(ResponseContext response) throws IOException;
    }

    @FunctionalInterface
    public interface JsonReaderConsumer<T> {
        T read(JsonReader reader) throws IOException;
    }

    public static final class HttpStatusException extends IOException {
        private final int statusCode;
        private final URI uri;

        public HttpStatusException(int statusCode, URI uri) {
            super("Request failed for " + uri + ": HTTP " + statusCode);
            this.statusCode = statusCode;
            this.uri = uri;
        }

        public int statusCode() {
            return this.statusCode;
        }

        public URI uri() {
            return this.uri;
        }
    }

    public static final class RequestHandle {
        private final Object handleLock = new Object();
        private boolean cancelled;
        private @Nullable ActiveCall attached;

        public void cancel() {
            ActiveCall target;
            synchronized (this.handleLock) {
                if (this.cancelled) {
                    return;
                }
                this.cancelled = true;
                target = this.attached;
            }
            if (target != null) {
                target.abort(TerminalCause.CANCELLED);
            }
        }

        public boolean isCancelled() {
            synchronized (this.handleLock) {
                return this.cancelled;
            }
        }

        boolean attach(ActiveCall call) {
            synchronized (this.handleLock) {
                if (this.cancelled) {
                    return false;
                }
                if (this.attached != null) {
                    throw new IllegalStateException("RequestHandle is already attached to an active call");
                }
                this.attached = call;
                return true;
            }
        }

        void detach(ActiveCall call) {
            synchronized (this.handleLock) {
                if (this.attached == call) {
                    this.attached = null;
                }
            }
        }
    }

    public static final class ResponseContext {
        private final URI uri;
        private final int statusCode;
        private final HttpHeaders headers;
        private final InputStream rawBody;
        private final BodyPolicy policy;

        private ResponseContext(
            URI uri,
            int statusCode,
            HttpHeaders headers,
            InputStream rawBody,
            BodyPolicy policy
        ) {
            this.uri = uri;
            this.statusCode = statusCode;
            this.headers = headers;
            this.rawBody = rawBody;
            this.policy = policy;
        }

        public URI uri() {
            return this.uri;
        }

        public int statusCode() {
            return this.statusCode;
        }

        public HttpHeaders headers() {
            return this.headers;
        }

        public InputStream openBoundedBody() throws IOException {
            long declared = this.headers.firstValueAsLong("Content-Length").orElse(-1L);
            boolean gzip = this.policy.decodeGzip() && BoundedHttpStreams.isGzipEncoded(this.headers);
            long declaredCap = gzip
                ? saturatingAdd(this.policy.maxBytes(), GZIP_HEADER_OVERHEAD_SLACK)
                : this.policy.maxBytes();
            if (declared > declaredCap) {
                throw new IOException(
                    "Response exceeds maximum size limit of " + this.policy.maxBytes() + " bytes");
            }
            return this.policy.decodeGzip()
                ? BoundedHttpStreams.openBounded(this.rawBody, this.headers, this.policy.maxBytes())
                : BoundedHttpStreams.openBoundedRaw(this.rawBody, this.policy.maxBytes());
        }

        public <T> T readJson(JsonReaderConsumer<T> consumer) throws IOException {
            try (
                var stream = this.openBoundedBody();
                var reader = new JsonReader(new InputStreamReader(stream, StandardCharsets.UTF_8))
            ) {
                return consumer.read(reader);
            }
        }
    }

    public <T> T execute(
        HttpRequest request,
        BodyPolicy policy,
        ResponseReader<T> reader
    ) throws IOException {
        return this.execute(request, policy, null, reader);
    }

    public <T> T execute(
        HttpRequest request,
        BodyPolicy policy,
        @Nullable RequestHandle handle,
        ResponseReader<T> reader
    ) throws IOException {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(policy, "policy");
        Objects.requireNonNull(reader, "reader");

        var call = new ActiveCall(request.uri(), policy.timeout().toMillis());
        synchronized (this.lock) {
            if (this.closed) {
                throw new IOException("HTTP client is closed");
            }
            if (handle != null && !handle.attach(call)) {
                throw new IOException("HTTP request was cancelled");
            }
            this.activeCalls.add(call);
        }

        ScheduledFuture<?> deadlineTask = null;
        try {
            if (policy.totalBudget()) {
                deadlineTask = this.armDeadline(call, policy.timeout());
            }

            CompletableFuture<HttpResponse<InputStream>> future = this.httpClient.sendAsync(
                request, HttpResponse.BodyHandlers.ofInputStream());
            if (!call.attachFuture(future)) {
                future.cancel(true);
                closeIfCompleted(future);
                throw call.terminalException(null);
            }
            var _ = future.whenComplete((resp, _) -> {
                if (resp != null && call.shouldCloseLateResponse(resp.body())) {
                    closeQuietly(resp.body());
                }
            });

            HttpResponse<InputStream> response;
            try {
                response = future.get();
            } catch (InterruptedException err) {
                Thread.currentThread().interrupt();
                call.abort(TerminalCause.CANCELLED);
                throw new IOException("Interrupted while fetching " + request.uri(), err);
            } catch (CancellationException err) {
                throw call.terminalException(err);
            } catch (ExecutionException err) {
                Throwable cause = unwrapExecution(err);
                if (call.hasTerminalCause()) {
                    throw call.terminalException(cause);
                }
                if (cause instanceof Error error) {
                    throw error;
                }
                if (cause instanceof IOException ioErr) {
                    throw ioErr;
                }
                throw new IOException(cause.getMessage(), cause);
            }

            InputStream rawBody = response.body();
            if (!call.attachBody(rawBody)) {
                closeQuietly(rawBody);
                throw call.terminalException(null);
            }

            try (rawBody) {
                if (!policy.totalBudget()) {
                    deadlineTask = this.armDeadline(call, policy.timeout());
                }
                var context = new ResponseContext(
                    request.uri(), response.statusCode(), response.headers(), rawBody, policy);
                T result = reader.read(context);
                if (call.hasTerminalCause()) {
                    throw call.terminalException(null);
                }
                return result;
            } catch (IOException | RuntimeException err) {
                if (call.hasTerminalCause()) {
                    throw call.terminalException(err);
                }
                throw err;
            }
        } finally {
            if (deadlineTask != null) {
                deadlineTask.cancel(false);
            }
            call.finish();
            synchronized (this.lock) {
                this.activeCalls.remove(call);
            }
            if (handle != null) {
                handle.detach(call);
            }
        }
    }

    public <T> T getJson(
        HttpRequest request,
        BodyPolicy policy,
        JsonReaderConsumer<T> consumer
    ) throws IOException {
        return this.getJson(request, policy, null, consumer);
    }

    public <T> T getJson(
        HttpRequest request,
        BodyPolicy policy,
        @Nullable RequestHandle handle,
        JsonReaderConsumer<T> consumer
    ) throws IOException {
        Objects.requireNonNull(consumer, "consumer");
        return this.execute(request, policy, handle, response -> {
            if (response.statusCode() != 200) {
                throw new HttpStatusException(response.statusCode(), response.uri());
            }
            return response.readJson(consumer);
        });
    }

    public void downloadToFile(
        HttpRequest request,
        BodyPolicy policy,
        @Nullable RequestHandle handle,
        Path destination
    ) throws IOException {
        Objects.requireNonNull(destination, "destination");
        this.execute(request, policy, handle, response -> {
            if (response.statusCode() != 200) {
                throw new HttpStatusException(response.statusCode(), response.uri());
            }
            try (
                InputStream bounded = response.openBoundedBody();
                OutputStream out = Files.newOutputStream(destination)
            ) {
                bounded.transferTo(out);
            }
            return null;
        });
    }

    public boolean isClosed() {
        synchronized (this.lock) {
            return this.closed;
        }
    }

    @Override
    public void close() {
        List<ActiveCall> toCancel;
        synchronized (this.lock) {
            if (this.closed) {
                return;
            }
            this.closed = true;
            toCancel = List.copyOf(this.activeCalls);
            this.activeCalls.clear();
        }

        for (var call : toCancel) {
            call.abort(TerminalCause.CLIENT_CLOSED);
        }

        try {
            if (this.ownsDeadlines) {
                this.deadlines.shutdownNow();
            }
        } finally {
            if (this.ownsHttpClient) {
                this.httpClient.shutdownNow();
            }
        }
    }

    private ScheduledFuture<?> armDeadline(ActiveCall call, Duration timeout) throws IOException {
        long delayMs = Math.max(1L, timeout.toMillis());
        try {
            return this.deadlines.schedule(() -> call.abort(TerminalCause.TIMED_OUT), delayMs, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException err) {
            call.abort(TerminalCause.CLIENT_CLOSED);
            throw new IOException("HTTP deadline scheduler is closed", err);
        }
    }

    private static Throwable unwrapExecution(ExecutionException err) {
        Throwable current = err.getCause();
        while (current instanceof ExecutionException next && next.getCause() != null) {
            current = next.getCause();
        }
        return current != null ? current : err;
    }

    private static long saturatingAdd(long value, long delta) {
        return value > Long.MAX_VALUE - delta ? Long.MAX_VALUE : value + delta;
    }

    private static void closeIfCompleted(CompletableFuture<HttpResponse<InputStream>> future) {
        if (future.isDone() && !future.isCancelled() && !future.isCompletedExceptionally()) {
            HttpResponse<InputStream> resp = future.getNow(null);
            if (resp != null) {
                closeQuietly(resp.body());
            }
        }
    }

    private static void closeQuietly(@Nullable Closeable closeable) {
        if (closeable == null) {
            return;
        }
        try {
            closeable.close();
        } catch (IOException _) {
            // Best-effort abort of stalled or cancelled response body.
        }
    }

    private enum TerminalCause {
        NONE,
        CANCELLED,
        TIMED_OUT,
        CLIENT_CLOSED
    }

    private static final class ActiveCall {
        private final URI uri;
        private final long timeoutMs;
        private TerminalCause terminalCause = TerminalCause.NONE;
        private @Nullable CompletableFuture<HttpResponse<InputStream>> future;
        private @Nullable InputStream rawBody;
        private boolean finished;

        private ActiveCall(URI uri, long timeoutMs) {
            this.uri = uri;
            this.timeoutMs = timeoutMs;
        }

        synchronized boolean attachFuture(CompletableFuture<HttpResponse<InputStream>> future) {
            if (this.terminalCause != TerminalCause.NONE || this.finished) {
                return false;
            }
            this.future = future;
            return true;
        }

        synchronized boolean attachBody(InputStream body) {
            this.future = null;
            if (this.terminalCause != TerminalCause.NONE || this.finished) {
                return false;
            }
            this.rawBody = body;
            return true;
        }

        synchronized boolean shouldCloseLateResponse(InputStream body) {
            return (this.terminalCause != TerminalCause.NONE || this.finished) && this.rawBody != body;
        }

        synchronized boolean hasTerminalCause() {
            return this.terminalCause != TerminalCause.NONE;
        }

        void abort(TerminalCause cause) {
            CompletableFuture<HttpResponse<InputStream>> pendingFuture;
            InputStream activeBody;
            synchronized (this) {
                if (this.finished || this.terminalCause != TerminalCause.NONE) {
                    return;
                }
                this.terminalCause = cause;
                pendingFuture = this.future;
                activeBody = this.rawBody;
            }
            if (pendingFuture != null) {
                pendingFuture.cancel(true);
                closeIfCompleted(pendingFuture);
            }
            if (activeBody != null) {
                closeQuietly(activeBody);
            }
        }

        void finish() {
            InputStream remainingBody;
            synchronized (this) {
                this.finished = true;
                this.future = null;
                remainingBody = this.rawBody;
                this.rawBody = null;
            }
            if (remainingBody != null) {
                closeQuietly(remainingBody);
            }
        }

        synchronized IOException terminalException(@Nullable Throwable cause) {
            IOException err = switch (this.terminalCause) {
                case TIMED_OUT -> {
                    var timeoutErr = new HttpTimeoutException(
                        "Timed out reading HTTP response from " + this.uri + " after " + this.timeoutMs + " ms");
                    if (cause != null) {
                        timeoutErr.initCause(cause);
                    }
                    yield timeoutErr;
                }
                case CLIENT_CLOSED -> new IOException("HTTP client is closed", cause);
                case CANCELLED, NONE -> new IOException("HTTP request was cancelled for " + this.uri, cause);
            };
            return err;
        }
    }
}
