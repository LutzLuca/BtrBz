package com.github.lutzluca.btrbz.data.neu;

import com.github.lutzluca.btrbz.cache.CacheToken;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import lombok.Getter;
import lombok.experimental.Accessors;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;

/**
 * Owns the local NotEnoughUpdates crafting, Forge, and NPC shop index.
 * Shares {@link NeuRepositoryClient} with Bazaar conversions, persists last-good disk state,
 * performs all I/O and parsing off the client thread, and runs independently of Bazaar hibernation.
 */
@Slf4j
public final class NeuIndexService implements AutoCloseable {

    static final Duration REFRESH_TTL = Duration.ofHours(6);
    static final Duration MAX_FUTURE_CLOCK_SKEW = Duration.ofMinutes(5);
    static final Duration MIN_RETRY_DELAY = Duration.ofSeconds(30);
    static final Duration MAX_RETRY_DELAY = Duration.ofMinutes(15);

    private final NeuIndexStore store;
    private final NeuRepositoryClient repositoryClient;
    private final ScheduledExecutorService scheduler;
    private final Consumer<Runnable> clientExecutor;
    private final Clock clock;
    private final BooleanSupplier sessionRunning;

    @Getter
    @Accessors(fluent = true)
    private final CacheToken changes = CacheToken.named("neu.index");

    private final AtomicBoolean initialLoadQueued = new AtomicBoolean();
    private final AtomicBoolean refreshInFlight = new AtomicBoolean();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicReference<@Nullable InitialLoadResult> pendingInitialLoad = new AtomicReference<>();
    private final AtomicReference<@Nullable CompletedRefresh> pendingRefresh = new AtomicReference<>();
    private final AtomicReference<@Nullable ScheduledCheck> pendingScheduledCheck = new AtomicReference<>();

    private volatile NeuIndex currentIndex = NeuIndex.empty();
    private volatile @Nullable NeuIndex ioIndex;
    private volatile NeuIndexStatus.LoadSource activeLoadSource = NeuIndexStatus.LoadSource.Unavailable;
    private volatile Optional<String> lastFailure = Optional.empty();
    private volatile Optional<String> lastPersistFailure = Optional.empty();

    private boolean initialLoadCompleted;
    private int failedRefreshAttempts;
    private @Nullable ScheduledFuture<?> scheduledTask;

    public NeuIndexService(
        Path cacheDir,
        NeuRepositoryClient repositoryClient,
        Consumer<Runnable> clientExecutor,
        BooleanSupplier sessionRunning
    ) {
        this(
            cacheDir,
            repositoryClient,
            Executors.newSingleThreadScheduledExecutor(runnable -> {
                var thread = new Thread(runnable, "btrbz-neu-index");
                thread.setDaemon(true);
                return thread;
            }),
            clientExecutor,
            Clock.systemUTC(),
            sessionRunning);
    }

    public NeuIndexService(
        Path cacheDir,
        NeuRepositoryClient repositoryClient,
        ScheduledExecutorService scheduler,
        Consumer<Runnable> clientExecutor,
        Clock clock,
        BooleanSupplier sessionRunning
    ) {
        this.store = new NeuIndexStore(Objects.requireNonNull(cacheDir, "cacheDir"));
        this.repositoryClient = Objects.requireNonNull(repositoryClient, "repositoryClient");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.clientExecutor = Objects.requireNonNull(clientExecutor, "clientExecutor");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.sessionRunning = Objects.requireNonNull(sessionRunning, "sessionRunning");
    }

    public void loadCachedAsync() {
        if (this.closed.get() || !this.initialLoadQueued.compareAndSet(false, true)) {
            return;
        }
        if (!this.executeIo(() -> {
            if (this.closed.get()) {
                this.initialLoadQueued.set(false);
                return;
            }
            @Nullable
            NeuIndex loaded = null;
            try {
                loaded = this.store.load();
                if (loaded != null && this.ioIndex == null) {
                    this.ioIndex = loaded;
                }
            } catch (IOException err) {
                log.warn("Local NEU index cache unavailable: {}", err.getMessage());
            }

            var finalLoaded = loaded;
            this.pendingInitialLoad.set(new InitialLoadResult(finalLoaded));
            this.dispatchClient(() -> this.drainPendingClientWork(true));
        })) {
            this.initialLoadQueued.set(false);
        }
    }

    public void drainPendingClientWork() {
        this.drainPendingClientWork(true);
    }

    private void drainPendingClientWork(boolean allowSchedule) {
        if (this.pendingInitialLoad.get() == null
            && this.pendingRefresh.get() == null
            && this.pendingScheduledCheck.get() == null) {
            return;
        }
        if (this.closed.get()) {
            this.pendingInitialLoad.set(null);
            this.pendingRefresh.set(null);
            this.pendingScheduledCheck.set(null);
            this.refreshInFlight.set(false);
            return;
        }
        var initial = this.pendingInitialLoad.getAndSet(null);
        if (initial != null) {
            this.applyInitialLoad(initial.index(), allowSchedule);
        }
        var completed = this.pendingRefresh.getAndSet(null);
        if (completed != null) {
            this.refreshInFlight.set(false);
            this.applyCompletedRefresh(completed, allowSchedule);
        }
        var scheduled = this.pendingScheduledCheck.getAndSet(null);
        if (allowSchedule && scheduled != null && this.sessionRunning.getAsBoolean()) {
            if (scheduled.retry()) {
                this.refreshNow(scheduled.bypassCommitTtl());
            } else {
                this.refreshOrScheduleNext();
            }
        }
    }

    private void applyInitialLoad(@Nullable NeuIndex loaded, boolean allowSchedule) {
        this.initialLoadCompleted = true;
        if (loaded != null && this.activeLoadSource != NeuIndexStatus.LoadSource.RemoteRefresh) {
            this.currentIndex = loaded;
            this.activeLoadSource = NeuIndexStatus.LoadSource.LocalCache;
            this.changes.invalidate("neu index cache loaded");
        }
        if (allowSchedule && this.sessionRunning.getAsBoolean()) {
            this.refreshOrScheduleNext();
        }
    }

    private void applyCompletedRefresh(CompletedRefresh completed, boolean allowSchedule) {
        if (completed.failure() == null && completed.outcome() != null) {
            this.failedRefreshAttempts = 0;
            this.lastFailure = Optional.empty();
            this.lastPersistFailure = completed.outcome().persistFailure();
            NeuIndex previousPublished = this.currentIndex;
            NeuIndex next = completed.outcome().index();
            boolean publishedContentChanged = completed.outcome().contentChanged()
                || !samePublishedContent(previousPublished, next);
            this.currentIndex = next;
            if (publishedContentChanged) {
                this.activeLoadSource = NeuIndexStatus.LoadSource.RemoteRefresh;
                this.changes.invalidate("neu index refreshed");
            } else if (this.activeLoadSource == NeuIndexStatus.LoadSource.Unavailable) {
                this.activeLoadSource = NeuIndexStatus.LoadSource.LocalCache;
            }
            if (allowSchedule) {
                this.scheduleNextFreshnessCheck();
            }
        } else {
            this.failedRefreshAttempts++;
            String reason = completed.failure() != null && completed.failure().getMessage() != null
                ? completed.failure().getMessage()
                : "Unknown refresh failure";
            this.lastFailure = Optional.of(reason);
            log.warn(
                "Failed to refresh local NEU index (attempt {}); keeping last-good data",
                this.failedRefreshAttempts,
                completed.failure());
            if (allowSchedule) {
                this.scheduleRetryIfRunning(completed.bypassCommitTtl());
            }
        }
    }

    public void onSessionStarted() {
        if (this.closed.get()) {
            return;
        }
        this.drainPendingClientWork(false);
        if (!this.initialLoadCompleted) {
            this.loadCachedAsync();
            return;
        }
        this.refreshOrScheduleNext();
    }

    /** Stops scheduled freshness checks and retries when the session ends (not called on Bazaar hibernation). */
    public void onSessionEnded() {
        this.drainPendingClientWork(false);
        this.cancelScheduled();
    }

    public boolean isStale() {
        var index = this.currentIndex;
        if (index.isEmpty() || !index.hasRequiredFamilies() || index.builderVersion() != NeuIndex.BUILDER_VERSION) {
            return true;
        }
        return isTimestampStale(index.lastCheckedAt(), this.clock.instant());
    }

    public boolean refreshIfStale() {
        if (this.closed.get()) {
            return false;
        }
        this.drainPendingClientWork(false);
        if (!this.isStale()) {
            this.scheduleNextFreshnessCheck();
            return false;
        }
        return this.refreshNow(false);
    }

    public boolean refreshNow(boolean bypassCommitTtl) {
        if (this.closed.get()) {
            return false;
        }
        this.drainPendingClientWork(false);
        if (!this.refreshInFlight.compareAndSet(false, true)) {
            return false;
        }
        this.cancelScheduled();
        if (!this.executeIo(() -> {
            if (this.closed.get()) {
                this.refreshInFlight.set(false);
                return;
            }
            @Nullable
            RefreshOutcome outcome = null;
            @Nullable
            Exception failure = null;
            try {
                outcome = this.performRemoteRefresh(bypassCommitTtl);
            } catch (IOException | RuntimeException err) {
                failure = err;
            }

            if (this.closed.get()) {
                this.refreshInFlight.set(false);
                return;
            }
            this.pendingRefresh.set(new CompletedRefresh(outcome, failure, bypassCommitTtl));
            this.dispatchClient(() -> this.drainPendingClientWork(true));
        })) {
            this.refreshInFlight.set(false);
            return false;
        }
        return true;
    }

    private RefreshOutcome performRemoteRefresh(boolean bypassCommitTtl) throws IOException {
        var head = this.repositoryClient.resolveHeadCommit(bypassCommitTtl);
        Instant now = this.clock.instant();
        NeuIndex base = this.baseIndexForRefresh();

        if (canReuseWithoutRebuild(base, head.commit())) {
            NeuIndex touched = base.withLastCheckedAt(now);
            this.ioIndex = touched;
            Optional<String> persistFailure = this.persistBestEffort(touched);
            return new RefreshOutcome(touched, false, persistFailure);
        }

        NeuIndex rebuilt = this.repositoryClient.withArchive(
            head.commit(),
            (archive, attribution) -> NeuIndexParser.parse(archive, attribution, now));

        this.ioIndex = rebuilt;
        Optional<String> persistFailure = this.persistBestEffort(rebuilt);
        return new RefreshOutcome(rebuilt, true, persistFailure);
    }

    private NeuIndex baseIndexForRefresh() {
        var loaded = this.ioIndex;
        if (loaded != null && !loaded.isEmpty()) {
            return loaded;
        }
        return this.currentIndex;
    }

    private static boolean canReuseWithoutRebuild(NeuIndex base, String headCommit) {
        return !base.isEmpty()
            && base.schemaVersion() == NeuIndex.SCHEMA_VERSION
            && base.builderVersion() == NeuIndex.BUILDER_VERSION
            && base.hasRequiredFamilies()
            && base.neuCommit().filter(headCommit::equals).isPresent();
    }

    private static boolean samePublishedContent(NeuIndex previous, NeuIndex next) {
        if (previous.isEmpty()) {
            return next.isEmpty();
        }
        return previous.schemaVersion() == next.schemaVersion()
            && previous.builderVersion() == next.builderVersion()
            && previous.generatedAt().equals(next.generatedAt())
            && previous.neuCommit().equals(next.neuCommit());
    }

    private static boolean isTimestampStale(Instant lastCheckedAt, Instant now) {
        Instant skewBoundary = now.plus(MAX_FUTURE_CLOCK_SKEW);
        if (lastCheckedAt.isAfter(skewBoundary)) {
            return true;
        }
        Duration elapsed = Duration.between(lastCheckedAt, now);
        return elapsed.compareTo(REFRESH_TTL) >= 0;
    }

    private static long remainingFreshnessDelayMs(Instant lastCheckedAt, Instant now) {
        if (isTimestampStale(lastCheckedAt, now)) {
            return 1L;
        }
        Duration elapsed = Duration.between(lastCheckedAt, now);
        Duration remaining = REFRESH_TTL.minus(elapsed);
        return Math.max(1L, remaining.toMillis());
    }

    private Optional<String> persistBestEffort(NeuIndex index) {
        try {
            this.store.persist(index);
            return Optional.empty();
        } catch (IOException | RuntimeException err) {
            log.warn("Failed to persist local NEU index cache: {}", err.getMessage());
            return Optional.of(err.getMessage() == null ? err.getClass().getSimpleName() : err.getMessage());
        }
    }

    public NeuIndex index() {
        return this.currentIndex;
    }

    public NeuIndexStatus status() {
        return NeuIndexStatus.from(
            this.activeLoadSource,
            this.currentIndex,
            this.refreshInFlight.get(),
            this.lastFailure,
            this.lastPersistFailure);
    }

    public List<NeuCraftingRecipe> craftingRecipesFor(@Nullable String rawItemId) {
        return this.currentIndex.craftingRecipesFor(rawItemId);
    }

    public List<NeuForgeRecipe> forgeRecipesFor(@Nullable String rawItemId) {
        return this.currentIndex.forgeRecipesFor(rawItemId);
    }

    public List<NeuNpcShopOffer> npcShopOffersFor(@Nullable String rawItemId) {
        return this.currentIndex.npcShopOffersFor(rawItemId);
    }

    public List<NeuNpcShopOffer> npcShopOffersByMerchant(@Nullable String merchantId) {
        return this.currentIndex.npcShopOffersByMerchant(merchantId);
    }

    private void refreshOrScheduleNext() {
        if (this.closed.get() || !this.sessionRunning.getAsBoolean()) {
            return;
        }
        if (this.isStale()) {
            this.refreshNow(false);
        } else {
            this.scheduleNextFreshnessCheck();
        }
    }

    private void scheduleNextFreshnessCheck() {
        if (this.closed.get() || !this.sessionRunning.getAsBoolean() || this.currentIndex.isEmpty()) {
            return;
        }
        long delayMs = remainingFreshnessDelayMs(this.currentIndex.lastCheckedAt(), this.clock.instant());
        this.scheduleSessionTask(delayMs, new ScheduledCheck(false, false));
    }

    private void scheduleRetryIfRunning(boolean bypassCommitTtl) {
        if (this.closed.get() || !this.sessionRunning.getAsBoolean()) {
            return;
        }
        int shift = Math.min(this.failedRefreshAttempts - 1, 5);
        long delayMs = Math.min(MAX_RETRY_DELAY.toMillis(), MIN_RETRY_DELAY.toMillis() << shift);
        this.scheduleSessionTask(delayMs, new ScheduledCheck(true, bypassCommitTtl));
    }

    private void scheduleSessionTask(long delayMs, ScheduledCheck check) {
        this.cancelScheduled();
        try {
            Runnable scheduledRunnable = () -> {
                if (this.closed.get()) {
                    return;
                }
                this.pendingScheduledCheck.set(check);
                this.dispatchClient(() -> this.drainPendingClientWork(true));
            };
            this.scheduledTask = this.scheduler.schedule(scheduledRunnable, delayMs, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException _) {
            // Shutdown in progress.
        }
    }

    private void cancelScheduled() {
        this.pendingScheduledCheck.set(null);
        var existing = this.scheduledTask;
        if (existing != null) {
            existing.cancel(false);
            this.scheduledTask = null;
        }
    }

    private boolean executeIo(Runnable task) {
        try {
            this.scheduler.execute(task);
            return true;
        } catch (RejectedExecutionException _) {
            if (!this.closed.get()) {
                log.debug("NEU index IO task rejected during shutdown");
            }
            return false;
        }
    }

    private boolean dispatchClient(Runnable task) {
        try {
            this.clientExecutor.accept(task);
            return true;
        } catch (RuntimeException err) {
            log.error("Failed to dispatch NEU index update to client thread", err);
            return false;
        }
    }

    @Override
    public void close() {
        if (!this.closed.compareAndSet(false, true)) {
            return;
        }
        this.pendingInitialLoad.set(null);
        this.pendingRefresh.set(null);
        this.pendingScheduledCheck.set(null);
        this.cancelScheduled();
        this.scheduler.shutdownNow();
    }

    private record InitialLoadResult(@Nullable NeuIndex index) {}

    private record ScheduledCheck(boolean retry, boolean bypassCommitTtl) {}

    private record CompletedRefresh(
        @Nullable RefreshOutcome outcome,
        @Nullable Exception failure,
        boolean bypassCommitTtl
    ) {}

    private record RefreshOutcome(
        NeuIndex index,
        boolean contentChanged,
        Optional<String> persistFailure
    ) {}
}
