package com.github.lutzluca.btrbz.data.npc;

import com.github.lutzluca.btrbz.cache.CacheToken;
import com.google.gson.Gson;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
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
    private final ScheduledExecutorService scheduler;
    private final Consumer<Runnable> clientExecutor;
    private final Clock clock;
    private final BooleanSupplier sessionRunning;

    @Getter
    @Accessors(fluent = true)
    private final CacheToken changes = CacheToken.named("npc.pricing");

    private final AtomicBoolean initialLoadQueued = new AtomicBoolean();
    private final AtomicBoolean itemsRefreshInFlight = new AtomicBoolean();
    private final AtomicBoolean closed = new AtomicBoolean();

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
        this(
            cacheDir,
            createDefaultFetcher(HypixelItemsClient.DEFAULT_URI),
            Executors.newSingleThreadScheduledExecutor(runnable -> {
                var thread = new Thread(runnable, "btrbz-npc-pricing");
                thread.setDaemon(true);
                return thread;
            }),
            clientExecutor,
            Clock.systemUTC(),
            sessionRunning);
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
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.clientExecutor = Objects.requireNonNull(clientExecutor, "clientExecutor");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.sessionRunning = Objects.requireNonNull(sessionRunning, "sessionRunning");
    }

    private static ItemsFetcher createDefaultFetcher(URI uri) {
        var http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
        return now -> HypixelItemsClient.fetch(http, uri, now);
    }

    public void loadCachedAsync() {
        if (this.closed.get() || !this.initialLoadQueued.compareAndSet(false, true)) {
            return;
        }
        this.executeIo(() -> {
            NpcItemCatalog loadedItems = this.readItemsCache();
            this.dispatchClient(() -> {
                if (this.closed.get()) {
                    return;
                }
                this.initialLoadCompleted = true;
                if (loadedItems != null && this.itemCatalog.isEmpty()) {
                    this.itemCatalog = loadedItems;
                    this.changes.invalidate("npc items cache loaded");
                }
                if (this.sessionRunning.getAsBoolean()) {
                    this.refreshOrScheduleNext();
                }
            });
        });
    }

    public void onSessionStarted() {
        if (this.closed.get()) {
            return;
        }
        if (!this.initialLoadCompleted) {
            this.loadCachedAsync();
            return;
        }
        this.refreshOrScheduleNext();
    }

    /** Stops scheduled freshness checks and retries when the session ends (not called on Bazaar hibernation). */
    public void onSessionEnded() {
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
        if (this.closed.get() || !this.isItemsStale()) {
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
        if (this.closed.get() || !this.itemsRefreshInFlight.compareAndSet(false, true)) {
            return false;
        }
        this.cancelScheduled();
        this.executeIo(() -> {
            NpcItemCatalog fetched = null;
            Exception failure = null;
            try {
                fetched = this.itemsFetcher.fetch(this.clock.instant());
            } catch (IOException | RuntimeException err) {
                failure = err;
            }
            if (fetched != null) {
                try {
                    this.persistItemsCache(fetched);
                } catch (IOException | RuntimeException err) {
                    log.warn("Failed to persist local NPC item cache: {}", err.getMessage());
                }
            }
            var finalFetched = fetched;
            var finalFailure = failure;
            this.dispatchClient(() -> {
                this.itemsRefreshInFlight.set(false);
                if (this.closed.get()) {
                    return;
                }
                if (finalFailure == null && finalFetched != null) {
                    this.failedRefreshAttempts = 0;
                    this.lastFailure = null;
                    this.itemCatalog = finalFetched;
                    this.changes.invalidate("hypixel items refreshed");
                    log.debug("Refreshed Hypixel SkyBlock item catalog ({} items)", finalFetched.size());
                    this.scheduleNextFreshnessCheck();
                } else {
                    this.failedRefreshAttempts++;
                    this.lastFailure = shortFailureMessage(finalFailure);
                    log.warn("Failed to refresh Hypixel SkyBlock items (attempt {})",
                        this.failedRefreshAttempts, finalFailure);
                    this.scheduleRetryIfRunning();
                }
            });
        });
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
            this.scheduledTask = this.scheduler.schedule(
                () -> this.dispatchClient(() -> {
                    if (this.closed.get() || !this.sessionRunning.getAsBoolean()) {
                        return;
                    }
                    this.refreshOrScheduleNext();
                }),
                delayMs,
                TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException _) {
            // Shutdown in progress.
        }
    }

    private void cancelScheduled() {
        var existing = this.scheduledTask;
        if (existing != null) {
            existing.cancel(false);
            this.scheduledTask = null;
        }
    }

    private void executeIo(Runnable task) {
        try {
            this.scheduler.execute(task);
        } catch (RejectedExecutionException _) {
            if (!this.closed.get()) {
                log.debug("NPC pricing IO task rejected during shutdown");
            }
        }
    }

    private void dispatchClient(Runnable task) {
        try {
            this.clientExecutor.accept(task);
        } catch (RuntimeException err) {
            log.error("Failed to dispatch NPC pricing update to client thread", err);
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
        this.cancelScheduled();
        this.scheduler.shutdownNow();
    }

    private record ItemsCacheSnapshot(
        int schemaVersion,
        long sourceLastUpdated,
        String fetchedAt,
        Map<String, NpcItemMetadata> items
    ) {}
}
