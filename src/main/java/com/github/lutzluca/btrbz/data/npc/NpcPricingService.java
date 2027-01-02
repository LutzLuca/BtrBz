package com.github.lutzluca.btrbz.data.npc;

import com.github.lutzluca.btrbz.cache.CacheToken;
import com.github.lutzluca.btrbz.data.BoundedHttpClient;
import com.github.lutzluca.btrbz.data.BoundedHttpClient.RequestHandle;
import com.google.gson.Gson;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
import org.jetbrains.annotations.Nullable;

/**
 * Owns Hypixel SkyBlock item metadata and NPC sell prices from /v2/resources/skyblock/items.
 * Refresh lifecycle is independent of Bazaar polling and hibernation.
 */
@Slf4j
public final class NpcPricingService implements AutoCloseable {

    private static final Gson GSON = new Gson();
    private static final Duration ITEMS_TTL = Duration.ofHours(6);
    private static final Duration MIN_RETRY_DELAY = Duration.ofSeconds(30);
    private static final Duration MAX_RETRY_DELAY = Duration.ofMinutes(15);
    private static final String ITEMS_CACHE_FILE = "npc-items-cache.json";

    private final Path cacheDir;
    private final ItemsFetcher itemsFetcher;
    private final @Nullable BoundedHttpClient ownedHttpClient;
    private final ScheduledExecutorService scheduler;
    private final Consumer<Runnable> clientExecutor;
    private final Clock clock;
    private final BooleanSupplier sessionRunning;
    private final AtomicReference<@Nullable RequestHandle> activeRequestHandle = new AtomicReference<>();

    @Getter
    @Accessors(fluent = true)
    private final CacheToken changes = CacheToken.named("npc.pricing");

    private final AtomicBoolean initialLoadQueued = new AtomicBoolean();
    private final AtomicBoolean itemsRefreshInFlight = new AtomicBoolean();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicBoolean pendingScheduledCheck = new AtomicBoolean();
    private final AtomicReference<@Nullable InitialLoadResult> pendingInitialLoad = new AtomicReference<>();
    private final AtomicReference<@Nullable CompletedRefresh> pendingRefresh = new AtomicReference<>();

    private volatile NpcItemCatalog itemCatalog = NpcItemCatalog.empty();
    private volatile @Nullable String lastFailure;

    private boolean initialLoadCompleted;
    private int failedRefreshAttempts;
    private @Nullable ScheduledFuture<?> scheduledTask;

    @FunctionalInterface
    public interface ItemsFetcher {
        NpcItemCatalog fetch(Instant now) throws IOException;
    }

    public NpcPricingService(
        Path cacheDir,
        Consumer<Runnable> clientExecutor,
        BooleanSupplier sessionRunning
    ) {
        this(cacheDir, new BoundedHttpClient(), true, clientExecutor, sessionRunning);
    }

    public NpcPricingService(
        Path cacheDir,
        BoundedHttpClient sharedHttpClient,
        Consumer<Runnable> clientExecutor,
        BooleanSupplier sessionRunning
    ) {
        this(cacheDir, Objects.requireNonNull(sharedHttpClient, "sharedHttpClient"), false,
            clientExecutor, sessionRunning);
    }

    private NpcPricingService(
        Path cacheDir,
        BoundedHttpClient httpClient,
        boolean ownsHttpClient,
        Consumer<Runnable> clientExecutor,
        BooleanSupplier sessionRunning
    ) {
        this(
            cacheDir,
            httpClient,
            ownsHttpClient,
            HypixelItemsClient.DEFAULT_URI,
            Executors.newSingleThreadScheduledExecutor(runnable -> {
                var thread = new Thread(runnable, "btrbz-npc-pricing");
                thread.setDaemon(true);
                return thread;
            }),
            clientExecutor,
            Clock.systemUTC(),
            sessionRunning);
    }

    private NpcPricingService(
        Path cacheDir,
        BoundedHttpClient httpClient,
        boolean ownsHttpClient,
        URI uri,
        ScheduledExecutorService scheduler,
        Consumer<Runnable> clientExecutor,
        Clock clock,
        BooleanSupplier sessionRunning
    ) {
        this.cacheDir = Objects.requireNonNull(cacheDir, "cacheDir");
        this.ownedHttpClient = ownsHttpClient ? httpClient : null;
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.clientExecutor = Objects.requireNonNull(clientExecutor, "clientExecutor");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.sessionRunning = Objects.requireNonNull(sessionRunning, "sessionRunning");
        this.itemsFetcher = now -> this.fetchWithTrackedHandle(httpClient, uri, now);
    }

    public NpcPricingService(
        Path cacheDir,
        ItemsFetcher itemsFetcher,
        ScheduledExecutorService scheduler,
        Consumer<Runnable> clientExecutor,
        Clock clock,
        BooleanSupplier sessionRunning
    ) {
        this.cacheDir = Objects.requireNonNull(cacheDir, "cacheDir");
        this.itemsFetcher = Objects.requireNonNull(itemsFetcher, "itemsFetcher");
        this.ownedHttpClient = null;
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.clientExecutor = Objects.requireNonNull(clientExecutor, "clientExecutor");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.sessionRunning = Objects.requireNonNull(sessionRunning, "sessionRunning");
    }

    private NpcItemCatalog fetchWithTrackedHandle(
        BoundedHttpClient httpClient,
        URI uri,
        Instant now
    ) throws IOException {
        var handle = new RequestHandle();
        this.activeRequestHandle.set(handle);
        if (this.closed.get()) {
            handle.cancel();
        }
        try {
            return HypixelItemsClient.fetch(httpClient, uri, now, handle);
        } finally {
            this.activeRequestHandle.compareAndSet(handle, null);
        }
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
            NpcItemCatalog loadedItems = this.readItemsCache();
            this.pendingInitialLoad.set(new InitialLoadResult(loadedItems));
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
            && !this.pendingScheduledCheck.get()) {
            return;
        }
        if (this.closed.get()) {
            this.pendingInitialLoad.set(null);
            this.pendingRefresh.set(null);
            this.pendingScheduledCheck.set(false);
            this.itemsRefreshInFlight.set(false);
            return;
        }
        var initial = this.pendingInitialLoad.getAndSet(null);
        if (initial != null) {
            this.applyInitialLoad(initial.catalog());
        }
        var completed = this.pendingRefresh.getAndSet(null);
        if (completed != null) {
            this.itemsRefreshInFlight.set(false);
            this.applyCompletedRefresh(completed, allowSchedule);
        }
        boolean scheduled = this.pendingScheduledCheck.getAndSet(false);
        if (!allowSchedule || completed != null || !this.sessionRunning.getAsBoolean()) {
            return;
        }
        if (scheduled || initial != null) {
            this.refreshOrScheduleNext();
        }
    }

    private void applyInitialLoad(@Nullable NpcItemCatalog loadedItems) {
        this.initialLoadCompleted = true;
        if (loadedItems != null && this.itemCatalog.isEmpty()) {
            this.itemCatalog = loadedItems;
            this.changes.invalidate("npc items cache loaded");
        }
    }

    private void applyCompletedRefresh(CompletedRefresh completed, boolean allowSchedule) {
        if (completed.failure() == null && completed.catalog() != null) {
            this.failedRefreshAttempts = 0;
            this.lastFailure = null;
            this.itemCatalog = completed.catalog();
            this.changes.invalidate("hypixel items refreshed");
            log.debug("Refreshed Hypixel SkyBlock item catalog ({} items)", completed.catalog().size());
            if (allowSchedule) {
                this.scheduleNextFreshnessCheck();
            }
        } else {
            this.failedRefreshAttempts++;
            this.lastFailure = shortFailureMessage(completed.failure());
            log.warn("Failed to refresh Hypixel SkyBlock items (attempt {})",
                this.failedRefreshAttempts, completed.failure());
            if (allowSchedule) {
                this.scheduleRetryIfRunning();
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

    private void refreshOrScheduleNext() {
        if (this.closed.get() || !this.sessionRunning.getAsBoolean()) {
            return;
        }
        if (this.isItemsStale()) {
            this.refreshItemsNow();
        } else {
            this.scheduleNextFreshnessCheck();
        }
    }

    public boolean refreshItemsIfStale() {
        if (this.closed.get()) {
            return false;
        }
        this.drainPendingClientWork(false);
        if (!this.isItemsStale()) {
            this.scheduleNextFreshnessCheck();
            return false;
        }
        return this.refreshItemsNow();
    }

    public boolean isItemsStale() {
        if (this.itemCatalog.isEmpty()) {
            return true;
        }
        Instant expiresAt = this.itemCatalog.fetchedAt().plus(ITEMS_TTL);
        return !this.clock.instant().isBefore(expiresAt);
    }

    public boolean refreshItemsNow() {
        if (this.closed.get()) {
            return false;
        }
        this.drainPendingClientWork(false);
        if (!this.itemsRefreshInFlight.compareAndSet(false, true)) {
            return false;
        }
        this.cancelScheduled();
        if (!this.executeIo(() -> {
            if (this.closed.get()) {
                this.itemsRefreshInFlight.set(false);
                return;
            }
            NpcItemCatalog fetched = null;
            Exception failure = null;
            try {
                fetched = this.itemsFetcher.fetch(this.clock.instant());
            } catch (IOException | RuntimeException err) {
                failure = err;
            }
            if (fetched != null && !this.closed.get()) {
                try {
                    this.persistItemsCache(fetched);
                } catch (IOException | RuntimeException err) {
                    log.warn("Failed to persist local NPC item cache: {}", err.getMessage());
                }
            }
            if (this.closed.get()) {
                this.itemsRefreshInFlight.set(false);
                return;
            }
            this.pendingRefresh.set(new CompletedRefresh(fetched, failure));
            this.dispatchClient(() -> this.drainPendingClientWork(true));
        })) {
            this.itemsRefreshInFlight.set(false);
            return false;
        }
        return true;
    }

    public NpcItemCatalog items() {
        return this.itemCatalog;
    }

    public boolean isRefreshInFlight() {
        return this.itemsRefreshInFlight.get();
    }

    public Optional<String> lastFailure() {
        return Optional.ofNullable(this.lastFailure);
    }

    private static String shortFailureMessage(@Nullable Exception err) {
        if (err == null) {
            return "unknown error";
        }
        String msg = err.getMessage();
        return msg != null && !msg.isBlank() ? msg : err.getClass().getSimpleName();
    }

    public Optional<Double> npcSellPrice(@Nullable String rawItemId) {
        return this.itemCatalog.itemById(rawItemId).flatMap(NpcItemMetadata::npcSellPriceOptional);
    }

    public Optional<NpcItemMetadata> itemMetadata(@Nullable String rawItemId) {
        return this.itemCatalog.itemById(rawItemId);
    }

    public Optional<NpcItemCatalog.MuseumArmorSetValuation> museumArmorSetForItem(@Nullable String itemId) {
        var meta = this.itemCatalog.itemById(itemId).orElse(null);
        if (meta == null || meta.museumArmorSets().size() != 1) {
            return Optional.empty();
        }
        String setId = meta.museumArmorSets().iterator().next();
        return this.itemCatalog.armorSetById(setId);
    }

    public Optional<NpcItemCatalog.MuseumArmorSetValuation> museumArmorSetByName(@Nullable String displayName) {
        return this.itemCatalog.armorSetByName(displayName);
    }

    public List<NpcItemMetadata> searchItems(String query, int limit) {
        return this.itemCatalog.search(query, limit);
    }

    private void scheduleNextFreshnessCheck() {
        if (this.closed.get() || !this.sessionRunning.getAsBoolean() || this.itemCatalog.isEmpty()) {
            return;
        }
        Instant expiresAt = this.itemCatalog.fetchedAt().plus(ITEMS_TTL);
        long delayMs = Math.max(1L, Duration.between(this.clock.instant(), expiresAt).toMillis());
        this.scheduleSessionCheck(delayMs);
    }

    private void scheduleRetryIfRunning() {
        if (this.closed.get() || !this.sessionRunning.getAsBoolean()) {
            return;
        }
        int shift = Math.min(this.failedRefreshAttempts - 1, 5);
        long delayMs = Math.min(MAX_RETRY_DELAY.toMillis(), MIN_RETRY_DELAY.toMillis() << shift);
        this.scheduleSessionCheck(delayMs);
    }

    private void scheduleSessionCheck(long delayMs) {
        this.cancelScheduled();
        try {
            Runnable scheduledRunnable = () -> {
                if (this.closed.get()) {
                    return;
                }
                this.pendingScheduledCheck.set(true);
                this.dispatchClient(() -> this.drainPendingClientWork(true));
            };
            this.scheduledTask = this.scheduler.schedule(scheduledRunnable, delayMs, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException _) {
            // Shutdown in progress.
        }
    }

    private void cancelScheduled() {
        this.pendingScheduledCheck.set(false);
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
                log.debug("NPC pricing IO task rejected during shutdown");
            }
            return false;
        }
    }

    private boolean dispatchClient(Runnable task) {
        try {
            this.clientExecutor.accept(task);
            return true;
        } catch (RuntimeException err) {
            log.error("Failed to dispatch NPC pricing update to client thread", err);
            return false;
        }
    }

    private @Nullable NpcItemCatalog readItemsCache() {
        Path path = this.cacheDir.resolve(ITEMS_CACHE_FILE);
        if (!Files.exists(path)) {
            return null;
        }
        try (var reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            var snapshot = GSON.fromJson(reader, ItemsCacheSnapshot.class);
            if (snapshot == null || snapshot.schemaVersion != NpcItemCatalog.SCHEMA_VERSION
                || snapshot.items == null
                || snapshot.items.isEmpty()) {
                return null;
            }
            Instant fetchedAt = snapshot.fetchedAt == null ? Instant.EPOCH : Instant.parse(snapshot.fetchedAt);
            var items = new LinkedHashMap<String, NpcItemMetadata>();
            for (var entry : snapshot.items.entrySet()) {
                if (entry.getValue() != null) {
                    items.put(entry.getKey(), entry.getValue());
                }
            }
            return new NpcItemCatalog(snapshot.sourceLastUpdated, fetchedAt, items);
        } catch (IOException | RuntimeException err) {
            log.warn("Local NPC item cache unavailable: {}", err.getMessage());
            return null;
        }
    }

    private void persistItemsCache(NpcItemCatalog catalog) throws IOException {
        var snapshot = new ItemsCacheSnapshot(
            NpcItemCatalog.SCHEMA_VERSION,
            catalog.sourceLastUpdated(),
            catalog.fetchedAt().toString(),
            catalog.itemsById());
        atomicWriteJson(this.cacheDir.resolve(ITEMS_CACHE_FILE), snapshot);
    }

    private static void atomicWriteJson(Path target, Object payload) throws IOException {
        var abs = target.toAbsolutePath();
        var parent = abs.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        var tmp = parent != null
            ? Files.createTempFile(parent, "btrbz-npc-", ".tmp")
            : Files.createTempFile("btrbz-npc-", ".tmp");
        try {
            try (var writer = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                GSON.toJson(payload, writer);
            }
            try {
                Files.move(tmp, abs, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException _) {
                Files.move(tmp, abs, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    @Override
    public void close() {
        if (!this.closed.compareAndSet(false, true)) {
            return;
        }
        var handle = this.activeRequestHandle.getAndSet(null);
        if (handle != null) {
            handle.cancel();
        }
        this.pendingInitialLoad.set(null);
        this.pendingRefresh.set(null);
        this.pendingScheduledCheck.set(false);
        this.cancelScheduled();
        this.scheduler.shutdownNow();
        if (this.ownedHttpClient != null) {
            this.ownedHttpClient.close();
        }
    }

    private record InitialLoadResult(@Nullable NpcItemCatalog catalog) {}

    private record CompletedRefresh(
        @Nullable NpcItemCatalog catalog,
        @Nullable Exception failure
    ) {}

    private record ItemsCacheSnapshot(
        int schemaVersion,
        long sourceLastUpdated,
        String fetchedAt,
        Map<String, NpcItemMetadata> items
    ) {}
}
