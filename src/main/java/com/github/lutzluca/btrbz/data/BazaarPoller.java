package com.github.lutzluca.btrbz.data;

import com.github.lutzluca.btrbz.data.BazaarData.MarketSnapshot;
import com.github.lutzluca.btrbz.data.BazaarMarketClient.FetchResult;
import com.github.lutzluca.btrbz.data.BazaarMarketClient.ResponseMetadata;
import com.github.lutzluca.btrbz.data.BazaarMarketParser.ParsedMarketReply;
import com.github.lutzluca.btrbz.data.BoundedHttpClient.HttpStatusException;
import com.github.lutzluca.btrbz.data.ServerClockCalibrator.UpdateOutcome;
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
import org.jspecify.annotations.Nullable;

/**
 * Owns polling and health clocks on its worker, with guarded publication on the client thread.
 * Uses conditional GET ({@code If-Modified-Since}) and a monotonic, HTTP-Date-calibrated server
 * clock so polling cadence and staleness checks stay accurate regardless of local PC clock skew.
 */
@Slf4j
public final class BazaarPoller implements AutoCloseable {
    private static final long MONOTONIC_ORIGIN_NANOS = System.nanoTime();
    private static final long NORMAL_INTERVAL_MS = 20_000;
    private static final long MAX_RETRY_MS = 60_000;
    private static final long FAILURE_GRACE_MS = 120_000;
    private static final long SOURCE_AGE_MS = 120_000;
    private static final long WARNING_MS = 300_000;
    private static final long MAX_DATE_BEHIND_SOURCE_MS = 5_000;
    private static final long MAX_FUTURE_SOURCE_MS = 60_000;
    private static final long MAX_INITIAL_CALIBRATION_AGE_SECONDS = 25;
    private static final long UNCONDITIONAL_VERIFY_INTERVAL_MS = 60_000;

    private final Consumer<MarketReply> onReply;
    private final Runnable onUnavailable;
    private final Runnable onFailedRequests;
    private final Runnable onFrozenSource;
    private final MarketFetcher fetcher;
    private final ScheduledExecutorService scheduler;
    private final Consumer<Runnable> clientExecutor;
    private final LongSupplier monotonicClock;
    private final LongSupplier wallClock;

    private volatile boolean running;
    private final AtomicLong generation = new AtomicLong();
    private volatile @Nullable PublishedSource publishedSource;
    private volatile boolean unavailable;
    private final AtomicLong failureEpisode = new AtomicLong();
    private volatile boolean inFailureEpisode;
    private final AtomicLong frozenEpisode = new AtomicLong();
    private volatile @Nullable FrozenWarningSource deliveredFrozenWarning;
    // Remaining worker-owned state.
    private final ServerClockCalibrator clockCalibrator = new ServerClockCalibrator();
    private @Nullable ScheduledFuture<?> scheduledFetch;
    private @Nullable ScheduledFuture<?> sourceExpiry;
    private @Nullable ScheduledFuture<?> failureGrace;
    private @Nullable ScheduledFuture<?> failureWarning;
    private @Nullable ScheduledFuture<?> frozenWarning;
    private @Nullable CompletableFuture<FetchResult> inFlight;
    private long latestSourceTime = -1;
    private long latestSourceExpiryMono = Long.MIN_VALUE;
    private @Nullable MarketSnapshot retainedSnapshot;
    private @Nullable String lastModified;
    private @Nullable Long lastModifiedEpochMs;
    private boolean hasUnconditionalVerifyDue;
    private long unconditionalVerifyDueMono;
    private int failedRequests;
    private int unchangedRetries;
    private boolean hasPublicationStart;
    private long publicationStartedAtMono;
    private boolean frozenWarningIssued;
    // These fields are only read/written while delivering on the client.
    private long clientRun = -1;
    private long clientSourceTime = -1;

    interface MarketFetcher extends AutoCloseable {
        CompletableFuture<FetchResult> fetch(@Nullable String ifModifiedSince);

        void abortCurrentRequest();

        @Override
        void close();
    }

    static long monotonicMillis() {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - MONOTONIC_ORIGIN_NANOS);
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
            new BazaarMarketClient(httpClient, BazaarPoller::monotonicMillis));
    }

    public BazaarPoller(
        Consumer<MarketReply> onReply,
        Runnable onUnavailable,
        Runnable onFailedRequests,
        Runnable onFrozenSource
    ) {
        this(
            onReply,
            onUnavailable,
            onFailedRequests,
            onFrozenSource,
            new BazaarMarketClient(BazaarPoller::monotonicMillis));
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
            }), task -> Minecraft.getInstance().execute(task), BazaarPoller::monotonicMillis,
            System::currentTimeMillis);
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
        this(onReply, onUnavailable, onFailedRequests, onFrozenSource, fetcher, scheduler, clientExecutor, clock,
            clock);
    }

    BazaarPoller(
        Consumer<MarketReply> onReply,
        Runnable onUnavailable,
        Runnable onFailedRequests,
        Runnable onFrozenSource,
        MarketFetcher fetcher,
        ScheduledExecutorService scheduler,
        Consumer<Runnable> clientExecutor,
        LongSupplier monotonicClock,
        LongSupplier wallClock
    ) {
        this.onReply = Objects.requireNonNull(onReply);
        this.onUnavailable = Objects.requireNonNull(onUnavailable);
        this.onFailedRequests = Objects.requireNonNull(onFailedRequests);
        this.onFrozenSource = Objects.requireNonNull(onFrozenSource);
        this.fetcher = Objects.requireNonNull(fetcher);
        this.scheduler = Objects.requireNonNull(scheduler);
        this.clientExecutor = Objects.requireNonNull(clientExecutor);
        this.monotonicClock = Objects.requireNonNull(monotonicClock);
        this.wallClock = Objects.requireNonNull(wallClock);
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
            this.latestSourceExpiryMono = Long.MIN_VALUE;
            this.publishedSource = null;
            this.retainedSnapshot = null;
            this.lastModified = null;
            this.lastModifiedEpochMs = null;
            this.hasUnconditionalVerifyDue = false;
            this.unconditionalVerifyDueMono = 0;
            this.hasPublicationStart = false;
            this.publicationStartedAtMono = 0;
            this.clockCalibrator.reset();
            this.failedRequests = 0;
            this.unchangedRetries = 0;
            this.inFailureEpisode = false;
            this.unavailable = false;
            this.failureEpisode.incrementAndGet();
            this.frozenEpisode.incrementAndGet();
            this.frozenWarningIssued = false;
            this.fetch(run);
        });
    }

    public void stop() {
        this.running = false;
        long stoppedGen = this.generation.incrementAndGet();
        this.fetcher.abortCurrentRequest();
        this.execute(() -> {
            if (this.generation.get() == stoppedGen) {
                this.cancelPendingWork();
            }
        });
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

    private @Nullable ScheduledFuture<?> schedule(long run, long delayMs, Runnable task) {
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
        long nowMono = this.monotonicClock.getAsLong();
        String validator = this.selectValidator(nowMono);
        boolean sentConditional = validator != null;
        CompletableFuture<FetchResult> request;
        try {
            request = this.fetcher.fetch(validator);
        } catch (RuntimeException error) {
            this.failed(run, error, sentConditional);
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
            this.failed(run, new IllegalStateException("Bazaar request is null"), sentConditional);
            return;
        }
        this.inFlight = request;
        var _ = request.whenComplete((result, error) -> this.execute(() -> {
            if (!this.isCurrent(run) || this.inFlight != request) {
                return;
            }
            this.inFlight = null;
            if (error != null) {
                this.failed(run, error, sentConditional);
            } else {
                this.process(run, result, sentConditional);
            }
        }));
    }

    private @Nullable String selectValidator(long nowMono) {
        if (this.lastModified == null || this.latestSourceTime <= 0) {
            return null;
        }
        if (this.hasUnconditionalVerifyDue && nowMono >= this.unconditionalVerifyDueMono) {
            // Keep verification due until a 200 actually succeeds so failed probes retry unconditionally.
            return null;
        }
        return this.lastModified;
    }

    private void process(long run, @Nullable FetchResult result, boolean sentConditional) {
        try {
            if (result == null) {
                throw new IllegalArgumentException("Bazaar fetch result is null");
            }
            switch (result) {
                case FetchResult.Modified modified -> this.processModified(run, modified);
                case FetchResult.NotModified notModified ->
                    this.processNotModified(run, notModified.metadata(), sentConditional);
            }
        } catch (RuntimeException error) {
            this.failed(run, error, sentConditional);
        }
    }

    private void processModified(long run, FetchResult.Modified modified) {
        ParsedMarketReply reply = modified.reply();
        if (reply == null || reply.snapshot() == null) {
            throw new IllegalArgumentException("Bazaar reply is null");
        }
        long sourceTime = reply.lastUpdated();
        MarketSnapshot snapshot = reply.snapshot();
        if (sourceTime <= 0 || !snapshot.available()) {
            throw new IllegalArgumentException("Bazaar reply has no valid source timestamp/products");
        }

        long nowMono = this.monotonicClock.getAsLong();
        ResponseMetadata metadata = modified.metadata();
        Long serverRefMs = this.trustworthyServerReferenceMs(metadata, nowMono);
        if (serverRefMs != null && sourceTime > serverRefMs + MAX_FUTURE_SOURCE_MS) {
            throw new IllegalArgumentException("Bazaar source timestamp is implausibly far in the future");
        }

        UpdateOutcome clockOutcome = this.recordServerClock(metadata, sourceTime);
        this.succeeded();
        this.hasUnconditionalVerifyDue = false;

        boolean sourceAdvanced = sourceTime > this.latestSourceTime;
        if (sourceAdvanced) {
            this.unchangedRetries = 0;
            this.latestSourceTime = sourceTime;
            this.hasPublicationStart = true;
            this.publicationStartedAtMono = nowMono;
            this.adoptValidatorIfPlausible(metadata, nowMono);
            this.frozenEpisode.incrementAndGet();
            this.frozenWarningIssued = false;
            cancel(this.frozenWarning);
            this.frozenWarning = null;
            long expiryMono = this.computeExpiryMono(sourceTime, metadata.ageSeconds(), nowMono);
            this.setLatestExpiry(run, sourceTime, expiryMono, nowMono, snapshot);
        } else {
            this.reconcileExistingExpiry(run, clockOutcome, metadata, nowMono);
            if (sourceTime == this.latestSourceTime) {
                this.adoptValidatorIfPlausible(metadata, nowMono);
                this.retainedSnapshot = this.isLatestUsable(nowMono) ? snapshot : null;
            }
        }

        if (sourceTime == this.latestSourceTime) {
            if (this.isLatestUsable(nowMono)) {
                this.unavailable = false;
                this.deliverCandidate(run, sourceTime, snapshot);
            } else {
                this.retainedSnapshot = null;
                this.markUnavailable(run);
            }
        }
        this.scheduleFrozenWarning(run, nowMono);
        this.scheduleNextFetch(run, sourceAdvanced, nowMono);
    }

    private void processNotModified(long run, ResponseMetadata metadata, boolean sentConditional) {
        if (!sentConditional || this.latestSourceTime <= 0) {
            this.clearValidator();
            throw new IllegalStateException("Unexpected HTTP 304 without an active validator");
        }
        long nowMono = this.monotonicClock.getAsLong();
        UpdateOutcome clockOutcome = this.recordServerClock(metadata, this.latestSourceTime);
        this.succeeded();

        boolean needsUnconditionalRefetch = this.reconcileExistingExpiry(run, clockOutcome, metadata, nowMono);

        Long responseLastModified = metadata.lastModifiedEpochMs();
        boolean unexpectedlyNewerValidator = responseLastModified != null
            && this.lastModifiedEpochMs != null
            && responseLastModified > this.lastModifiedEpochMs;
        if (unexpectedlyNewerValidator || needsUnconditionalRefetch) {
            // Either a bodyless 304 advertised a newer validator, or first calibration revealed that
            // an already-evicted snapshot is actually still fresh; fetch unconditionally to obtain a body.
            this.clearValidator();
            if (!this.isLatestUsable(nowMono)) {
                this.retainedSnapshot = null;
                this.markUnavailable(run);
            }
            this.scheduleFrozenWarning(run, nowMono);
            this.scheduleFetch(run, 250L);
            return;
        }

        if (!this.hasUnconditionalVerifyDue) {
            this.hasUnconditionalVerifyDue = true;
            this.unconditionalVerifyDueMono = nowMono + UNCONDITIONAL_VERIFY_INTERVAL_MS;
        }

        if (this.isLatestUsable(nowMono) && this.retainedSnapshot != null) {
            this.unavailable = false;
            this.deliverCandidate(run, this.latestSourceTime, this.retainedSnapshot);
        } else {
            this.retainedSnapshot = null;
            this.markUnavailable(run);
        }
        this.scheduleFrozenWarning(run, nowMono);
        this.scheduleNextFetch(run, false, nowMono);
    }

    private @Nullable Long trustworthyServerReferenceMs(ResponseMetadata metadata, long nowMono) {
        if (this.clockCalibrator.isCalibrated()) {
            return this.clockCalibrator.estimatedServerNow(nowMono);
        }
        Long dateMs = metadata.serverDateEpochMs();
        if (dateMs == null) {
            return null;
        }
        if (isFrozenDateForAge(dateMs, metadata.lastModifiedEpochMs(), metadata.ageSeconds())) {
            return null;
        }
        return dateMs + 1_000L;
    }

    private void adoptValidatorIfPlausible(ResponseMetadata metadata, long nowMono) {
        String rawValidator = metadata.lastModified();
        Long validatorEpochMs = metadata.lastModifiedEpochMs();
        if (rawValidator == null || validatorEpochMs == null) {
            this.lastModified = null;
            this.lastModifiedEpochMs = null;
            return;
        }
        Long serverRefMs = this.trustworthyServerReferenceMs(metadata, nowMono);
        if (serverRefMs != null && validatorEpochMs > serverRefMs + MAX_FUTURE_SOURCE_MS) {
            this.lastModified = null;
            this.lastModifiedEpochMs = null;
            return;
        }
        this.lastModified = rawValidator;
        this.lastModifiedEpochMs = validatorEpochMs;
    }

    private UpdateOutcome recordServerClock(ResponseMetadata metadata, long referenceSourceTime) {
        Long dateMs = metadata.serverDateEpochMs();
        if (dateMs == null) {
            return UpdateOutcome.IGNORED;
        }
        if (referenceSourceTime > 0 && dateMs + MAX_DATE_BEHIND_SOURCE_MS < referenceSourceTime) {
            return UpdateOutcome.IGNORED;
        }
        Long ageSec = metadata.ageSeconds();
        Long ageRefMs = metadata.lastModifiedEpochMs() != null
            ? metadata.lastModifiedEpochMs()
            : (referenceSourceTime > 0 ? referenceSourceTime : null);
        if (isFrozenDateForAge(dateMs, ageRefMs, ageSec)) {
            return UpdateOutcome.IGNORED;
        }
        if (!this.clockCalibrator.isCalibrated()
            && ageSec != null
            && ageSec >= MAX_INITIAL_CALIBRATION_AGE_SECONDS) {
            // Avoid initializing the server clock from a heavily cached response whose Date may be stale.
            return UpdateOutcome.IGNORED;
        }
        boolean allowBackwardJump = ageSec == null || ageSec <= 1L;
        return this.clockCalibrator.record(
            metadata.sentAtMonoMs(), metadata.headersAtMonoMs(), dateMs, allowBackwardJump);
    }

    private static boolean isFrozenDateForAge(
        long dateMs,
        @Nullable Long ageReferenceMs,
        @Nullable Long ageSeconds
    ) {
        if (ageReferenceMs == null || ageReferenceMs <= 0L || ageSeconds == null || ageSeconds < 3L) {
            return false;
        }
        return dateMs - ageReferenceMs < (ageSeconds - 2L) * 1_000L;
    }

    private boolean reconcileExistingExpiry(
        long run,
        UpdateOutcome clockOutcome,
        ResponseMetadata metadata,
        long nowMono
    ) {
        if (this.latestSourceTime <= 0L) {
            return false;
        }
        long recomputedExpiryMono = this.computeExpiryMono(this.latestSourceTime, metadata.ageSeconds(), nowMono);
        if (clockOutcome == UpdateOutcome.INITIALIZED) {
            this.setLatestExpiry(run, this.latestSourceTime, recomputedExpiryMono, nowMono, this.retainedSnapshot);
            return nowMono < recomputedExpiryMono && this.retainedSnapshot == null;
        }
        if (clockOutcome == UpdateOutcome.DISCONTINUITY || recomputedExpiryMono < this.latestSourceExpiryMono) {
            if (recomputedExpiryMono < this.latestSourceExpiryMono) {
                this.setLatestExpiry(run, this.latestSourceTime, recomputedExpiryMono, nowMono, this.retainedSnapshot);
            }
        }
        return false;
    }

    private void setLatestExpiry(
        long run,
        long sourceTime,
        long expiryMono,
        long nowMono,
        @Nullable MarketSnapshot snapshot
    ) {
        this.latestSourceExpiryMono = expiryMono;
        this.publishedSource = new PublishedSource(run, sourceTime, expiryMono);
        cancel(this.sourceExpiry);
        this.sourceExpiry = null;
        if (nowMono < expiryMono) {
            this.retainedSnapshot = snapshot;
            this.sourceExpiry = this.schedule(run, expiryMono - nowMono, () -> {
                this.sourceExpiry = null;
                this.retainedSnapshot = null;
                this.markUnavailable(run);
            });
        } else {
            this.retainedSnapshot = null;
            this.markUnavailable(run);
        }
    }

    private long computeExpiryMono(long sourceTime, @Nullable Long ageSeconds, long nowMono) {
        long expiryMono;
        if (this.clockCalibrator.isCalibrated()) {
            expiryMono = sourceTime + SOURCE_AGE_MS - this.clockCalibrator.estimatedOffsetMs();
        } else {
            long wallRemainingMs = sourceTime + SOURCE_AGE_MS - this.wallClock.getAsLong();
            // Without a server clock, never grant more than SOURCE_AGE_MS of validity from receipt.
            expiryMono = nowMono + Math.min(SOURCE_AGE_MS, wallRemainingMs);
        }
        if (ageSeconds != null && ageSeconds > 0L) {
            long maxRemainingFromAgeMs = ageSeconds >= SOURCE_AGE_MS / 1_000L
                ? 0L
                : SOURCE_AGE_MS - (ageSeconds * 1_000L);
            expiryMono = Math.min(expiryMono, nowMono + maxRemainingFromAgeMs);
        }
        return expiryMono;
    }

    private long estimatedServerNow(long nowMono) {
        if (this.clockCalibrator.isCalibrated()) {
            return this.clockCalibrator.estimatedServerNow(nowMono);
        }
        return this.wallClock.getAsLong();
    }

    private boolean isLatestUsable(long nowMono) {
        return this.latestSourceTime > 0 && nowMono < this.latestSourceExpiryMono;
    }

    private void clearValidator() {
        this.lastModified = null;
        this.lastModifiedEpochMs = null;
        this.hasUnconditionalVerifyDue = false;
        this.unconditionalVerifyDueMono = 0;
    }

    private void scheduleNextFetch(long run, boolean sourceAdvanced, long nowMono) {
        long interval = NORMAL_INTERVAL_MS + ThreadLocalRandom.current().nextLong(500, 750);
        boolean stillUsable = this.isLatestUsable(nowMono);
        if (!sourceAdvanced && stillUsable) {
            // Back off on a still-usable source, then keep checking at a bounded cadence.
            this.scheduleUnchangedRetry(run);
            return;
        }
        if (sourceAdvanced && stillUsable) {
            long delay = this.latestSourceTime + interval - this.estimatedServerNow(nowMono);
            if (delay > 0) {
                this.scheduleFetch(run, Math.min(delay, interval + 1_000L));
            } else {
                // Newly accepted usable source is already past its nominal rotation; poll soon.
                this.scheduleUnchangedRetry(run);
            }
            return;
        }
        // Expired sources use the normal interval and existing outage timers.
        this.scheduleFetch(run, interval);
    }

    private void scheduleUnchangedRetry(long run) {
        long retryDelay = 250L << this.unchangedRetries;
        this.unchangedRetries = Math.min(this.unchangedRetries + 1, 4);
        this.scheduleFetch(run, retryDelay);
    }

    private void resetClientRun(long run) {
        if (this.clientRun != run) {
            this.clientRun = run;
            this.clientSourceTime = -1;
        }
    }

    private void deliverCandidate(long run, long sourceTime, MarketSnapshot snapshot) {
        this.dispatch(() -> {
            PublishedSource current = this.publishedSource;
            if (!this.isCurrent(run) || current == null
                || current.run() != run
                || current.sourceTime() != sourceTime) {
                return;
            }
            if (this.monotonicClock.getAsLong() >= current.expiryMono()) {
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
        this.inFailureEpisode = false;
        this.failureEpisode.incrementAndGet();
        cancel(this.failureGrace);
        cancel(this.failureWarning);
        this.failureGrace = null;
        this.failureWarning = null;
    }

    private void failed(long run, Throwable error, boolean sentConditional) {
        if (!this.isCurrent(run)) {
            return;
        }
        if (!this.inFailureEpisode) {
            this.inFailureEpisode = true;
            long episode = this.failureEpisode.incrementAndGet();
            this.frozenEpisode.incrementAndGet();
            cancel(this.frozenWarning);
            this.frozenWarning = null;
            this.frozenWarningIssued = new FrozenWarningSource(run, this.latestSourceTime)
                .equals(this.deliveredFrozenWarning);
            this.failureGrace = this.schedule(run, FAILURE_GRACE_MS, () -> {
                this.failureGrace = null;
                if (this.inFailureEpisode && episode == this.failureEpisode.get()) {
                    this.markUnavailable(run);
                }
            });
            this.failureWarning = this.schedule(run, WARNING_MS, () -> {
                this.failureWarning = null;
                this.dispatch(() -> {
                    if (this.isCurrent(run) && this.inFailureEpisode && episode == this.failureEpisode.get()) {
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
            if (sentConditional && status.statusCode() >= 400
                && status.statusCode() < 500
                && status.statusCode() != 429) {
                // Intermediary rejected the conditional header (for example 400 or 412); fall back unconditionally.
                this.clearValidator();
            }
            if (status.statusCode() == 429) {
                delay = MAX_RETRY_MS;
            } else if (status.statusCode() == 503) {
                delay = Math.max(delay, 5_000);
            }
        }
        this.scheduleFetch(run, delay);
    }

    private void scheduleFrozenWarning(long run, long nowMono) {
        if (this.frozenWarningIssued || this.frozenWarning != null || !this.hasPublicationStart) {
            return;
        }
        long episode = this.frozenEpisode.get();
        var source = new FrozenWarningSource(run, this.latestSourceTime);
        long remainingMs = this.publicationStartedAtMono + WARNING_MS - nowMono;
        this.frozenWarning = this.schedule(run, remainingMs, () -> {
            this.frozenWarning = null;
            if (episode != this.frozenEpisode.get() || this.inFailureEpisode) {
                return;
            }
            this.frozenWarningIssued = true;
            this.dispatch(() -> {
                if (this.isCurrent(run) && episode == this.frozenEpisode.get() && !this.inFailureEpisode) {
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

    private static void cancel(@Nullable ScheduledFuture<?> task) {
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
        this.retainedSnapshot = null;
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

    private record PublishedSource(long run, long sourceTime, long expiryMono) {}

    private record FrozenWarningSource(long run, long sourceTime) {}
}
