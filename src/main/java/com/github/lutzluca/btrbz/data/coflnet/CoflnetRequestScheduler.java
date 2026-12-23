package com.github.lutzluca.btrbz.data.coflnet;

import com.github.lutzluca.btrbz.data.coflnet.CoflnetTransport.Attempt;
import com.github.lutzluca.btrbz.data.coflnet.CoflnetTransport.AttemptTimeoutException;
import com.github.lutzluca.btrbz.data.coflnet.CoflnetTransport.BodyLimitExceededException;
import com.github.lutzluca.btrbz.data.coflnet.CoflnetTransport.RawResponse;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpTimeoutException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import org.jetbrains.annotations.Nullable;

/**
 * Reusable paced request scheduler for Coflnet APIs.
 *
 * <p>Owns request pacing, bounded queueing, in-flight deduplication, retry backoff,
 * subscriber cancellation, cache coordination, and off-lock callback delivery.
 */
final class CoflnetRequestScheduler implements AutoCloseable {

    private final CoflnetTransport transport;
    private final Clock clock;
    private final LongSupplier nanoClock;
    private final int maxQueueSize;
    private final int maxAttempts;
    private final long defaultTtlSeconds;
    private final long maxTtlSeconds;
    private final Duration maxCooldown;
    private final Duration maxRetryWait;
    private final long minIntervalNanos;
    private final long retryBaseNanos;
    private final ScheduledExecutorService worker;
    private final ExecutorService callbacks;

    private final Map<URI, Job<?>> inFlight = new HashMap<>();
    private final ArrayDeque<Job<?>> queue = new ArrayDeque<>();
    private final List<Runnable> clearCachesOnClose = new ArrayList<>();
    private boolean pumpScheduled;
    private @Nullable Job<?> active;
    private boolean hasPacingDeadline;
    private long nextRequestNanos;
    private volatile boolean closed;

    CoflnetRequestScheduler(
        CoflnetTransport transport,
        Clock clock,
        LongSupplier nanoClock,
        int maxQueueSize,
        int maxAttempts,
        long defaultTtlSeconds,
        long maxTtlSeconds,
        Duration maxCooldown,
        Duration maxRetryWait,
        long minIntervalNanos,
        long retryBaseNanos
    ) {
        this.transport = Objects.requireNonNull(transport, "transport");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.nanoClock = Objects.requireNonNull(nanoClock, "nanoClock");
        this.maxQueueSize = maxQueueSize;
        this.maxAttempts = maxAttempts;
        this.defaultTtlSeconds = defaultTtlSeconds;
        this.maxTtlSeconds = maxTtlSeconds;
        this.maxCooldown = Objects.requireNonNull(maxCooldown, "maxCooldown");
        this.maxRetryWait = Objects.requireNonNull(maxRetryWait, "maxRetryWait");
        this.minIntervalNanos = Math.max(0L, minIntervalNanos);
        this.retryBaseNanos = Math.max(0L, retryBaseNanos);
        this.worker = Executors.newSingleThreadScheduledExecutor(
            runnable -> CoflnetTransport.daemonThread(runnable, "coflnet-scheduler"));
        this.callbacks = Executors.newCachedThreadPool(
            runnable -> CoflnetTransport.daemonThread(runnable, "coflnet-callback"));
    }

    synchronized void registerCacheClear(Runnable clearAction) {
        this.clearCachesOnClose.add(Objects.requireNonNull(clearAction, "clearAction"));
    }

    <T> CoflnetRequest<T> enqueue(
        URI uri,
        Class<T> payloadType,
        boolean refresh,
        ResponseDecoder<T> decoder,
        ResponseCache<T> cache
    ) {
        synchronized (this) {
            if (this.closed) {
                var failed = new CoflnetRequest<T>(() -> {});
                failed.fail(error(CoflnetException.Kind.CLOSED, uri, 0, "Client is closed", null));
                return failed;
            }
            Job<?> existing = this.inFlight.get(uri);
            if (existing != null) {
                return this.subscribeLocked(existing.typed(payloadType));
            }
            CachedValue<T> cached = cache.get(uri);
            if (cached != null) {
                if (!this.clock.instant().isBefore(cached.expires())) {
                    cache.evict(uri);
                } else if (!refresh) {
                    var hit = new CoflnetRequest<T>(() -> {});
                    hit.succeed(cached.value());
                    return hit;
                }
            }
            if (this.queue.size() >= this.maxQueueSize) {
                var rejected = new CoflnetRequest<T>(() -> {});
                rejected.fail(error(CoflnetException.Kind.QUEUE_FULL, uri, 0, "Request queue is full", null));
                return rejected;
            }
            var job = new Job<>(uri, payloadType, decoder, cache);
            this.inFlight.put(uri, job);
            this.queue.addLast(job);
            CoflnetRequest<T> request = this.subscribeLocked(job);
            this.schedulePumpLocked();
            return request;
        }
    }

    private <T> CoflnetRequest<T> subscribeLocked(Job<T> job) {
        CoflnetRequest<T> request = new CoflnetRequest<>(() -> this.release(job));
        job.subscribers.add(request);
        return request;
    }

    private void release(Job<?> job) {
        Attempt attemptToAbort = null;
        synchronized (this) {
            job.subscribers.removeIf(CoflnetRequest::isDone);
            if (!job.subscribers.isEmpty()) {
                return;
            }
            job.cancelled = true;
            this.inFlight.remove(job.uri, job);
            this.queue.remove(job);
            attemptToAbort = job.activeAttempt;
        }
        if (attemptToAbort != null) {
            attemptToAbort.cancel();
        }
    }

    private void schedulePumpLocked() {
        if (this.closed || this.pumpScheduled || this.active != null || this.queue.isEmpty()) {
            return;
        }
        long delay = this.remainingPacingNanosLocked(this.nanoClock.getAsLong());
        this.pumpScheduled = true;
        try {
            var _ = this.worker.schedule(this::pump, delay, TimeUnit.NANOSECONDS);
        } catch (RejectedExecutionException _) {
            this.pumpScheduled = false;
        }
    }

    private long remainingPacingNanosLocked(long now) {
        if (!this.hasPacingDeadline) {
            return 0L;
        }
        long remaining = this.nextRequestNanos - now;
        return remaining > 0L ? remaining : 0L;
    }

    private void pushPacingLocked(long delayNanos) {
        if (delayNanos <= 0L) {
            return;
        }
        long capped = Math.min(delayNanos, this.maxCooldown.toNanos());
        long now = this.nanoClock.getAsLong();
        long current = this.remainingPacingNanosLocked(now);
        this.nextRequestNanos = now + Math.max(current, capped);
        this.hasPacingDeadline = true;
    }

    private void pump() {
        Job<?> job;
        Attempt attempt;
        synchronized (this) {
            this.pumpScheduled = false;
            if (this.closed || this.active != null || this.queue.isEmpty()) {
                return;
            }
            if (this.remainingPacingNanosLocked(this.nanoClock.getAsLong()) > 0L) {
                this.schedulePumpLocked();
                return;
            }
            job = this.queue.removeFirst();
            if (job.cancelled) {
                this.schedulePumpLocked();
                return;
            }
            attempt = new Attempt();
            this.active = job;
            job.activeAttempt = attempt;
            this.pushPacingLocked(this.minIntervalNanos);
        }

        this.executeJob(job, attempt);
    }

    private <T> void executeJob(Job<T> job, Attempt attempt) {
        T result = null;
        Throwable failure = null;
        Instant checked = null;
        Instant expires = null;
        boolean retry = false;

        try {
            RawResponse raw = this.transport.execute(job.uri, attempt);
            if (raw == null || attempt.isCancelled() || this.closed) {
                return;
            }

            int status = raw.statusCode();
            checked = raw.checkedAt();
            if (status == 429 || (status >= 500 && status <= 599)) {
                job.attempts++;
                long waitNanos = HttpCachePolicy.retryDelayNanos(
                    raw.headers(), checked, job.attempts, this.retryBaseNanos, this.maxCooldown);
                synchronized (this) {
                    this.pushPacingLocked(waitNanos);
                }
                retry = job.attempts < this.maxAttempts && waitNanos <= this.maxRetryWait.toNanos();
            }
            if (status != 200 && status != 204) {
                throw error(CoflnetException.Kind.HTTP, job.uri, status, "Coflnet HTTP " + status, null);
            }

            result = job.decoder.decode(raw, job.uri);
            expires = HttpCachePolicy.cacheExpiry(
                raw.headers(), raw.requestTime(), checked, this.defaultTtlSeconds, this.maxTtlSeconds);
        } catch (CoflnetException exception) {
            failure = exception;
        } catch (AttemptTimeoutException exception) {
            if (!attempt.isCancelled() && !this.closed) {
                failure = error(CoflnetException.Kind.TIMEOUT, job.uri, 0, "Coflnet request timed out",
                    exception.getCause());
                retry = this.scheduleRetryAfterError(job);
            }
        } catch (CancellationException exception) {
            if (attempt.isTimedOut() && !attempt.isCancelled() && !this.closed) {
                failure = error(CoflnetException.Kind.TIMEOUT, job.uri, 0, "Coflnet request timed out", exception);
                retry = this.scheduleRetryAfterError(job);
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            if (!attempt.isCancelled() && !this.closed) {
                failure = error(CoflnetException.Kind.TRANSPORT, job.uri, 0, "Coflnet request interrupted", exception);
            }
        } catch (ExecutionException exception) {
            Throwable cause = unwrapCause(exception.getCause());
            if (cause instanceof BodyLimitExceededException) {
                failure = error(CoflnetException.Kind.BODY_LIMIT, job.uri, 200, "Response exceeds body limit", cause);
            } else if (attempt.isCancelled() || this.closed) {
                failure = null;
            } else if (attempt.isTimedOut() || cause instanceof HttpTimeoutException) {
                failure = error(CoflnetException.Kind.TIMEOUT, job.uri, 0, "Coflnet request timed out", cause);
                retry = this.scheduleRetryAfterError(job);
            } else {
                failure = error(CoflnetException.Kind.TRANSPORT, job.uri, 0, "Coflnet transport failure", cause);
                retry = this.scheduleRetryAfterError(job);
            }
        } catch (RuntimeException exception) {
            failure = error(CoflnetException.Kind.PARSING, job.uri, 0, "Invalid Coflnet response", exception);
        } finally {
            attempt.retire();

            List<CoflnetRequest<T>> toComplete = List.of();
            synchronized (this) {
                if (job.activeAttempt == attempt) {
                    job.activeAttempt = null;
                }
                this.active = null;
                if (!job.cancelled && !this.closed) {
                    if (retry) {
                        this.queue.addFirst(job);
                    } else {
                        this.inFlight.remove(job.uri, job);
                        if (failure == null && result != null && checked != null) {
                            if (expires != null && expires.isAfter(checked)) {
                                job.cache.put(job.uri, result, expires);
                            } else {
                                job.cache.evict(job.uri);
                            }
                        }
                        toComplete = List.copyOf(job.subscribers);
                        job.subscribers.clear();
                    }
                }
                this.schedulePumpLocked();
            }

            if (!toComplete.isEmpty()) {
                if (failure != null) {
                    Throwable failed = failure;
                    this.dispatchCompletions(toComplete, subscriber -> subscriber.fail(failed));
                } else if (result != null) {
                    T completed = result;
                    this.dispatchCompletions(toComplete, subscriber -> subscriber.succeed(completed));
                } else {
                    var failed = error(
                        CoflnetException.Kind.TRANSPORT,
                        job.uri,
                        0,
                        "Coflnet request ended without a response",
                        null);
                    this.dispatchCompletions(toComplete, subscriber -> subscriber.fail(failed));
                }
            }
        }
    }

    private boolean scheduleRetryAfterError(Job<?> job) {
        job.attempts++;
        if (job.attempts >= this.maxAttempts) {
            return false;
        }
        long delay = HttpCachePolicy.backoffNanos(job.attempts, this.retryBaseNanos);
        synchronized (this) {
            this.pushPacingLocked(delay);
        }
        return delay <= this.maxRetryWait.toNanos();
    }

    private <T> void dispatchCompletions(
        List<CoflnetRequest<T>> subscribers,
        Consumer<CoflnetRequest<T>> action
    ) {
        for (var subscriber : subscribers) {
            Runnable deliver = () -> action.accept(subscriber);
            try {
                this.callbacks.execute(deliver);
            } catch (RejectedExecutionException _) {
                deliver.run();
            }
        }
    }

    @Override
    public void close() {
        List<Attempt> attemptsToAbort = new ArrayList<>();
        List<PendingFailure> toFail = new ArrayList<>();

        synchronized (this) {
            if (this.closed) {
                return;
            }
            this.closed = true;
            if (this.active != null) {
                this.active.cancelled = true;
                if (this.active.activeAttempt != null) {
                    attemptsToAbort.add(this.active.activeAttempt);
                }
            }
            for (Job<?> job : List.copyOf(this.inFlight.values())) {
                job.cancelled = true;
                if (job.activeAttempt != null) {
                    attemptsToAbort.add(job.activeAttempt);
                }
                for (var subscriber : List.copyOf(job.subscribers)) {
                    toFail.add(new PendingFailure(subscriber, job.uri));
                }
                job.subscribers.clear();
            }
            this.inFlight.clear();
            this.queue.clear();
            for (var clearCache : this.clearCachesOnClose) {
                clearCache.run();
            }
        }

        for (var attempt : attemptsToAbort) {
            attempt.cancel();
        }

        this.transport.close();
        this.worker.shutdownNow();

        for (var pending : toFail) {
            Runnable failOne = () -> pending.request().fail(error(
                CoflnetException.Kind.CLOSED, pending.uri(), 0, "Client is closed", null));
            try {
                this.callbacks.execute(failOne);
            } catch (RejectedExecutionException _) {
                failOne.run();
            }
        }
        this.callbacks.shutdown();
    }

    private static Throwable unwrapCause(@Nullable Throwable cause) {
        Throwable current = cause;
        while (current instanceof ExecutionException && current.getCause() != null) {
            current = current.getCause();
        }
        return current == null ? new IOException("Unknown HTTP failure") : current;
    }

    private static CoflnetException error(
        CoflnetException.Kind kind,
        URI uri,
        int status,
        String message,
        @Nullable Throwable cause
    ) {
        return new CoflnetException(kind, uri, status, message, cause);
    }

    @FunctionalInterface
    interface ResponseDecoder<T> {
        T decode(RawResponse raw, URI uri);
    }

    interface ResponseCache<T> {
        @Nullable
        CachedValue<T> get(URI uri);

        void put(URI uri, T value, Instant expires);

        void evict(URI uri);
    }

    record CachedValue<T>(T value, Instant expires) {}

    private record PendingFailure(CoflnetRequest<?> request, URI uri) {}

    private static final class Job<T> {
        private final URI uri;
        private final Class<T> payloadType;
        private final ResponseDecoder<T> decoder;
        private final ResponseCache<T> cache;
        private final List<CoflnetRequest<T>> subscribers = new ArrayList<>();
        private volatile boolean cancelled;
        private @Nullable Attempt activeAttempt;
        private int attempts;

        private Job(URI uri, Class<T> payloadType, ResponseDecoder<T> decoder, ResponseCache<T> cache) {
            this.uri = uri;
            this.payloadType = payloadType;
            this.decoder = decoder;
            this.cache = cache;
        }

        @SuppressWarnings("unchecked")
        private <U> Job<U> typed(Class<U> requestedType) {
            if (this.payloadType != requestedType) {
                throw new IllegalStateException(
                    "In-flight URI " + this.uri + " expects " + this.payloadType.getName()
                        + ", not " + requestedType.getName());
            }
            return (Job<U>) this;
        }
    }
}
