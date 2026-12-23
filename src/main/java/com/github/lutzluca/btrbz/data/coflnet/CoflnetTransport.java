package com.github.lutzluca.btrbz.data.coflnet;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandler;
import java.net.http.HttpResponse.BodySubscriber;
import java.net.http.HttpResponse.BodySubscribers;
import java.nio.ByteBuffer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Flow;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.GZIPInputStream;
import org.jetbrains.annotations.Nullable;

/**
 * Reusable JDK HTTP transport for Coflnet APIs with bounded response reading,
 * bounded gzip decompression, hard per-attempt deadlines, and safe cancellation.
 */
final class CoflnetTransport implements AutoCloseable {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);

    private final Clock clock;
    private final String userAgent;
    private final int bodyLimit;
    private final Duration attemptDeadline;
    private final ExecutorService httpExecutor;
    private final HttpClient http;
    private final ScheduledExecutorService deadlines;

    CoflnetTransport(
        Clock clock,
        String userAgent,
        int bodyLimit,
        Duration attemptDeadline,
        @Nullable ScheduledExecutorService customDeadlines
    ) {
        this.clock = Objects.requireNonNull(clock, "clock");
        this.userAgent = Objects.requireNonNull(userAgent, "userAgent");
        this.bodyLimit = bodyLimit;
        this.attemptDeadline = Objects.requireNonNull(attemptDeadline, "attemptDeadline");
        this.httpExecutor = Executors.newFixedThreadPool(2, runnable -> daemonThread(runnable, "coflnet-http"));
        this.http = HttpClient.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT)
            .followRedirects(HttpClient.Redirect.NEVER)
            .executor(this.httpExecutor)
            .build();
        if (customDeadlines != null) {
            this.deadlines = customDeadlines;
        } else {
            var pool = new ScheduledThreadPoolExecutor(1, runnable -> daemonThread(runnable, "coflnet-deadline"));
            pool.setRemoveOnCancelPolicy(true);
            this.deadlines = pool;
        }
    }

    @Nullable
    RawResponse execute(URI uri, Attempt attempt)
        throws InterruptedException, ExecutionException, AttemptTimeoutException {
        ScheduledFuture<?> deadline = null;
        try {
            HttpRequest request = HttpRequest.newBuilder(uri)
                .GET()
                .timeout(this.attemptDeadline)
                .header("Accept", "application/json")
                .header("Accept-Encoding", "gzip")
                .header("User-Agent", this.userAgent)
                .build();

            Instant requestTime = this.clock.instant();
            CompletableFuture<HttpResponse<byte[]>> future = this.http.sendAsync(request, this.bodyHandler(attempt));
            if (!attempt.attach(future)) {
                return null;
            }

            deadline = this.deadlines.schedule(
                attempt::timeout,
                Math.max(1L, this.attemptDeadline.toMillis()),
                TimeUnit.MILLISECONDS);

            HttpResponse<byte[]> response = future.get();
            if (attempt.isCancelled()) {
                return null;
            }
            if (attempt.isTimedOut()) {
                throw new AttemptTimeoutException("Coflnet request timed out", null);
            }

            int status = response.statusCode();
            Instant checked = this.clock.instant();
            byte[] bytes = response.body();
            if (status == 200 && HttpCachePolicy.isGzipEncoded(response.headers())) {
                bytes = decompressGzipBounded(bytes, this.bodyLimit, uri);
            }
            return new RawResponse(status, response.headers(), bytes, requestTime, checked);
        } finally {
            if (deadline != null) {
                deadline.cancel(false);
            }
        }
    }

    @Override
    public void close() {
        this.http.shutdownNow();
        this.deadlines.shutdownNow();
        this.httpExecutor.shutdownNow();
    }

    private BodyHandler<byte[]> bodyHandler(Attempt attempt) {
        return responseInfo -> {
            if (attempt.isAborted()) {
                return BodySubscribers.mapping(BodySubscribers.discarding(), _ -> new byte[0]);
            }
            if (responseInfo.statusCode() != 200) {
                return BodySubscribers.mapping(BodySubscribers.discarding(), _ -> new byte[0]);
            }
            long declared = responseInfo.headers().firstValueAsLong("Content-Length").orElse(-1L);
            if (declared > this.bodyLimit) {
                return new FailingBodySubscriber(new BodyLimitExceededException("Response exceeds body limit"));
            }
            return new BoundedBytesSubscriber(this.bodyLimit, attempt);
        };
    }

    static byte[] decompressGzipBounded(byte[] compressed, int limit, URI uri) {
        if (compressed == null || compressed.length == 0) {
            throw new CoflnetException(
                CoflnetException.Kind.PARSING, uri, 200, "Empty gzip response body from Coflnet", null);
        }
        try (
            var in = new GZIPInputStream(new ByteArrayInputStream(compressed));
            var out = new ByteArrayOutputStream(Math.min(limit, Math.max(1024, compressed.length * 4)))
        ) {
            byte[] buf = new byte[8192];
            int total = 0;
            int read;
            while ((read = in.read(buf)) >= 0) {
                total += read;
                if (total > limit) {
                    throw new CoflnetException(
                        CoflnetException.Kind.BODY_LIMIT, uri, 200, "Response exceeds body limit", null);
                }
                out.write(buf, 0, read);
            }
            return out.toByteArray();
        } catch (CoflnetException exception) {
            throw exception;
        } catch (IOException exception) {
            throw new CoflnetException(
                CoflnetException.Kind.PARSING, uri, 200, "Invalid gzip Coflnet response", exception);
        }
    }

    static Thread daemonThread(Runnable runnable, String name) {
        var thread = new Thread(runnable, name);
        thread.setDaemon(true);
        return thread;
    }

    record RawResponse(
        int statusCode,
        HttpHeaders headers,
        byte[] body,
        Instant requestTime,
        Instant checkedAt
    ) {}

    /** Isolates cancellation, timeout, and subscription state to one HTTP attempt. */
    static final class Attempt {
        private final AtomicBoolean retired = new AtomicBoolean();
        private final AtomicBoolean cancelled = new AtomicBoolean();
        private final AtomicBoolean timedOut = new AtomicBoolean();
        private @Nullable CompletableFuture<HttpResponse<byte[]>> future;
        private @Nullable Flow.Subscription subscription;

        synchronized boolean attach(CompletableFuture<HttpResponse<byte[]>> future) {
            if (this.retired.get() || this.cancelled.get() || this.timedOut.get()) {
                future.cancel(true);
                return false;
            }
            this.future = future;
            return true;
        }

        synchronized boolean attachSubscription(Flow.Subscription subscription) {
            if (this.retired.get() || this.cancelled.get() || this.timedOut.get()) {
                subscription.cancel();
                return false;
            }
            this.subscription = subscription;
            return true;
        }

        void cancel() {
            this.cancelled.set(true);
            this.abortTransport();
        }

        void timeout() {
            if (this.retired.get()) {
                return;
            }
            this.timedOut.set(true);
            this.abortTransport();
        }

        void retire() {
            this.retired.set(true);
            CompletableFuture<HttpResponse<byte[]>> pendingFuture;
            Flow.Subscription activeSubscription;
            synchronized (this) {
                pendingFuture = this.future;
                activeSubscription = this.subscription;
                this.future = null;
                this.subscription = null;
            }
            if (pendingFuture != null && !pendingFuture.isDone()) {
                pendingFuture.cancel(true);
            }
            if (activeSubscription != null) {
                activeSubscription.cancel();
            }
        }

        private void abortTransport() {
            CompletableFuture<HttpResponse<byte[]>> pendingFuture;
            Flow.Subscription activeSubscription;
            synchronized (this) {
                pendingFuture = this.future;
                activeSubscription = this.subscription;
            }
            if (activeSubscription != null) {
                activeSubscription.cancel();
            }
            if (pendingFuture != null) {
                pendingFuture.cancel(true);
            }
        }

        boolean isCancelled() {
            return this.cancelled.get();
        }

        boolean isTimedOut() {
            return this.timedOut.get();
        }

        boolean isAborted() {
            return this.retired.get() || this.cancelled.get() || this.timedOut.get();
        }
    }

    static final class BodyLimitExceededException extends IOException {
        BodyLimitExceededException(String message) {
            super(message);
        }
    }

    static final class AttemptTimeoutException extends IOException {
        AttemptTimeoutException(String message, @Nullable Throwable cause) {
            super(message, cause);
        }
    }

    private static final class BoundedBytesSubscriber implements BodySubscriber<byte[]> {
        private final int limit;
        private final Attempt attempt;
        private final CompletableFuture<byte[]> body = new CompletableFuture<>();
        private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        private @Nullable Flow.Subscription subscription;

        private BoundedBytesSubscriber(int limit, Attempt attempt) {
            this.limit = limit;
            this.attempt = attempt;
        }

        @Override
        public CompletionStage<byte[]> getBody() {
            return this.body;
        }

        @Override
        public void onSubscribe(Flow.Subscription subscription) {
            this.subscription = subscription;
            if (!this.attempt.attachSubscription(subscription)) {
                this.body.cancel(false);
                return;
            }
            subscription.request(1);
        }

        @Override
        public void onNext(List<ByteBuffer> items) {
            if (this.body.isDone()) {
                return;
            }
            if (this.attempt.isAborted()) {
                this.cancelSubscription();
                this.body.cancel(false);
                return;
            }
            for (var item : items) {
                int remaining = item.remaining();
                if (this.buffer.size() + remaining > this.limit) {
                    this.cancelSubscription();
                    this.body.completeExceptionally(new BodyLimitExceededException("Response exceeds body limit"));
                    return;
                }
                byte[] chunk = new byte[remaining];
                item.get(chunk);
                this.buffer.write(chunk, 0, chunk.length);
            }
            if (this.subscription != null) {
                this.subscription.request(1);
            }
        }

        @Override
        public void onError(Throwable throwable) {
            this.body.completeExceptionally(throwable);
        }

        @Override
        public void onComplete() {
            if (!this.body.isDone()) {
                this.body.complete(this.buffer.toByteArray());
            }
        }

        private void cancelSubscription() {
            if (this.subscription != null) {
                this.subscription.cancel();
            }
        }
    }

    private static final class FailingBodySubscriber implements BodySubscriber<byte[]> {
        private final CompletableFuture<byte[]> body;

        private FailingBodySubscriber(Throwable error) {
            this.body = CompletableFuture.failedFuture(error);
        }

        @Override
        public CompletionStage<byte[]> getBody() {
            return this.body;
        }

        @Override
        public void onSubscribe(Flow.Subscription subscription) {
            subscription.cancel();
        }

        @Override
        public void onNext(List<ByteBuffer> items) {}

        @Override
        public void onError(Throwable throwable) {}

        @Override
        public void onComplete() {}
    }
}
