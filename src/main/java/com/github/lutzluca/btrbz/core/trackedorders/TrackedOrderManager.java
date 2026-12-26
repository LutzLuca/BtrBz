package com.github.lutzluca.btrbz.core.trackedorders;

import com.github.lutzluca.btrbz.cache.CacheToken;
import com.github.lutzluca.btrbz.core.config.ConfigStore;
import com.github.lutzluca.btrbz.core.trackedorders.TrackedOrderGrouping.GroupMatchKey;
import com.github.lutzluca.btrbz.core.trackedorders.TrackedOrderGrouping.OrderShapeKey;
import com.github.lutzluca.btrbz.core.trackedorders.TrackedOrderStatusEvaluator.BucketEvaluation;
import com.github.lutzluca.btrbz.core.trackedorders.TrackedOrderStatusEvaluator.BucketState;
import com.github.lutzluca.btrbz.core.trackedorders.TrackedOrderStatusEvaluator.GroupKey;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.BazaarData.MarketSnapshot;
import com.github.lutzluca.btrbz.data.BazaarMessageDispatcher.BazaarMessage.OrderFilled;
import com.github.lutzluca.btrbz.data.BazaarMessageDispatcher.BazaarMessage.OrderSetup;
import com.github.lutzluca.btrbz.data.OrderModels.OrderInfo;
import com.github.lutzluca.btrbz.data.OrderModels.OrderInfo.FilledOrderInfo;
import com.github.lutzluca.btrbz.data.OrderModels.OrderInfo.UnfilledOrderInfo;
import com.github.lutzluca.btrbz.data.OrderModels.OrderStatus;
import com.github.lutzluca.btrbz.data.OrderModels.OrderType;
import com.github.lutzluca.btrbz.data.OrderModels.OutstandingOrderInfo;
import com.github.lutzluca.btrbz.data.OrderModels.TrackedOrder;
import com.github.lutzluca.btrbz.data.OrderModels.TrackedOrderId;
import com.github.lutzluca.btrbz.data.ProductIdentity;
import com.github.lutzluca.btrbz.data.TimedStore;
import com.github.lutzluca.btrbz.utils.Notifier;
import com.github.lutzluca.btrbz.utils.Utils;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import lombok.Getter;
import lombok.experimental.Accessors;
import lombok.extern.slf4j.Slf4j;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

@Slf4j
public class TrackedOrderManager {

    static final Duration FRESHNESS_FALLBACK_TIMEOUT = Duration.ofSeconds(30);
    static final Duration CANCEL_HINT_TTL = Duration.ofSeconds(10);
    private static final int COMPACT_FILL_THRESHOLD = 1_000;
    private static final double SINGLE_COMPACT_FILL_TOLERANCE_RATIO = 0.001;
    private static final double DOUBLE_COMPACT_FILL_TOLERANCE_RATIO = 0.002;

    private final BazaarData bazaarData;
    private final Supplier<OrderManagerConfig> config;
    private final Clock clock;
    private final NotificationSink notificationSink;
    private final BooleanSupplier remoteBazaarAccess;

    private final List<TrackedOrder> trackedOrders = new ArrayList<>();
    private final List<TrackedOrder> displayOrders = new ArrayList<>();
    private final Map<TrackedOrderId, Long> creationSequences = new HashMap<>();
    private final Map<TrackedOrderId, FreshnessGate> freshnessGates = new HashMap<>();
    private final Map<GroupMatchKey, BucketState> previousBucketStates = new HashMap<>();
    private long nextCreationSequence;
    private final TimedStore<OutstandingOrderInfo> outstandingOrderStore;
    private final TrackedOrderProductUpdater productUpdater;
    private final TrackedOrderStatusEvaluator statusEvaluator = new TrackedOrderStatusEvaluator();

    private @Nullable TrackedOrderId activeOrderOptionsId;
    private @Nullable PendingCancelHint pendingCancelHint;

    @Getter
    @Accessors(fluent = true)
    private final CacheToken dataChanges = CacheToken.named("tracked-orders.data");
    @Getter
    @Accessors(fluent = true)
    private int filledOrderCount;

    private final List<Consumer<TrackedOrder>> onOrderAddedListeners = new ArrayList<>();
    private final List<Consumer<TrackedOrder>> onOrderRemovedListeners = new ArrayList<>();
    private final List<Consumer<TrackedOrder>> onOrderUpdatedListeners = new ArrayList<>();
    private final List<Runnable> onOrdersResetListeners = new ArrayList<>();
    private Consumer<List<OrderInfo>> onSyncCompletedCallback = _ -> {};

    public TrackedOrderManager(BazaarData bazaarData) {
        this(bazaarData, () -> ConfigStore.get().config().trackedOrders, () -> true);
    }

    public TrackedOrderManager(BazaarData bazaarData, BooleanSupplier remoteBazaarAccess) {
        this(bazaarData, () -> ConfigStore.get().config().trackedOrders, remoteBazaarAccess);
    }

    public TrackedOrderManager(BazaarData bazaarData, Supplier<OrderManagerConfig> config) {
        this(bazaarData, config, () -> true);
    }

    public TrackedOrderManager(
        BazaarData bazaarData,
        Supplier<OrderManagerConfig> config,
        BooleanSupplier remoteBazaarAccess
    ) {
        this(
            bazaarData,
            config,
            Clock.systemUTC(),
            (key, orders, prev, curr, data, cfg) -> TrackedOrderNotifications.notifyTransition(
                key, orders, prev, curr, data, cfg, remoteBazaarAccess.getAsBoolean()),
            remoteBazaarAccess);
    }

    TrackedOrderManager(
        BazaarData bazaarData,
        Supplier<OrderManagerConfig> config,
        Clock clock,
        NotificationSink notificationSink
    ) {
        this(bazaarData, config, clock, notificationSink, () -> true);
    }

    TrackedOrderManager(
        BazaarData bazaarData,
        Supplier<OrderManagerConfig> config,
        Clock clock,
        NotificationSink notificationSink,
        BooleanSupplier remoteBazaarAccess
    ) {
        this.bazaarData = Objects.requireNonNull(bazaarData, "bazaarData");
        this.config = Objects.requireNonNull(config, "config");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.notificationSink = Objects.requireNonNull(notificationSink, "notificationSink");
        this.remoteBazaarAccess = Objects.requireNonNull(remoteBazaarAccess, "remoteBazaarAccess");
        this.productUpdater = new TrackedOrderProductUpdater(bazaarData.catalog());
        this.outstandingOrderStore = new TimedStore<>(15_000L);
        this.bazaarData.addIndexChangeListener(this::refreshTrackedOrderProducts);
    }

    private void refreshTrackedOrderProducts() {
        this.trackedOrders
            .forEach(order -> this.updateTrackedProduct(order, this.productUpdater.resolveCurrentProduct(order)));
    }

    private void updateTrackedProduct(TrackedOrder order, ProductIdentity product) {
        var mergedProduct = this.productUpdater.strongestProduct(order.product, product, order.uiProductName);
        var oldKey = TrackedOrderGrouping.productKey(order.product, order.uiProductName);
        var oldProductName = order.productName;
        var newKey = TrackedOrderGrouping.productKey(mergedProduct, order.uiProductName);
        if (oldKey.equals(newKey)
            && oldProductName.equals(mergedProduct.strippedName())
            && order.product.equals(mergedProduct)) {
            return;
        }

        var oldBucketKey = GroupMatchKey.from(order);
        order.applyProduct(mergedProduct);

        if (oldKey.equals(newKey)) {
            log.debug(
                "Updated tracked order display name for {} from '{}' to '{}'",
                newKey,
                oldProductName,
                order.productName);
            this.dataChanges.invalidate("tracked order product updated");
            this.notifyOrderUpdated(order);
            return;
        }

        // The previous status belongs to the old grouping key; the next market poll recomputes it normally.
        order.status = new OrderStatus.Unknown();
        this.previousBucketStates.remove(oldBucketKey);
        this.previousBucketStates.remove(GroupMatchKey.from(order));
        log.debug(
            "Updated tracked order identity from {} to {} using UI product '{}'",
            oldKey,
            newKey,
            order.uiProductName);
        this.dataChanges.invalidate("tracked order product updated");
        this.notifyOrderUpdated(order);
    }

    private void notifyOrderUpdated(TrackedOrder order) {
        this.onOrderUpdatedListeners.forEach(listener -> listener.accept(order));
    }

    public void addOnOrderAddedListener(Consumer<TrackedOrder> listener) {
        this.onOrderAddedListeners.add(listener);
    }

    /**
     * Add a listener for when an individual order is removed.
     * <p>
     * <b>Note:</b> This listener is NOT called when the entire list is cleared via {@link #resetTrackedOrders()}.
     * Use {@link #addOnOrdersResetListener(Runnable)} to handle batch clears.
     */
    public void addOnOrderRemovedListener(Consumer<TrackedOrder> listener) {
        this.onOrderRemovedListeners.add(listener);
    }

    public void addOnOrderUpdatedListener(Consumer<TrackedOrder> listener) {
        this.onOrderUpdatedListeners.add(listener);
    }

    public void addOnOrdersResetListener(Runnable listener) {
        this.onOrdersResetListeners.add(listener);
    }

    public void afterOrderSync(Consumer<List<OrderInfo>> cb) {
        this.onSyncCompletedCallback = cb;
    }

    public void observeOrderClick(OrderInfo info) {
        this.activeOrderOptionsId = null;
        if (info.hasUnclaimed()) {
            return;
        }
        int slotIdx = info.slotIdx();
        for (var tracked : this.trackedOrders) {
            if (tracked.slot == slotIdx && tracked.matches(info)) {
                this.activeOrderOptionsId = tracked.id();
                return;
            }
        }
    }

    public void observeCancelOrderClick() {
        if (this.activeOrderOptionsId != null) {
            this.pendingCancelHint = new PendingCancelHint(
                this.activeOrderOptionsId,
                this.clock.instant().plus(CANCEL_HINT_TTL));
        }
    }

    public void clearActiveOrderSelection() {
        this.activeOrderOptionsId = null;
    }

    public void syncOrders(List<OrderInfo> parsedOrders) {
        log.debug("Syncing orders with parsed order from the UI: {}", parsedOrders);
        var snapshot = List.copyOf(parsedOrders);

        var filledOrders = new ArrayList<FilledOrderInfo>();
        var unfilledOrders = new ArrayList<UnfilledOrderInfo>();
        for (var order : snapshot) {
            switch (order) {
                case FilledOrderInfo filled -> filledOrders.add(filled);
                case UnfilledOrderInfo unfilled -> unfilledOrders.add(unfilled);
                case OrderInfo.ExpiredOrderInfo _ -> {
                }
            }
        }

        if (this.filledOrderCount != filledOrders.size()) {
            this.filledOrderCount = filledOrders.size();
            this.dataChanges.invalidate("filled order count synchronized");
        }

        Instant now = this.clock.instant();
        TrackedOrderId cancelledHint = this.pendingCancelHint != null
            && now.isBefore(this.pendingCancelHint.expiresAt())
                ? this.pendingCancelHint.orderId()
                : null;
        this.pendingCancelHint = null;
        this.activeOrderOptionsId = null;

        Map<OrderShapeKey, List<TrackedOrder>> existingByShape = new LinkedHashMap<>();
        for (var tracked : this.trackedOrders) {
            existingByShape.computeIfAbsent(OrderShapeKey.from(tracked), _ -> new ArrayList<>()).add(tracked);
        }

        Map<OrderShapeKey, List<UnfilledOrderInfo>> incomingByShape = new LinkedHashMap<>();
        for (var unfilled : unfilledOrders) {
            incomingByShape.computeIfAbsent(OrderShapeKey.from(unfilled), _ -> new ArrayList<>()).add(unfilled);
        }

        var toRemove = new ArrayList<TrackedOrder>();
        var toAdd = new ArrayList<UnfilledOrderInfo>();
        Map<TrackedOrderId, UnfilledOrderInfo> matchedUpdates = new HashMap<>();

        for (var entry : existingByShape.entrySet()) {
            var existingInShape = entry.getValue();
            var incomingInShape = new ArrayList<>(incomingByShape.getOrDefault(entry.getKey(), List.of()));
            incomingInShape.sort(Comparator.comparingInt(UnfilledOrderInfo::slotIdx));

            for (var cluster : clusterCompatibleOrders(existingInShape, incomingInShape)) {
                this.reconcileCluster(cluster, cancelledHint, matchedUpdates, toRemove, toAdd);
            }
        }

        for (var entry : incomingByShape.entrySet()) {
            if (!existingByShape.containsKey(entry.getKey())) {
                var incoming = new ArrayList<>(entry.getValue());
                incoming.sort(Comparator.comparingInt(UnfilledOrderInfo::slotIdx));
                toAdd.addAll(incoming);
            }
        }

        for (var tracked : List.copyOf(this.trackedOrders)) {
            var info = matchedUpdates.get(tracked.id());
            if (info == null) {
                continue;
            }
            this.updateTrackedProduct(tracked, info.product());
            int slot = info.slotIdx();
            int fill = info.filledAmountSnapshot();

            if (tracked.slot != slot || tracked.fillAmountSnapshot != fill) {
                tracked.slot = slot;
                tracked.fillAmountSnapshot = fill;
                this.dataChanges.invalidate("tracked order slot or fill updated");
                this.notifyOrderUpdated(tracked);
            }
        }

        toRemove.forEach(this::removeTrackedOrder);
        toAdd.stream()
            .sorted(Comparator.comparingInt(UnfilledOrderInfo::slotIdx))
            .map(TrackedOrder::new)
            .forEach(this::addTrackedOrder);

        this.pruneBucketStates();
        this.onSyncCompletedCallback.accept(snapshot);
    }

    private void reconcileCluster(
        OrderCluster cluster,
        @Nullable TrackedOrderId cancelledHint,
        Map<TrackedOrderId, UnfilledOrderInfo> matchedUpdates,
        List<TrackedOrder> toRemove,
        List<UnfilledOrderInfo> toAdd
    ) {
        var existing = new ArrayList<>(cluster.existing());
        var incoming = new ArrayList<>(cluster.incoming());

        if (cancelledHint != null && incoming.size() < existing.size()) {
            int hintIndex = -1;
            for (int i = 0; i < existing.size(); i++) {
                if (existing.get(i).id().equals(cancelledHint)) {
                    hintIndex = i;
                    break;
                }
            }
            if (hintIndex >= 0) {
                var withoutHint = new ArrayList<>(existing);
                withoutHint.remove(hintIndex);
                if (this.countFillCompatibleMatches(withoutHint, incoming) >= this
                    .countFillCompatibleMatches(existing, incoming)) {
                    toRemove.add(existing.remove(hintIndex));
                }
            }
        }

        // When the remaining cluster size matches incoming and every order has a distinct known
        // slot whose relative slot order stays fill-compatible, keep that mapping so a newly
        // filling order (including after an unrelated shift or accepted cancellation) does not
        // swap identities with a 0-fill sibling.
        boolean countUnchanged = existing.size() == incoming.size();
        if (countUnchanged && applyCompatibleRelativeSlotOrder(existing, incoming, matchedUpdates)) {
            return;
        }

        existing.sort(this.reconciliationOrder());
        int[] matchForExisting = computeMaximumMatching(existing, incoming);
        boolean[] incomingMatched = new boolean[incoming.size()];
        for (int i = 0; i < existing.size(); i++) {
            int matchIdx = matchForExisting[i];
            if (matchIdx < 0) {
                toRemove.add(existing.get(i));
                continue;
            }
            incomingMatched[matchIdx] = true;
            matchedUpdates.put(existing.get(i).id(), incoming.get(matchIdx));
        }

        for (int j = 0; j < incoming.size(); j++) {
            if (!incomingMatched[j]) {
                toAdd.add(incoming.get(j));
            }
        }
    }

    private int countFillCompatibleMatches(
        List<TrackedOrder> existing,
        List<UnfilledOrderInfo> incoming
    ) {
        var sortedExisting = new ArrayList<>(existing);
        sortedExisting.sort(this.reconciliationOrder());
        int[] matching = computeMaximumMatching(sortedExisting, incoming);
        int matches = 0;
        for (int idx : matching) {
            if (idx >= 0) {
                matches++;
            }
        }
        return matches;
    }

    private Comparator<TrackedOrder> reconciliationOrder() {
        return Comparator
            .comparingInt((TrackedOrder order) -> order.fillAmountSnapshot)
            .reversed()
            .thenComparingInt(order -> order.slot >= 0 ? order.slot : Integer.MAX_VALUE)
            .thenComparingLong(order -> this.creationSequences.getOrDefault(order.id(), Long.MAX_VALUE));
    }

    private static List<OrderCluster> clusterCompatibleOrders(
        List<TrackedOrder> existing,
        List<UnfilledOrderInfo> incoming
    ) {
        boolean[] visitedExisting = new boolean[existing.size()];
        boolean[] visitedIncoming = new boolean[incoming.size()];
        var clusters = new ArrayList<OrderCluster>();

        for (int i = 0; i < existing.size(); i++) {
            if (visitedExisting[i]) {
                continue;
            }
            var clusterExisting = new ArrayList<TrackedOrder>();
            var clusterIncoming = new ArrayList<UnfilledOrderInfo>();
            var existingQueue = new ArrayList<Integer>();
            var incomingQueue = new ArrayList<Integer>();
            visitedExisting[i] = true;
            existingQueue.add(i);

            while (!existingQueue.isEmpty() || !incomingQueue.isEmpty()) {
                while (!existingQueue.isEmpty()) {
                    var tracked = existing.get(existingQueue.removeFirst());
                    clusterExisting.add(tracked);
                    for (int j = 0; j < incoming.size(); j++) {
                        if (!visitedIncoming[j] && tracked.matches(incoming.get(j))) {
                            visitedIncoming[j] = true;
                            incomingQueue.add(j);
                        }
                    }
                }
                while (!incomingQueue.isEmpty()) {
                    var info = incoming.get(incomingQueue.removeFirst());
                    clusterIncoming.add(info);
                    for (int j = 0; j < existing.size(); j++) {
                        if (!visitedExisting[j] && existing.get(j).matches(info)) {
                            visitedExisting[j] = true;
                            existingQueue.add(j);
                        }
                    }
                }
            }

            clusterIncoming.sort(Comparator.comparingInt(UnfilledOrderInfo::slotIdx));
            clusters.add(new OrderCluster(clusterExisting, clusterIncoming));
        }

        for (int j = 0; j < incoming.size(); j++) {
            if (!visitedIncoming[j]) {
                clusters.add(new OrderCluster(List.of(), List.of(incoming.get(j))));
            }
        }
        return clusters;
    }

    private static boolean applyCompatibleRelativeSlotOrder(
        List<TrackedOrder> existing,
        List<UnfilledOrderInfo> incoming,
        Map<TrackedOrderId, UnfilledOrderInfo> matchedUpdates
    ) {
        if (existing.isEmpty() || existing.size() != incoming.size()) {
            return false;
        }
        var existingBySlot = new ArrayList<>(existing);
        existingBySlot.sort(Comparator.comparingInt(order -> order.slot));
        int previousSlot = -1;
        for (int i = 0; i < existingBySlot.size(); i++) {
            var tracked = existingBySlot.get(i);
            if (tracked.slot < 0 || tracked.slot == previousSlot) {
                return false;
            }
            previousSlot = tracked.slot;
            var candidate = incoming.get(i);
            if (!tracked.matches(candidate) || !isFillCompatible(tracked, candidate)) {
                return false;
            }
        }
        for (int i = 0; i < existingBySlot.size(); i++) {
            matchedUpdates.put(existingBySlot.get(i).id(), incoming.get(i));
        }
        return true;
    }

    private static int[] computeMaximumMatching(
        List<TrackedOrder> sortedExisting,
        List<UnfilledOrderInfo> incoming
    ) {
        int[] matchForIncoming = new int[incoming.size()];
        Arrays.fill(matchForIncoming, -1);
        List<int[]> preferredCandidates = new ArrayList<>(sortedExisting.size());
        for (var tracked : sortedExisting) {
            preferredCandidates.add(compatibleIncomingIndicesByPreference(tracked, incoming));
        }

        for (int u = 0; u < sortedExisting.size(); u++) {
            boolean[] visited = new boolean[incoming.size()];
            augmentMatch(u, preferredCandidates, matchForIncoming, visited);
        }

        int[] matchForExisting = new int[sortedExisting.size()];
        Arrays.fill(matchForExisting, -1);
        for (int v = 0; v < matchForIncoming.length; v++) {
            if (matchForIncoming[v] >= 0) {
                matchForExisting[matchForIncoming[v]] = v;
            }
        }
        return matchForExisting;
    }

    private static boolean augmentMatch(
        int u,
        List<int[]> preferredCandidates,
        int[] matchForIncoming,
        boolean[] visited
    ) {
        int[] candidates = preferredCandidates.get(u);
        for (int v : candidates) {
            if (!visited[v] && matchForIncoming[v] < 0) {
                visited[v] = true;
                matchForIncoming[v] = u;
                return true;
            }
        }
        for (int v : candidates) {
            if (visited[v]) {
                continue;
            }
            visited[v] = true;
            if (augmentMatch(matchForIncoming[v], preferredCandidates, matchForIncoming, visited)) {
                matchForIncoming[v] = u;
                return true;
            }
        }
        return false;
    }

    private static int[] compatibleIncomingIndicesByPreference(
        TrackedOrder tracked,
        List<UnfilledOrderInfo> candidates
    ) {
        var compatible = new ArrayList<Integer>();
        for (int i = 0; i < candidates.size(); i++) {
            var candidate = candidates.get(i);
            if (tracked.matches(candidate) && isFillCompatible(tracked, candidate)) {
                compatible.add(i);
            }
        }
        compatible.sort(Comparator
            .comparingInt((Integer idx) -> Math.max(
                0,
                candidates.get(idx).filledAmountSnapshot() - tracked.fillAmountSnapshot))
            .thenComparingInt(idx -> candidates.get(idx).slotIdx()));
        int[] result = new int[compatible.size()];
        for (int i = 0; i < compatible.size(); i++) {
            result[i] = compatible.get(i);
        }
        return result;
    }

    private static boolean isFillCompatible(TrackedOrder tracked, UnfilledOrderInfo incoming) {
        int previousFill = tracked.fillAmountSnapshot;
        int incomingFill = incoming.filledAmountSnapshot();
        if (previousFill <= 0) {
            return true;
        }
        if (incomingFill <= 0) {
            return false;
        }
        if (previousFill >= COMPACT_FILL_THRESHOLD) {
            int tolerance = Math.max(1, (int) Math.ceil(tracked.volume * DOUBLE_COMPACT_FILL_TOLERANCE_RATIO));
            return incomingFill + tolerance >= previousFill;
        }
        if (incomingFill >= previousFill) {
            return true;
        }
        int singleTolerance = Math.max(1, (int) Math.ceil(tracked.volume * SINGLE_COMPACT_FILL_TOLERANCE_RATIO));
        return incomingFill + singleTolerance >= COMPACT_FILL_THRESHOLD
            && incomingFill + singleTolerance >= previousFill;
    }

    private void removeTrackedOrder(TrackedOrder order) {
        if (this.trackedOrders.remove(order)) {
            this.displayOrders.remove(order);
            this.creationSequences.remove(order.id());
            this.freshnessGates.remove(order.id());
            if (order.id().equals(this.activeOrderOptionsId)) {
                this.activeOrderOptionsId = null;
            }
            if (this.pendingCancelHint != null && order.id().equals(this.pendingCancelHint.orderId())) {
                this.pendingCancelHint = null;
            }
            this.pruneBucketStates();
            this.dataChanges.invalidate("tracked order removed");
            this.onOrderRemovedListeners.forEach(listener -> listener.accept(order));
        }
    }

    private void pruneBucketStates() {
        Set<GroupMatchKey> activeKeys = new HashSet<>();
        for (var order : this.trackedOrders) {
            activeKeys.add(GroupMatchKey.from(order));
        }
        this.previousBucketStates.keySet().retainAll(activeKeys);
    }

    public void onBazaarUpdate(MarketSnapshot snapshot) {
        if (!snapshot.available()) {
            if (!this.trackedOrders.isEmpty()) {
                log.debug("Market unavailable; resetting {} tracked order statuses", this.trackedOrders.size());
            }
            this.trackedOrders.forEach(order -> order.status = new OrderStatus.Unknown());
            this.previousBucketStates.clear();
            this.dataChanges.invalidate("market unavailable");
            return;
        }

        Instant now = this.clock.instant();
        var readyOrders = new ArrayList<TrackedOrder>(this.trackedOrders.size());
        boolean statusChanged = false;

        for (var order : this.trackedOrders) {
            if (this.isFreshnessSatisfied(order, snapshot, now)) {
                this.freshnessGates.remove(order.id());
                readyOrders.add(order);
            } else if (!(order.status instanceof OrderStatus.Unknown)) {
                order.status = new OrderStatus.Unknown();
                statusChanged = true;
            }
        }

        List<BucketEvaluation> evaluations = this.statusEvaluator.evaluateBuckets(
            readyOrders,
            snapshot);
        this.pruneBucketStates();
        var cfg = this.config.get();
        var pendingNotifications = new ArrayList<PendingNotification>();

        for (var evaluation : evaluations) {
            BucketState prevState = this.previousBucketStates.getOrDefault(
                evaluation.matchKey(),
                BucketState.Unknown.INSTANCE);
            BucketState currState = evaluation.state();
            this.previousBucketStates.put(evaluation.matchKey(), currState);

            OrderStatus nextOrderStatus = currState.toOrderStatus();
            var existingMembers = new ArrayList<TrackedOrder>();
            var newlyEvaluated = new ArrayList<TrackedOrder>();
            for (var order : evaluation.orders()) {
                if (order.status instanceof OrderStatus.Unknown) {
                    newlyEvaluated.add(order);
                } else {
                    existingMembers.add(order);
                }
                if (isStatusDifferent(order.status, nextOrderStatus)) {
                    order.status = nextOrderStatus;
                    statusChanged = true;
                }
            }

            if (cfg.groupOrders) {
                if (!prevState.sameSemanticState(currState) && this.shouldNotify(prevState, currState, cfg)) {
                    pendingNotifications.add(new PendingNotification(
                        evaluation.displayKey(),
                        evaluation.orders(),
                        prevState,
                        currState));
                }
            } else {
                if (!existingMembers.isEmpty()
                    && !prevState.sameSemanticState(currState)
                    && this.shouldNotify(prevState, currState, cfg)) {
                    pendingNotifications.add(new PendingNotification(
                        evaluation.displayKey(),
                        existingMembers,
                        prevState,
                        currState));
                }
                if (!newlyEvaluated.isEmpty()
                    && this.shouldNotify(BucketState.Unknown.INSTANCE, currState, cfg)) {
                    pendingNotifications.add(new PendingNotification(
                        evaluation.displayKey(),
                        newlyEvaluated,
                        BucketState.Unknown.INSTANCE,
                        currState));
                }
            }
        }

        if (statusChanged) {
            this.dataChanges.invalidate("tracked order status updated");
        }

        for (var notification : pendingNotifications) {
            try {
                this.notificationSink.notify(
                    notification.key(),
                    notification.orders(),
                    notification.prev(),
                    notification.curr(),
                    this.bazaarData,
                    cfg);
            } catch (RuntimeException err) {
                log.warn("Failed to dispatch tracked order notification for {}", notification.key(), err);
            }
        }
    }

    private boolean isFreshnessSatisfied(TrackedOrder order, MarketSnapshot snapshot, Instant now) {
        var gate = this.freshnessGates.get(order.id());
        if (gate == null) {
            return true;
        }
        if (!now.isBefore(gate.expiresAt())) {
            return true;
        }

        var snapshotTime = snapshot.sourceUpdatedAt();
        if (snapshotTime.isEmpty()) {
            return gate.baselineSnapshotTime() == null;
        }
        if (gate.baselineSnapshotTime() != null && !snapshotTime.get().isAfter(gate.baselineSnapshotTime())) {
            return false;
        }

        if (order.product.bazaarProductId().isEmpty() || !snapshot.contains(order.product)) {
            return false;
        }
        var summaries = snapshot.summariesForOrderType(order.product, order.type);
        if (summaries == null || summaries.isEmpty()) {
            return false;
        }
        double marketBest = summaries.getFirst().getPricePerUnit();
        return TrackedOrderStatusEvaluator.isAtOrBetterThan(order.type, marketBest, order.pricePerUnit);
    }

    private static boolean isStatusDifferent(OrderStatus previous, OrderStatus current) {
        if (!previous.sameVariant(current)) {
            return true;
        }
        return previous instanceof OrderStatus.Undercut previousUndercut
            && current instanceof OrderStatus.Undercut currentUndercut
            && Double.compare(previousUndercut.amount, currentUndercut.amount) != 0;
    }

    private boolean shouldNotify(BucketState prev, BucketState curr, OrderManagerConfig cfg) {
        return cfg.enabled && switch (curr) {
            case BucketState.Top _ -> {
                if (!cfg.notifyBest) {
                    yield false;
                }
                if (cfg.onlyOnPriorityRegain) {
                    yield !(prev instanceof BucketState.Unknown);
                }
                yield true;
            }
            case BucketState.Matched _ -> cfg.notifyMatched;
            case BucketState.Undercut _ -> cfg.notifyUndercut;
            case BucketState.SelfUndercut _ -> cfg.notifySelfUndercut;
            case BucketState.Unknown _ -> false;
        };
    }

    public void cancelOutstandingOrders() {
        this.outstandingOrderStore.clear();
    }

    public void resetTrackedOrders() {
        var removedSize = this.trackedOrders.size();
        this.trackedOrders.clear();
        this.displayOrders.clear();
        this.creationSequences.clear();
        this.freshnessGates.clear();
        this.previousBucketStates.clear();
        this.activeOrderOptionsId = null;
        this.pendingCancelHint = null;
        this.nextCreationSequence = 0L;
        this.filledOrderCount = 0;
        this.dataChanges.invalidate("tracked orders reset");

        log.info("Reset tracked orders (removed {})", removedSize);
        this.onOrdersResetListeners.forEach(Runnable::run);
    }

    public List<TrackedOrder> getTrackedOrders() {
        return List.copyOf(this.displayOrders);
    }

    public List<TrackedOrderSnapshot> currentOrders() {
        return this.displayOrders.stream()
            .map(order -> TrackedOrderSnapshot.from(order, this.creationSequences.getOrDefault(order.id(), 0L)))
            .toList();
    }

    /** Creation chronology, independent of the session-owned manual display order. */
    public List<TrackedOrderId> creationOrder() {
        return this.trackedOrders.stream().map(TrackedOrder::id).toList();
    }

    public boolean reorder(TrackedOrderId orderId, int dropIndex) {
        Optional<TrackedOrder> matchingOrder = this.displayOrders
            .stream()
            .filter(order -> order.id().equals(orderId))
            .findFirst();
        if (matchingOrder.isEmpty() || dropIndex < 0 || dropIndex > this.displayOrders.size()) {
            return false;
        }

        var order = matchingOrder.get();
        int sourceIdx = this.displayOrders.indexOf(order);
        int insertionIdx = dropIndex > sourceIdx ? dropIndex - 1 : dropIndex;

        if (insertionIdx == sourceIdx) {
            return false;
        }

        this.displayOrders.remove(sourceIdx);
        insertionIdx = Math.min(insertionIdx, this.displayOrders.size());
        this.displayOrders.add(insertionIdx, order);

        this.dataChanges.invalidate("tracked orders reordered");
        return true;
    }

    /**
     * Tracks a newly placed order (from chat setup or quick flip) behind a freshness gate so
     * lagging market snapshots do not produce premature best/self-undercut evaluations.
     */
    public void trackCreatedOrder(TrackedOrder order) {
        Instant baseline = this.bazaarData.currentSnapshot().sourceUpdatedAt().orElse(null);
        Instant expiresAt = this.clock.instant().plus(FRESHNESS_FALLBACK_TIMEOUT);
        this.freshnessGates.put(order.id(), new FreshnessGate(baseline, expiresAt));
        this.addTrackedOrder(order);
    }

    void addTrackedOrder(TrackedOrder order) {
        this.trackedOrders.add(order);
        this.displayOrders.add(order);
        this.creationSequences.put(order.id(), this.nextCreationSequence++);
        this.dataChanges.invalidate("tracked order added");
        this.onOrderAddedListeners.forEach(listener -> listener.accept(order));
    }

    public record TrackedOrderSnapshot(
        TrackedOrderId id,
        ProductIdentity product,
        String productName,
        String uiProductName,
        OrderType type,
        int volume,
        double pricePerUnit,
        OrderStatus status,
        int slot,
        int fillAmountSnapshot,
        long creationSequence
    ) {
        private static TrackedOrderSnapshot from(TrackedOrder order, long creationSequence) {
            return new TrackedOrderSnapshot(
                order.id(),
                order.product,
                order.productName,
                order.uiProductName,
                order.type,
                order.volume,
                order.pricePerUnit,
                order.status,
                order.slot,
                order.fillAmountSnapshot,
                creationSequence);
        }
    }

    public void handleOrderFilled(OrderFilled info) {
        this.filledOrderCount++;
        this.dataChanges.invalidate("filled order count changed");
        var orderingFactor = info.type() == OrderType.Buy ? -1 : 1;

        // noinspection SimplifyStreamApiCallChains
        this.trackedOrders
            .stream()
            .filter(order -> Utils
                .normalizeDisplayName(order.uiProductName)
                .equals(Utils.normalizeDisplayName(info.productName()))
                && order.type == info.type()
                && order.volume == info.volume())
            .sorted((t1, t2) -> orderingFactor * Double.compare(t1.pricePerUnit, t2.pricePerUnit))
            .findFirst()
            .ifPresentOrElse(
                this::removeTrackedOrder, () -> this.notifyOrderResync(
                    "No matching tracked order found for filled order message. Resync orders",
                    "No matching tracked order found for filled order message. "
                        + "Open Manage Orders at the Bazaar to resync tracked orders."));
    }

    public void addOutstandingOrder(OutstandingOrderInfo info) {
        this.outstandingOrderStore.add(info);
    }

    public void confirmOutstanding(OrderSetup info) {
        this.outstandingOrderStore
            .removeFirstMatch(curr -> curr.matches(info))
            .map(TrackedOrder::new)
            .ifPresentOrElse(
                this::trackCreatedOrder, () -> {
                    log.info("Failed to find a matching outstanding order for: {}", info);

                    String summary = String.format(
                        "Failed to find a matching outstanding order for: %s for %sx %s totalling %s",
                        info.type() == OrderType.Buy ? "Buy Order" : "Sell Offer",
                        info.volume(),
                        info.productName(),
                        Utils.formatDecimal(info.total(), 1, true));
                    this.notifyOrderResync(
                        summary + " | click to resync tracked orders",
                        summary + ". Open Manage Orders at the Bazaar to resync tracked orders.");
                });
    }

    private void notifyOrderResync(String remoteCommandMessage, String manualMessage) {
        if (this.remoteBazaarAccess.getAsBoolean()) {
            Notifier.notifyChatCommand(remoteCommandMessage, "managebazaarorders");
            return;
        }
        Notifier.notifyPlayer(Notifier.prefix()
            .append(Component.literal(manualMessage).withStyle(UiStyles.label())));
    }

    @FunctionalInterface
    interface NotificationSink {
        void notify(
            GroupKey key,
            List<TrackedOrder> orders,
            BucketState prev,
            BucketState curr,
            BazaarData bazaarData,
            OrderManagerConfig cfg
        );
    }

    private record FreshnessGate(@Nullable Instant baselineSnapshotTime, Instant expiresAt) {}

    private record PendingCancelHint(TrackedOrderId orderId, Instant expiresAt) {}

    private record OrderCluster(List<TrackedOrder> existing, List<UnfilledOrderInfo> incoming) {}

    private record PendingNotification(
        GroupKey key,
        List<TrackedOrder> orders,
        BucketState prev,
        BucketState curr
    ) {}
}
