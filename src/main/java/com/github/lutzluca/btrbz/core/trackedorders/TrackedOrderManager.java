package com.github.lutzluca.btrbz.core.trackedorders;

import com.github.lutzluca.btrbz.cache.CacheToken;
import com.github.lutzluca.btrbz.core.config.ConfigStore;
import com.github.lutzluca.btrbz.core.trackedorders.TrackedOrderGrouping.GroupMatchKey;
import com.github.lutzluca.btrbz.core.trackedorders.TrackedOrderGrouping.OrderShapeKey;
import com.github.lutzluca.btrbz.core.trackedorders.TrackedOrderStatusEvaluator.BucketEvaluation;
import com.github.lutzluca.btrbz.core.trackedorders.TrackedOrderStatusEvaluator.BucketState;
import com.github.lutzluca.btrbz.core.trackedorders.TrackedOrderStatusEvaluator.GroupKey;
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
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import lombok.Getter;
import lombok.experimental.Accessors;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.Nullable;

@Slf4j
public class TrackedOrderManager {

    static final Duration FRESHNESS_FALLBACK_TIMEOUT = Duration.ofSeconds(30);
    static final Duration CANCEL_HINT_TTL = Duration.ofSeconds(10);
    private static final int COMPACT_FILL_THRESHOLD = 1_000;
    private static final double COMPACT_FILL_TOLERANCE_RATIO = 0.002;

    private final BazaarData bazaarData;
    private final Supplier<OrderManagerConfig> config;
    private final Clock clock;
    private final NotificationSink notificationSink;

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
        this(bazaarData, () -> ConfigStore.get().config().trackedOrders);
    }

    public TrackedOrderManager(BazaarData bazaarData, Supplier<OrderManagerConfig> config) {
        this(bazaarData, config, Clock.systemUTC(), TrackedOrderNotifications::notifyTransition);
    }

    TrackedOrderManager(
        BazaarData bazaarData,
        Supplier<OrderManagerConfig> config,
        Clock clock,
        NotificationSink notificationSink
    ) {
        this.bazaarData = Objects.requireNonNull(bazaarData, "bazaarData");
        this.config = Objects.requireNonNull(config, "config");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.notificationSink = Objects.requireNonNull(notificationSink, "notificationSink");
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
        boolean countUnchanged = existing.size() == incoming.size();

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
                if (this.countFillCompatibleMatches(withoutHint, incoming, false) >= this
                    .countFillCompatibleMatches(existing, incoming, false)) {
                    toRemove.add(existing.remove(hintIndex));
                }
            }
        }

        // When every order still occupies its exact previous slot with compatible fills (no shift),
        // keep the same-slot mapping so an order whose fill just increased does not swap with a sibling.
        if (countUnchanged && allCompatibleSameSlot(existing, incoming)) {
            for (var tracked : existing) {
                int sameSlotIdx = findCompatibleSameSlotMatch(tracked, incoming);
                matchedUpdates.put(tracked.id(), incoming.remove(sameSlotIdx));
            }
            return;
        }

        existing.sort(this.reconciliationOrder());

        for (var tracked : existing) {
            int matchIdx = findBestIncomingMatch(tracked, incoming, countUnchanged);
            if (matchIdx < 0) {
                toRemove.add(tracked);
                continue;
            }
            matchedUpdates.put(tracked.id(), incoming.remove(matchIdx));
        }

        toAdd.addAll(incoming);
    }

    private int countFillCompatibleMatches(
        List<TrackedOrder> existing,
        List<UnfilledOrderInfo> incoming,
        boolean countUnchanged
    ) {
        var sortedExisting = new ArrayList<>(existing);
        sortedExisting.sort(this.reconciliationOrder());
        var remainingIncoming = new ArrayList<>(incoming);
        int matches = 0;
        for (var tracked : sortedExisting) {
            int matchIdx = findBestIncomingMatch(tracked, remainingIncoming, countUnchanged);
            if (matchIdx >= 0) {
                remainingIncoming.remove(matchIdx);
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

    private static boolean allCompatibleSameSlot(
        List<TrackedOrder> existing,
        List<UnfilledOrderInfo> incoming
    ) {
        if (existing.isEmpty() || existing.size() != incoming.size()) {
            return false;
        }
        Set<Integer> claimed = new HashSet<>();
        for (var tracked : existing) {
            int idx = findCompatibleSameSlotMatch(tracked, incoming);
            if (idx < 0 || !claimed.add(idx)) {
                return false;
            }
        }
        return true;
    }

    private static int findCompatibleSameSlotMatch(TrackedOrder tracked, List<UnfilledOrderInfo> candidates) {
        if (tracked.slot < 0) {
            return -1;
        }
        for (int i = 0; i < candidates.size(); i++) {
            var candidate = candidates.get(i);
            if (candidate.slotIdx() == tracked.slot
                && tracked.matches(candidate)
                && isFillCompatible(tracked, candidate)) {
                return i;
            }
        }
        return -1;
    }

    private static int findBestIncomingMatch(
        TrackedOrder tracked,
        List<UnfilledOrderInfo> candidates,
        boolean countUnchanged
    ) {
        int bestIdx = -1;
        int bestDelta = Integer.MAX_VALUE;
        boolean bestSameSlot = false;
        int bestSlot = Integer.MAX_VALUE;

        for (int i = 0; i < candidates.size(); i++) {
            var candidate = candidates.get(i);
            if (!tracked.matches(candidate) || !isFillCompatible(tracked, candidate)) {
                continue;
            }
            int delta = Math.max(0, candidate.filledAmountSnapshot() - tracked.fillAmountSnapshot);
            boolean sameSlot = countUnchanged && tracked.slot >= 0 && candidate.slotIdx() == tracked.slot;
            int slot = candidate.slotIdx();

            boolean better = bestIdx < 0
                || delta < bestDelta
                || (delta == bestDelta && sameSlot && !bestSameSlot)
                || (delta == bestDelta && sameSlot == bestSameSlot && slot < bestSlot);
            if (better) {
                bestIdx = i;
                bestDelta = delta;
                bestSameSlot = sameSlot;
                bestSlot = slot;
            }
        }

        return bestIdx;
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
        if (previousFill < COMPACT_FILL_THRESHOLD) {
            return incomingFill >= previousFill;
        }
        int tolerance = Math.max(1, (int) Math.ceil(tracked.volume * COMPACT_FILL_TOLERANCE_RATIO));
        return incomingFill + tolerance >= previousFill;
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

        List<BucketEvaluation> evaluations = this.statusEvaluator.evaluateBuckets(readyOrders, snapshot);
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
            for (var order : evaluation.orders()) {
                if (isStatusDifferent(order.status, nextOrderStatus)) {
                    order.status = nextOrderStatus;
                    statusChanged = true;
                }
            }

            if (!prevState.sameSemanticState(currState) && this.shouldNotify(prevState, currState, cfg)) {
                pendingNotifications.add(new PendingNotification(
                    evaluation.displayKey(),
                    evaluation.orders(),
                    prevState,
                    currState));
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

    public void addTrackedOrder(TrackedOrder order) {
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
                this::removeTrackedOrder, () -> Notifier.notifyChatCommand(
                    "No matching tracked order found for filled order message. Resync orders",
                    "managebazaarorders"));
    }

    public void addOutstandingOrder(OutstandingOrderInfo info) {
        this.outstandingOrderStore.add(info);
    }

    public void confirmOutstanding(OrderSetup info) {
        this.outstandingOrderStore
            .removeFirstMatch(curr -> curr.matches(info))
            .map(TrackedOrder::new)
            .ifPresentOrElse(
                order -> {
                    Instant baseline = this.bazaarData.currentSnapshot().sourceUpdatedAt().orElse(null);
                    Instant expiresAt = this.clock.instant().plus(FRESHNESS_FALLBACK_TIMEOUT);
                    this.freshnessGates.put(order.id(), new FreshnessGate(baseline, expiresAt));
                    this.addTrackedOrder(order);
                }, () -> {
                    log.info("Failed to find a matching outstanding order for: {}", info);

                    Notifier.notifyChatCommand(
                        String.format(
                            "Failed to find a matching outstanding order for: %s for %sx %s totalling %s | "
                                + "click to resync tracked orders",
                            info.type() == OrderType.Buy ? "Buy Order" : "Sell Offer",
                            info.volume(),
                            info.productName(),
                            Utils.formatDecimal(info.total(), 1, true)),
                        "managebazaarorders");
                });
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
