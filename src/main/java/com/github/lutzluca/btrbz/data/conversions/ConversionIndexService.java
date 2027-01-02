package com.github.lutzluca.btrbz.data.conversions;

import com.github.lutzluca.btrbz.data.BoundedHttpClient;
import com.github.lutzluca.btrbz.data.BoundedHttpClient.RequestHandle;
import com.github.lutzluca.btrbz.data.ConversionEvent;
import com.github.lutzluca.btrbz.data.IndexedProduct;
import com.github.lutzluca.btrbz.data.ProductCatalog;
import com.github.lutzluca.btrbz.data.ProductIdentity;
import com.github.lutzluca.btrbz.data.neu.NeuRepositoryClient;
import com.github.lutzluca.btrbz.cache.CacheToken;
import com.github.lutzluca.btrbz.utils.GameUtils;
import com.github.lutzluca.btrbz.utils.Utils;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import lombok.experimental.Accessors;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

@Slf4j
@Accessors(fluent = true)
public final class ConversionIndexService implements ProductCatalog, AutoCloseable {

    private final ProductResolver resolver;
    private final ProductStackResolver stackResolver;
    private final @Nullable NeuRepositoryClient sharedNeuClient;
    private final @Nullable BoundedHttpClient sharedHttpClient;
    private final Object remoteClientLock = new Object();
    private volatile @Nullable NeuRepositoryClient ownedNeuClient;
    private volatile @Nullable BoundedHttpClient ownedHttpClient;
    private final AtomicReference<@Nullable RequestHandle> activeCatalogHandle = new AtomicReference<>();
    private final List<Runnable> indexChangeListeners = new ArrayList<>();
    private final List<Consumer<ConversionEvent>> conversionEventListeners = new ArrayList<>();
    private final AtomicBoolean initialLoadQueued = new AtomicBoolean(false);
    private final AtomicBoolean refreshInFlight = new AtomicBoolean(false);
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final AtomicReference<@Nullable InitialLoadOutcome> pendingInitialLoad = new AtomicReference<>();
    private final AtomicReference<@Nullable CompletedRefresh> pendingRefresh = new AtomicReference<>();
    private final ExecutorService ioExecutor;
    private final Consumer<Runnable> clientExecutor;
    private final RefreshRunner refreshRunner;
    private final InitialLoadRunner initialLoadRunner;
    private final Map<ItemStack, Map<ResolvedStackKey, ProductIdentity>> resolvedStackCache = new WeakHashMap<>();

    @Getter
    private final CacheToken changes = CacheToken.named("conversion-index");

    @Getter
    private volatile ConversionIndex currentIndex;
    private volatile @Nullable ConversionIndex ioIndex;
    private volatile ConversionStatus.IndexLoadSource activeLoadSource;
    private volatile long indexRevision;
    private volatile Optional<String> lastSuccessfulRefreshAt = Optional.empty();
    private volatile Optional<ConversionRefreshException> lastFailure = Optional.empty();

    private record ResolvedStackKey(
        boolean includeFormattedEvidence,
        String cleanedName,
        @Nullable String formattedNameEvidence
    ) {}

    record RemoteRefreshResult(
        ConversionIndex index,
        boolean changed,
        Optional<ConversionRefreshException> persistFailure
    ) {}

    private record CompletedRefresh(
        @Nullable RemoteRefreshResult result,
        @Nullable ConversionRefreshException failure,
        boolean manual
    ) {}

    @FunctionalInterface
    interface RefreshRunner {
        RemoteRefreshResult run(boolean allowPartial, boolean bypassCommitTtl) throws ConversionRefreshException;
    }

    @FunctionalInterface
    interface InitialLoadRunner {
        ConversionLoader.LoadResult load() throws Exception;
    }

    public ConversionIndexService() {
        this(ConversionIndex.empty(), ConversionStatus.IndexLoadSource.Unavailable, null, null);
    }

    public ConversionIndexService(NeuRepositoryClient neuClient) {
        this(
            ConversionIndex.empty(),
            ConversionStatus.IndexLoadSource.Unavailable,
            Objects.requireNonNull(neuClient, "neuClient"),
            null);
    }

    public ConversionIndexService(NeuRepositoryClient neuClient, BoundedHttpClient httpClient) {
        this(
            ConversionIndex.empty(),
            ConversionStatus.IndexLoadSource.Unavailable,
            Objects.requireNonNull(neuClient, "neuClient"),
            Objects.requireNonNull(httpClient, "httpClient"));
    }

    public ConversionIndexService(ConversionIndex initialIndex) {
        this(initialIndex, ConversionStatus.IndexLoadSource.Unavailable, null, null);
    }

    private ConversionIndexService(
        ConversionIndex initialIndex,
        ConversionStatus.IndexLoadSource source,
        @Nullable NeuRepositoryClient sharedNeuClient,
        @Nullable BoundedHttpClient sharedHttpClient
    ) {
        this(
            initialIndex,
            source,
            sharedNeuClient,
            sharedHttpClient,
            Executors.newSingleThreadExecutor(runnable -> {
                var thread = new Thread(runnable, "btrbz-conversion-io");
                thread.setDaemon(true);
                return thread;
            }),
            task -> Minecraft.getInstance().execute(task),
            ConversionLoader::loadSync,
            null);
    }

    ConversionIndexService(
        ConversionIndex initialIndex,
        ExecutorService ioExecutor,
        Consumer<Runnable> clientExecutor,
        InitialLoadRunner initialLoadRunner,
        RefreshRunner refreshRunner
    ) {
        this(
            initialIndex,
            ConversionStatus.IndexLoadSource.Unavailable,
            null,
            null,
            ioExecutor,
            clientExecutor,
            initialLoadRunner,
            refreshRunner);
    }

    private ConversionIndexService(
        ConversionIndex initialIndex,
        ConversionStatus.IndexLoadSource source,
        @Nullable NeuRepositoryClient sharedNeuClient,
        @Nullable BoundedHttpClient sharedHttpClient,
        ExecutorService ioExecutor,
        Consumer<Runnable> clientExecutor,
        InitialLoadRunner initialLoadRunner,
        @Nullable RefreshRunner refreshRunner
    ) {
        this.currentIndex = ConversionIndex.empty();
        this.activeLoadSource = ConversionStatus.IndexLoadSource.Unavailable;
        this.sharedNeuClient = sharedNeuClient;
        this.sharedHttpClient = sharedHttpClient;
        this.ioExecutor = Objects.requireNonNull(ioExecutor, "ioExecutor");
        this.clientExecutor = Objects.requireNonNull(clientExecutor, "clientExecutor");
        this.initialLoadRunner = Objects.requireNonNull(initialLoadRunner, "initialLoadRunner");
        this.refreshRunner = refreshRunner != null ? refreshRunner : this::prepareRemoteRefresh;
        this.resolver = new ProductResolver(this);
        this.stackResolver = new ProductStackResolver(this);
        this.applyIndex(initialIndex, source);
    }

    public void loadConversionIndex() {
        if (this.closed.get()) {
            return;
        }
        this.drainPendingClientWork();
        if (!this.initialLoadQueued.compareAndSet(false, true)) {
            return;
        }
        try {
            this.ioExecutor.execute(() -> {
                if (this.closed.get()) {
                    this.initialLoadQueued.set(false);
                    return;
                }
                InitialLoadOutcome outcome;
                try {
                    var loaded = this.initialLoadRunner.load();
                    if (this.ioIndex == null) {
                        this.ioIndex = loaded.index();
                    }
                    outcome = new InitialLoadOutcome.Loaded(loaded);
                } catch (Exception err) {
                    outcome = new InitialLoadOutcome.Failed(err);
                }
                if (this.closed.get()) {
                    return;
                }
                this.pendingInitialLoad.set(outcome);
                this.dispatchClient(this::drainPendingClientWork);
            });
        } catch (RejectedExecutionException _) {
            this.initialLoadQueued.set(false);
            if (!this.closed.get()) {
                log.debug("Conversion index initial load task rejected during shutdown");
            }
        }
    }

    public void drainPendingClientWork() {
        if (this.pendingInitialLoad.get() == null && this.pendingRefresh.get() == null) {
            return;
        }
        if (this.closed.get()) {
            this.pendingInitialLoad.set(null);
            this.pendingRefresh.set(null);
            this.refreshInFlight.set(false);
            return;
        }
        var initial = this.pendingInitialLoad.getAndSet(null);
        if (initial != null) {
            this.applyInitialLoadResult(initial);
        }
        var completed = this.pendingRefresh.getAndSet(null);
        if (completed != null) {
            try {
                if (completed.failure() == null) {
                    this.applyRemoteRefresh(completed.result(), completed.manual());
                } else {
                    this.handleRefreshFailure(completed.failure(), completed.manual());
                }
            } finally {
                this.refreshInFlight.set(false);
                if (!this.closed.get()) {
                    log.info(
                        "Finished Bazaar conversion refresh (manual={}, result={})",
                        completed.manual(),
                        completed.failure() == null ? "success" : "failure");
                }
            }
        }
    }

    private void dispatchClient(Runnable task) {
        try {
            this.clientExecutor.accept(task);
        } catch (RuntimeException err) {
            log.error("Failed to dispatch Bazaar conversion update to client thread", err);
        }
    }

    void applyInitialLoadResult(InitialLoadOutcome result) {
        if (this.activeLoadSource == ConversionStatus.IndexLoadSource.RemoteRefresh) {
            log.debug("Ignoring initial conversion index load because a remote refresh is already active");
            return;
        }
        switch (result) {
            case InitialLoadOutcome.Loaded(var loadResult) -> {
                this.applyIndex(loadResult.index(), loadResult.source());
                this.lastFailure = Optional.empty();
            }
            case InitialLoadOutcome.Failed(var cause) -> {
                var failure = new ConversionRefreshException(
                    ConversionRefreshException.Phase.LoadBundledSeed,
                    cause.getMessage(),
                    cause);
                this.lastFailure = Optional.of(failure);
                this.applyIndex(ConversionIndex.empty(), ConversionStatus.IndexLoadSource.Unavailable);
                log.error("Failed to load any Bazaar conversion index", cause);
                this.emitConversionEvent(new ConversionEvent(
                    ConversionEvent.Kind.LoadFailure,
                    false,
                    failure.shortMessage()));
            }
        }
    }

    sealed interface InitialLoadOutcome permits InitialLoadOutcome.Loaded, InitialLoadOutcome.Failed {
        record Loaded(ConversionLoader.LoadResult result) implements InitialLoadOutcome {}

        record Failed(Throwable cause) implements InitialLoadOutcome {}
    }

    public boolean refreshConversionIndex(boolean manual) {
        return this.refreshConversionIndex(manual, false);
    }

    @Override
    public boolean refreshConversionIndex(boolean manual, boolean force) {
        if (this.closed.get()) {
            return false;
        }
        this.drainPendingClientWork();
        if (!manual) {
            this.loadConversionIndex();
        }
        if (!this.refreshInFlight.compareAndSet(false, true)) {
            this.emitConversionEvent(new ConversionEvent(
                ConversionEvent.Kind.RefreshAlreadyRunning,
                manual,
                ""));
            return false;
        }

        log.info(
            "Starting Bazaar conversion refresh (manual={}, products={}, builderVersion={}, neuCommit={})",
            manual,
            this.currentIndex.size(),
            this.currentIndex.builderVersion(),
            this.currentIndex.neuCommit().orElse("unknown"));

        try {
            this.ioExecutor.execute(() -> {
                if (this.closed.get()) {
                    this.refreshInFlight.set(false);
                    return;
                }
                RemoteRefreshResult refresh = null;
                ConversionRefreshException failure = null;
                try {
                    refresh = this.refreshRunner.run(force, manual);
                } catch (ConversionRefreshException err) {
                    failure = err;
                } catch (Throwable err) {
                    failure = toRefreshException(unwrapCause(err));
                }
                if (this.closed.get()) {
                    this.refreshInFlight.set(false);
                    return;
                }
                this.pendingRefresh.set(new CompletedRefresh(refresh, failure, manual));
                this.dispatchClient(this::drainPendingClientWork);
            });
        } catch (RejectedExecutionException _) {
            this.refreshInFlight.set(false);
            if (!this.closed.get()) {
                log.debug("Bazaar conversion refresh task rejected during shutdown");
            }
            return false;
        }
        return true;
    }

    @Override
    public ConversionStatus status() {
        return ConversionStatus.from(
            this.activeLoadSource,
            this.currentIndex,
            this.lastSuccessfulRefreshAt,
            this.lastFailure,
            this.refreshInFlight.get());
    }

    @Override
    public Optional<IndexedProduct> productById(String productId) {
        if (productId == null || productId.isBlank()) {
            return Optional.empty();
        }
        return this.currentIndex.product(productId);
    }

    @Override
    public List<IndexedProduct> allProducts() {
        return this.currentIndex.allProducts();
    }

    @Override
    public List<IndexedProduct> searchProducts(String query) {
        return this.currentIndex.searchProducts(query);
    }

    @Override
    public Optional<ItemStack> productStack(String productId) {
        return this.stackResolver.resolve(productId);
    }

    public void prewarmStackFixer() {
        ProductStackResolver.prewarmFixerAsync();
    }

    public void prewarmProductStacks(Iterable<String> productIds) {
        this.stackResolver.prewarmAsync(productIds);
    }

    public void clearProductStackCache() {
        this.stackResolver.clear();
    }

    @Override
    public ProductIdentity resolveProduct(ItemStack stack) {
        return this.resolveProduct(stack, stack.getHoverName().getString());
    }

    @Override
    public ProductIdentity resolveProduct(ItemStack stack, String displayNameEvidence) {
        var revision = this.indexRevision;
        var cleanedName = Utils.cleanDisplayName(displayNameEvidence);
        var fastKey = new ResolvedStackKey(false, cleanedName, null);
        synchronized (this.resolvedStackCache) {
            var cached = this.resolvedStackCache
                .getOrDefault(stack, Map.of())
                .get(fastKey);
            if (cached != null && revision == this.indexRevision) {
                return cached;
            }
        }

        var resolved = this.resolveProduct(
            stack,
            cleanedName,
            GameUtils.matchingCustomNameLegacy(stack, displayNameEvidence).orElse(null));
        synchronized (this.resolvedStackCache) {
            if (revision == this.indexRevision) {
                this.resolvedStackCache
                    .computeIfAbsent(stack, _ -> new HashMap<>())
                    .put(fastKey, resolved);
            }
        }
        return resolved;
    }

    @Override
    public ProductIdentity resolveProduct(
        ItemStack stack,
        String displayNameEvidence,
        @Nullable String formattedNameEvidence
    ) {
        var revision = this.indexRevision;
        var cleanedName = Utils.cleanDisplayName(displayNameEvidence);
        var evidenceKey = new ResolvedStackKey(true, cleanedName, formattedNameEvidence);
        // ItemStack identity is stable for current call sites. If reused stacks start mutating
        // custom data or lore in place, key this cache by an identity fingerprint instead.
        synchronized (this.resolvedStackCache) {
            var cached = this.resolvedStackCache
                .getOrDefault(stack, Map.of())
                .get(evidenceKey);
            if (cached != null && revision == this.indexRevision) {
                return cached;
            }
        }

        var resolved = this.resolver.resolveProduct(
            stack,
            cleanedName,
            formattedNameEvidence);
        synchronized (this.resolvedStackCache) {
            if (revision == this.indexRevision) {
                this.resolvedStackCache
                    .computeIfAbsent(stack, _ -> new HashMap<>())
                    .put(evidenceKey, resolved);
            }
        }
        return resolved;
    }

    @Override
    public ProductIdentity resolveProduct(@Nullable String rawProductId, String displayName) {
        return this.resolver.resolveProduct(rawProductId, displayName);
    }

    @Override
    public ProductIdentity resolveProductName(String displayName) {
        return this.resolver.resolveProductName(displayName);
    }

    @Override
    public void addIndexChangeListener(Runnable listener) {
        this.indexChangeListeners.add(listener);
    }

    @Override
    public void removeIndexChangeListener(Runnable listener) {
        this.indexChangeListeners.remove(listener);
    }

    public void addConversionEventListener(Consumer<ConversionEvent> listener) {
        this.conversionEventListeners.add(listener);
    }

    ConversionIndex baseIndexForRemoteRefresh() {
        var loaded = this.ioIndex;
        if (loaded != null && !loaded.isEmpty()) {
            return loaded;
        }
        return this.currentIndex;
    }

    private RemoteRefreshResult prepareRemoteRefresh(
        boolean allowPartial,
        boolean bypassCommitTtl
    ) throws ConversionRefreshException {
        var handle = new RequestHandle();
        this.activeCatalogHandle.set(handle);
        if (this.closed.get()) {
            handle.cancel();
        }
        RemoteNeuConversionIndexBuilder.BuildResult build;
        try {
            build = RemoteNeuConversionIndexBuilder.build(
                this.baseIndexForRemoteRefresh(),
                this.neuClient(),
                this.httpClient(),
                handle,
                SharedConstants.getCurrentVersion().dataVersion().version(),
                allowPartial,
                bypassCommitTtl);
        } finally {
            this.activeCatalogHandle.compareAndSet(handle, null);
        }
        if (!build.changed()) {
            return new RemoteRefreshResult(build.index(), false, Optional.empty());
        }

        this.ioIndex = build.index();
        Optional<ConversionRefreshException> persistFailure = Optional.empty();
        try {
            ConversionLoader.persistIndex(build.index());
        } catch (Exception err) {
            persistFailure = Optional.of(new ConversionRefreshException(
                ConversionRefreshException.Phase.Persist,
                err.getMessage(),
                err));
        }

        return new RemoteRefreshResult(build.index(), true, persistFailure);
    }

    private BoundedHttpClient httpClient() throws ConversionRefreshException {
        if (this.sharedHttpClient != null) {
            return this.sharedHttpClient;
        }
        var existing = this.ownedHttpClient;
        if (existing != null) {
            return existing;
        }
        synchronized (this.remoteClientLock) {
            if (this.closed.get()) {
                throw new ConversionRefreshException(
                    ConversionRefreshException.Phase.HypixelBazaar,
                    "Conversion index service is closed");
            }
            if (this.ownedHttpClient == null) {
                this.ownedHttpClient = new BoundedHttpClient();
            }
            return this.ownedHttpClient;
        }
    }

    private NeuRepositoryClient neuClient() throws ConversionRefreshException {
        if (this.sharedNeuClient != null) {
            return this.sharedNeuClient;
        }
        var existing = this.ownedNeuClient;
        if (existing != null) {
            return existing;
        }
        synchronized (this.remoteClientLock) {
            if (this.closed.get()) {
                throw new ConversionRefreshException(
                    ConversionRefreshException.Phase.NeuCommit,
                    "Conversion index service is closed");
            }
            if (this.ownedNeuClient == null) {
                this.ownedNeuClient = new NeuRepositoryClient(this.httpClient());
            }
            return this.ownedNeuClient;
        }
    }

    @Override
    public void close() {
        @Nullable
        NeuRepositoryClient ownedNeuToClose;
        @Nullable
        BoundedHttpClient ownedHttpToClose;
        synchronized (this.remoteClientLock) {
            if (!this.closed.compareAndSet(false, true)) {
                return;
            }
            ownedNeuToClose = this.ownedNeuClient;
            this.ownedNeuClient = null;
            ownedHttpToClose = this.ownedHttpClient;
            this.ownedHttpClient = null;
        }
        var activeHandle = this.activeCatalogHandle.getAndSet(null);
        if (activeHandle != null) {
            activeHandle.cancel();
        }
        this.pendingInitialLoad.set(null);
        this.pendingRefresh.set(null);
        this.ioExecutor.shutdownNow();
        try {
            if (ownedNeuToClose != null) {
                ownedNeuToClose.close();
            }
        } finally {
            if (ownedHttpToClose != null) {
                ownedHttpToClose.close();
            }
        }
    }

    void applyRemoteRefresh(RemoteRefreshResult result, boolean manual) {
        this.lastSuccessfulRefreshAt = Optional.of(Instant.now().toString());
        this.lastFailure = result.persistFailure();
        if (result.changed()) {
            this.applyIndex(result.index(), ConversionStatus.IndexLoadSource.RemoteRefresh);
        } else {
            log.debug("Remote conversion refresh unchanged; keeping active conversion index");
        }

        if (result.persistFailure().isPresent()) {
            var failure = result.persistFailure().get();
            log.warn("Refreshed Bazaar conversion index but failed to persist local cache", failure);
            this.emitConversionEvent(new ConversionEvent(
                ConversionEvent.Kind.PersistFailure,
                manual,
                failure.shortMessage()));
        } else {
            this.emitConversionEvent(new ConversionEvent(
                ConversionEvent.Kind.RefreshSuccess,
                manual,
                result.changed(),
                result.index().isComplete()
                    ? ""
                    : "Applied partial index with " + result.index().missingProductIds().size() + " missing products"));
        }
    }

    private void applyIndex(ConversionIndex index, ConversionStatus.IndexLoadSource source) {
        this.currentIndex = index;
        this.activeLoadSource = source;
        this.clearResolvedStackCache();
        this.logIndexSummary(source, index);
        this.notifyIndexChanged();
    }

    private void clearResolvedStackCache() {
        synchronized (this.resolvedStackCache) {
            var size = this.resolvedStackCache.size();
            this.resolvedStackCache.clear();
            this.indexRevision++;
            if (size > 0) {
                log.trace("Cleared product identity cache with {} mappings", size);
            }
        }
        this.stackResolver.clear();
        this.changes.invalidate("conversion index published");
    }

    private void logIndexSummary(ConversionStatus.IndexLoadSource source, ConversionIndex index) {
        var counts = index.sourceCounts();
        long overlayStacks = index.products().values().stream().filter(entry -> entry.itemStack() != null).count();
        long legacyStacks = index.products().values().stream().filter(entry -> entry.legacyItemStack() != null).count();
        long stackSources = index.products().values().stream()
            .filter(entry -> entry.itemStack() != null || entry.legacyItemStack() != null)
            .count();
        log.debug(
            "Applied conversion index from {} ({} products, missing={}, names: neu={}, derived={}, "
                + "stack sources: overlays={}, legacy={}, covered={})",
            source,
            index.size(),
            index.missingProductIds().size(),
            counts.neu(),
            counts.derived(),
            overlayStacks,
            legacyStacks,
            stackSources);
    }

    void handleRefreshFailure(ConversionRefreshException failure, boolean manual) {
        this.lastFailure = Optional.of(failure);
        log.error("Failed to refresh Bazaar conversion index; active index remains unchanged", failure);
        this.emitConversionEvent(new ConversionEvent(
            ConversionEvent.Kind.RefreshFailure,
            manual,
            failure.shortMessage()));
    }

    private void notifyIndexChanged() {
        for (var listener : List.copyOf(this.indexChangeListeners)) {
            try {
                listener.run();
            } catch (RuntimeException err) {
                log.error("Conversion index listener failed", err);
            }
        }
    }

    private void emitConversionEvent(ConversionEvent event) {
        for (var listener : List.copyOf(this.conversionEventListeners)) {
            try {
                listener.accept(event);
            } catch (RuntimeException err) {
                log.error("Conversion event listener failed", err);
            }
        }
    }

    private static Throwable unwrapCause(Throwable err) {
        var current = err;
        while (current instanceof CompletionException && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    private static ConversionRefreshException toRefreshException(Throwable err) {
        if (err instanceof ConversionRefreshException exc) {
            return exc;
        }
        return new ConversionRefreshException(ConversionRefreshException.Phase.Parse, err.getMessage(), err);
    }
}
