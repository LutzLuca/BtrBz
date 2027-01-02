package com.github.lutzluca.btrbz.data;

import com.github.lutzluca.btrbz.data.BazaarData.MarketSnapshot;
import com.github.lutzluca.btrbz.data.BazaarMarketParser.ParsedMarketReply;
import com.github.lutzluca.btrbz.data.BoundedHttpClient.HttpStatusException;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import lombok.extern.slf4j.Slf4j;
import net.minecraft.client.Minecraft;

/**
 * Owns polling and health clocks on its worker, with guarded publication on the client thread.
 * Unavailability observations may repeat; lifecycle owners handle them idempotently.
 */
@Slf4j
public final class BazaarPoller implements AutoCloseable {
    private static final long NORMAL_INTERVAL_MS = 20_000;
    private static final long MAX_RETRY_MS = 60_000;
    private static final long FAILURE_GRACE_MS = 120_000;
    private static final long SOURCE_AGE_MS = 120_000;
    private static final long WARNING_MS = 300_000;

    private final Consumer<MarketReply> onReply;
    private final Runnable onUnavailable;
    private final Runnable onFailedRequests;
    private final Runnable onFrozenSource;
    private final MarketFetcher fetcher;
    private final ScheduledExecutorService scheduler;
    private final Consumer<Runnable> clientExecutor;
    private final LongSupplier clock;

    private volatile boolean running;
    private final AtomicLong generation = new AtomicLong();
    private volatile long latestSourceTime = -1;
    private volatile boolean unavailable;
    private final AtomicLong failureEpisode = new AtomicLong();
    private volatile long failureStartedAt = -1;
    private final AtomicLong frozenEpisode = new AtomicLong();
    private volatile FrozenWarningSource deliveredFrozenWarning;
    // Remaining worker-owned state.
    private ScheduledFuture<?> scheduledFetch;
    private ScheduledFuture<?> sourceExpiry;
    private ScheduledFuture<?> failureGrace;
    private ScheduledFuture<?> failureWarning;
    private ScheduledFuture<?> frozenWarning;
    private CompletableFuture<ParsedMarketReply> inFlight;
    private int failedRequests;
    private int unchangedRetries;
    private long publicationStartedAt = -1;
    private boolean frozenWarningIssued;
    // These fields are only read/written while delivering on the client.
    private long clientRun = -1;
    private long clientSourceTime = -1;

    interface MarketFetcher extends AutoCloseable {
        CompletableFuture<ParsedMarketReply> fetch();

        void abortCurrentRequest();

        @Override
        void close();
    }

    public BazaarPoller(
        Consumer<MarketReply> onReply,
        Runnable onUnavailable,
        Runnable onFailedRequests,
        Runnable onFrozenSource,
        BoundedHttpClient httpClient
    ) {
        this(
            onReply,
            onUnavailable,
            onFailedRequests,
            onFrozenSource,
            new BazaarMarketClient(httpClient));
    }

    public BazaarPoller(
        Consumer<MarketReply> onReply,
        Runnable onUnavailable,
        Runnable onFailedRequests,
        Runnable onFrozenSource
    ) {
        this(onReply, onUnavailable, onFailedRequests, onFrozenSource, new BazaarMarketClient());
    }

    private BazaarPoller(
        Consumer<MarketReply> onReply,
        Runnable onUnavailable,
        Runnable onFailedRequests,
        Runnable onFrozenSource,
        MarketFetcher fetcher
    ) {
        this(onReply, onUnavailable, onFailedRequests, onFrozenSource, fetcher,
            Executors.newSingleThreadScheduledExecutor(task -> {
                var thread = new Thread(task, "bazaar-poller");
                thread.setDaemon(true);
                return thread;
            }), task -> Minecraft.getInstance().execute(task), System::currentTimeMillis);
    }

    BazaarPoller(
        Consumer<MarketReply> onReply,
        Runnable onUnavailable,
        Runnable onFailedRequests,
        Runnable onFrozenSource,
        MarketFetcher fetcher,
        ScheduledExecutorService scheduler,
        Consumer<Runnable> clientExecutor,
        LongSupplier clock
    ) {
        this.onReply = Objects.requireNonNull(onReply);
        this.onUnavailable = Objects.requireNonNull(onUnavailable);
        this.onFailedRequests = Objects.requireNonNull(onFailedRequests);
        this.onFrozenSource = Objects.requireNonNull(onFrozenSource);
        this.fetcher = Objects.requireNonNull(fetcher);
        this.scheduler = Objects.requireNonNull(scheduler);
        this.clientExecutor = Objects.requireNonNull(clientExecutor);
        this.clock = Objects.requireNonNull(clock);
    }

    public void start() {
        if (this.running || this.scheduler.isShutdown()) {
            return;
        }
        this.running = true;
        long run = this.generation.incrementAndGet();
        this.execute(() -> {
            if (!this.isCurrent(run)) {
                return;
            }
            this.cancelPendingWork();
            this.latestSourceTime = -1;
            this.publicationStartedAt = -1;
            this.failedRequests = 0;
            this.unchangedRetries = 0;
            this.failureStartedAt = -1;
            this.unavailable = false;
            this.failureEpisode.incrementAndGet();
            this.frozenEpisode.incrementAndGet();
            this.frozenWarningIssued = false;
            this.fetch(run);
        });
    }

    public void stop() {
        this.running = false;
        this.generation.incrementAndGet();
        this.fetcher.abortCurrentRequest();
        this.execute(this::cancelPendingWork);
    }

    private boolean isCurrent(long run) {
        return this.running && this.generation.get() == run;
    }

    private void execute(Runnable task) {
        try {
            this.scheduler.execute(task);
        } catch (RejectedExecutionException error) {
            if (!this.scheduler.isShutdown()) {
                throw error;
            }
        }
    }

    private ScheduledFuture<?> schedule(long run, long delayMs, Runnable task) {
        if (!this.isCurrent(run)) {
            return null;
        }
        try {
            return this.scheduler.schedule(() -> {
                if (this.isCurrent(run)) {
                    task.run();
                }
            }, Math.max(0, delayMs), TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException error) {
            if (!this.scheduler.isShutdown()) {
                throw error;
            }
            return null;
        }
    }

    private void scheduleFetch(long run, long delayMs) {
        this.scheduledFetch = this.schedule(run, delayMs, () -> {
            this.scheduledFetch = null;
            this.fetch(run);
        });
    }

    private void fetch(long run) {
        if (!this.isCurrent(run)) {
            return;
        }
        CompletableFuture<ParsedMarketReply> request;
        try {
            request = this.fetcher.fetch();
        } catch (RuntimeException error) {
            this.failed(run, error);
            return;
        }
        if (!this.isCurrent(run)) {
            // Stop may have run before the transport admitted its physical HTTP request.
            this.fetcher.abortCurrentRequest();
            if (request != null) {
                request.cancel(true);
            }
            return;
        }
        if (request == null) {
            this.failed(run, new IllegalStateException("Bazaar request is null"));
            return;
        }
        this.inFlight = request;
        var _ = request.whenComplete((reply, error) -> this.execute(() -> {
            if (!this.isCurrent(run) || this.inFlight != request) {
                return;
            }
            this.inFlight = null;
            if (error != null) {
                this.failed(run, error);
            } else {
                this.process(run, reply);
            }
        }));
    }

    private void process(long run, ParsedMarketReply reply) {
        try {
            if (reply == null || reply.snapshot() == null) {
                throw new IllegalArgumentException("Bazaar reply is null");
            }
            long sourceTime = reply.lastUpdated();
            MarketSnapshot snapshot = reply.snapshot();
            if (sourceTime <= 0 || !snapshot.available()) {
                throw new IllegalArgumentException("Bazaar reply has no valid source timestamp/products");
            }
            this.succeeded();
            boolean sourceAdvanced = sourceTime > this.latestSourceTime;
            if (sourceAdvanced) {
                this.unchangedRetries = 0;
                this.latestSourceTime = sourceTime;
                this.publicationStartedAt = this.clock.getAsLong();
                this.frozenEpisode.incrementAndGet();
                this.frozenWarningIssued = false;
                cancel(this.frozenWarning);
                this.frozenWarning = null;
                cancel(this.sourceExpiry);
                this.sourceExpiry = this.schedule(run, sourceTime + SOURCE_AGE_MS - this.clock.getAsLong(), () -> {
                    this.sourceExpiry = null;
                    this.markUnavailable(run);
                });
            }
            if (sourceTime == this.latestSourceTime) {
                if (this.usable(sourceTime)) {
                    this.unavailable = false;
                    this.deliverCandidate(run, sourceTime, snapshot);
                } else {
                    this.markUnavailable(run);
                }
            }
            this.scheduleFrozenWarning(run);
            long interval = NORMAL_INTERVAL_MS + ThreadLocalRandom.current().nextLong(500, 750);
            long delay = sourceTime + interval - this.clock.getAsLong();
            if (!sourceAdvanced && this.usable(this.latestSourceTime)) {
                // Back off on a still-usable source, then keep checking at a bounded cadence.
                long retryDelay = 250L << this.unchangedRetries;
                this.unchangedRetries = Math.min(this.unchangedRetries + 1, 4);
                this.scheduleFetch(run, retryDelay);
            } else {
                // Expired sources use the normal interval and existing outage timers.
                this.scheduleFetch(run, sourceAdvanced && delay > 0 ? delay : interval);
            }
        } catch (RuntimeException error) {
            this.failed(run, error);
        }
    }

    private boolean usable(long sourceTime) {
        return this.clock.getAsLong() - sourceTime < SOURCE_AGE_MS;
    }

    private void resetClientRun(long run) {
        if (this.clientRun != run) {
            this.clientRun = run;
            this.clientSourceTime = -1;
        }
    }

    private void deliverCandidate(long run, long sourceTime, MarketSnapshot snapshot) {
        this.dispatch(() -> {
            if (!this.isCurrent(run) || sourceTime != this.latestSourceTime) {
                return;
            }
            if (!this.usable(sourceTime)) {
                this.onUnavailable.run();
                return;
            }
            if (this.unavailable) {
                return;
            }
            this.resetClientRun(run);
            boolean advanced = sourceTime > this.clientSourceTime;
            this.clientSourceTime = sourceTime;
            // Recovery accepts an unchanged usable source even when ordinary publication would skip it.
            this.onReply.accept(new MarketReply(snapshot, advanced));
        });
    }

    private void markUnavailable(long run) {
        if (this.unavailable) {
            return;
        }
        this.unavailable = true;
        this.dispatch(() -> {
            if (this.isCurrent(run) && this.unavailable) {
                this.onUnavailable.run();
            }
        });
    }

    private void succeeded() {
        this.failedRequests = 0;
        this.failureStartedAt = -1;
        this.failureEpisode.incrementAndGet();
        cancel(this.failureGrace);
        cancel(this.failureWarning);
        this.failureGrace = null;
        this.failureWarning = null;
    }

    private void failed(long run, Throwable error) {
        if (!this.isCurrent(run)) {
            return;
        }
        if (this.failureStartedAt < 0) {
            this.failureStartedAt = this.clock.getAsLong();
            long episode = this.failureEpisode.incrementAndGet();
            this.frozenEpisode.incrementAndGet();
            cancel(this.frozenWarning);
            this.frozenWarning = null;
            this.frozenWarningIssued = new FrozenWarningSource(run, this.latestSourceTime)
                .equals(this.deliveredFrozenWarning);
            this.failureGrace = this.schedule(run, FAILURE_GRACE_MS, () -> {
                this.failureGrace = null;
                if (this.failureStartedAt >= 0 && episode == this.failureEpisode.get()) {
                    this.markUnavailable(run);
                }
            });
            this.failureWarning = this.schedule(run, WARNING_MS, () -> {
                this.failureWarning = null;
                this.dispatch(() -> {
                    if (this.isCurrent(run) && this.failureStartedAt >= 0 && episode == this.failureEpisode.get()) {
                        this.onFailedRequests.run();
                    }
                });
            });
            log.warn("Bazaar polling failed; retrying automatically", error);
        } else {
            log.debug("Bazaar retry failed: {}", error.toString());
        }
        this.failedRequests = Math.min(this.failedRequests + 1, 7);
        long base = Math.min(MAX_RETRY_MS, 1_000L << (this.failedRequests - 1));
        long delay = Math.min(MAX_RETRY_MS, base + ThreadLocalRandom.current().nextLong(Math.max(1, base / 5)));
        var cause = error;
        while ((cause instanceof CompletionException || cause instanceof ExecutionException)
            && cause.getCause() != null) {
            cause = cause.getCause();
        }
        if (cause instanceof HttpStatusException status) {
            if (status.statusCode() == 429) {
                delay = MAX_RETRY_MS;
            } else if (status.statusCode() == 503) {
                delay = Math.max(delay, 5_000);
            }
        }
        this.scheduleFetch(run, delay);
    }

    private void scheduleFrozenWarning(long run) {
        if (this.frozenWarningIssued || this.frozenWarning != null || this.publicationStartedAt < 0) {
            return;
        }
        long episode = this.frozenEpisode.get();
        var source = new FrozenWarningSource(run, this.latestSourceTime);
        this.frozenWarning = this.schedule(run, this.publicationStartedAt + WARNING_MS - this.clock.getAsLong(), () -> {
            this.frozenWarning = null;
            if (episode != this.frozenEpisode.get() || this.failureStartedAt >= 0) {
                return;
            }
            this.frozenWarningIssued = true;
            this.dispatch(() -> {
                if (this.isCurrent(run) && episode == this.frozenEpisode.get() && this.failureStartedAt < 0) {
                    // A newer source can arrive after the guard, so retain the acknowledged source identity.
                    this.deliveredFrozenWarning = source;
                    this.onFrozenSource.run();
                }
            });
        });
    }

    private void dispatch(Runnable task) {
        try {
            this.clientExecutor.accept(task);
        } catch (RuntimeException error) {
            log.error("Could not dispatch Bazaar observation", error);
        }
    }

    private static void cancel(ScheduledFuture<?> task) {
        if (task != null) {
            task.cancel(false);
        }
    }

    private void cancelPendingWork() {
        cancel(this.scheduledFetch);
        cancel(this.sourceExpiry);
        cancel(this.failureGrace);
        cancel(this.failureWarning);
        cancel(this.frozenWarning);
        this.scheduledFetch = null;
        this.sourceExpiry = null;
        this.failureGrace = null;
        this.failureWarning = null;
        this.frozenWarning = null;
        if (this.inFlight != null) {
            this.fetcher.abortCurrentRequest();
            this.inFlight.cancel(true);
            this.inFlight = null;
        }
    }

    @Override
    public void close() {
        this.running = false;
        this.generation.incrementAndGet();
        try {
            this.fetcher.close();
        } finally {
            this.scheduler.shutdownNow();
        }
    }

    public record MarketReply(MarketSnapshot snapshot, boolean advanced) {}

    private record FrozenWarningSource(long run, long sourceTime) {}
}
