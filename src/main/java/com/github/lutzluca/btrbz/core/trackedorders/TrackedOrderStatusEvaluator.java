package com.github.lutzluca.btrbz.core.trackedorders;

import com.github.lutzluca.btrbz.core.trackedorders.TrackedOrderGrouping.GroupMatchKey;
import com.github.lutzluca.btrbz.core.trackedorders.TrackedOrderGrouping.SideKey;
import com.github.lutzluca.btrbz.data.BazaarData.MarketSnapshot;
import com.github.lutzluca.btrbz.data.OrderModels.OrderStatus;
import com.github.lutzluca.btrbz.data.OrderModels.OrderType;
import com.github.lutzluca.btrbz.data.OrderModels.TrackedOrder;
import com.github.lutzluca.btrbz.data.ProductIdentity;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import net.hypixel.api.reply.skyblock.SkyBlockBazaarReply.Product.Summary;

/** Evaluates tracked orders collectively by (product, side, price) bucket against a market snapshot. */
@Slf4j
final class TrackedOrderStatusEvaluator {

    List<BucketEvaluation> evaluateBuckets(
        List<TrackedOrder> trackedOrders,
        MarketSnapshot snapshot,
        Map<GroupMatchKey, BucketState> previousStates
    ) {
        if (trackedOrders.isEmpty()) {
            return List.of();
        }

        Map<SideKey, Map<GroupMatchKey, List<TrackedOrder>>> bySide = new LinkedHashMap<>();
        for (var order : trackedOrders) {
            var matchKey = GroupMatchKey.from(order);
            bySide
                .computeIfAbsent(matchKey.sideKey(), _ -> new LinkedHashMap<>())
                .computeIfAbsent(matchKey, _ -> new ArrayList<>())
                .add(order);
        }

        var evaluations = new ArrayList<BucketEvaluation>();
        for (var sideEntry : bySide.entrySet()) {
            this.evaluateSide(sideEntry.getKey(), sideEntry.getValue(), snapshot, previousStates, evaluations);
        }
        return evaluations;
    }

    private void evaluateSide(
        SideKey sideKey,
        Map<GroupMatchKey, List<TrackedOrder>> priceBuckets,
        MarketSnapshot snapshot,
        Map<GroupMatchKey, BucketState> previousStates,
        List<BucketEvaluation> out
    ) {
        var representative = priceBuckets.values().iterator().next().getFirst();
        var summaries = this.resolveSummaries(representative, snapshot);
        if (summaries == null || summaries.isEmpty()) {
            for (var entry : priceBuckets.entrySet()) {
                var orders = entry.getValue();
                out.add(new BucketEvaluation(
                    entry.getKey(),
                    GroupKey.from(orders.getFirst()),
                    List.copyOf(orders),
                    BucketState.Unknown.INSTANCE));
            }
            return;
        }

        var topSummary = summaries.getFirst();
        double bestMarketPrice = topSummary.getPricePerUnit();
        Comparator<Double> bestFirst = sideKey.type() == OrderType.Buy
            ? Comparator.reverseOrder()
            : Comparator.naturalOrder();

        double bestOwnPrice = priceBuckets.keySet().stream()
            .map(GroupMatchKey::pricePerUnit)
            .min(bestFirst)
            .orElseThrow();
        boolean ownBestAtMarketTop = isAtOrBetterThan(sideKey.type(), bestOwnPrice, bestMarketPrice);
        double effectiveBestPrice = isStrictlyBetterThan(sideKey.type(), bestOwnPrice, bestMarketPrice)
            ? bestOwnPrice
            : bestMarketPrice;

        for (var entry : priceBuckets.entrySet()) {
            var matchKey = entry.getKey();
            var orders = List.copyOf(entry.getValue());
            var previousState = previousStates.getOrDefault(matchKey, BucketState.Unknown.INSTANCE);
            var state = evaluateBucket(
                sideKey.type(),
                matchKey.pricePerUnit(),
                orders,
                summaries,
                topSummary,
                bestMarketPrice,
                effectiveBestPrice,
                bestOwnPrice,
                ownBestAtMarketTop,
                previousState);
            out.add(new BucketEvaluation(matchKey, GroupKey.from(orders.getFirst()), orders, state));
        }
    }

    private List<Summary> resolveSummaries(TrackedOrder representative, MarketSnapshot snapshot) {
        if (representative.product.bazaarProductId().isEmpty()) {
            log.warn("Tracked order product has no market id: '{}'", representative.productName);
            return List.of();
        }
        if (!snapshot.contains(representative.product)) {
            log.warn("No product found for tracked order product {}", representative.product);
            return List.of();
        }
        var summaries = snapshot.summariesForOrderType(representative.product, representative.type);
        if (summaries == null || summaries.isEmpty()) {
            log.debug("Unable to determine market summaries for product {}", representative.product);
            return List.of();
        }
        return summaries;
    }

    private static BucketState evaluateBucket(
        OrderType type,
        double price,
        List<TrackedOrder> orders,
        List<Summary> summaries,
        Summary topSummary,
        double bestMarketPrice,
        double effectiveBestPrice,
        double bestOwnPrice,
        boolean ownBestAtMarketTop,
        BucketState previousState
    ) {
        if (Double.compare(price, effectiveBestPrice) == 0) {
            if (isStrictlyBetterThan(type, price, bestMarketPrice)) {
                return BucketState.Top.INSTANCE;
            }
            int marketOrders = (int) topSummary.getOrders();
            int externalOrders = Math.max(0, marketOrders - orders.size());
            if (externalOrders == 0) {
                return BucketState.Top.INSTANCE;
            }
            long localRemaining = 0;
            for (var order : orders) {
                localRemaining += Math.max(0, order.volume - order.fillAmountSnapshot);
            }
            // Hypixel keeps cancelled orders in Summary.orders as 0-item tombstones until the
            // price level empties, so entering Matched requires remaining external items. Once
            // already Matched, however, an unobserved partial fill on our own order can drop
            // estimated externalItems to 0 while a competitor is still live, so stay Matched.
            int externalItems = (int) Math.min(
                Integer.MAX_VALUE,
                Math.max(0L, topSummary.getAmount() - localRemaining));
            if (externalItems == 0) {
                if (previousState instanceof BucketState.Matched) {
                    return new BucketState.Matched(externalOrders, 0);
                }
                return BucketState.Top.INSTANCE;
            }
            int activeExternalOrders = Math.min(externalOrders, externalItems);
            return new BucketState.Matched(activeExternalOrders, externalItems);
        }

        double undercutAmount = Math.abs(effectiveBestPrice - price);
        if (ownBestAtMarketTop) {
            return new BucketState.SelfUndercut(bestOwnPrice, undercutAmount);
        }

        int ordersAhead = 0;
        int itemsAhead = 0;
        for (var summary : summaries) {
            if (!isStrictlyBetterThan(type, summary.getPricePerUnit(), price)) {
                break;
            }
            ordersAhead += (int) summary.getOrders();
            itemsAhead += (int) summary.getAmount();
        }
        return new BucketState.Undercut(undercutAmount, ordersAhead, itemsAhead);
    }

    static boolean isStrictlyBetterThan(OrderType type, double candidate, double reference) {
        return switch (type) {
            case Buy -> Double.compare(candidate, reference) > 0;
            case Sell -> Double.compare(candidate, reference) < 0;
        };
    }

    static boolean isAtOrBetterThan(OrderType type, double candidate, double reference) {
        return Double.compare(candidate, reference) == 0 || isStrictlyBetterThan(type, candidate, reference);
    }

    record BucketEvaluation(
        GroupMatchKey matchKey,
        GroupKey displayKey,
        List<TrackedOrder> orders,
        BucketState state
    ) {}

    record GroupKey(String productName, ProductIdentity product, OrderType type, double pricePerUnit) {

        static GroupKey from(TrackedOrder order) {
            return new GroupKey(
                order.productName,
                order.product,
                order.type,
                order.pricePerUnit);
        }
    }

    sealed interface BucketState
        permits BucketState.Unknown, BucketState.Top, BucketState.Matched,
        BucketState.SelfUndercut, BucketState.Undercut {

        default OrderStatus toOrderStatus() {
            return switch (this) {
                case Unknown _ -> new OrderStatus.Unknown();
                case Top _ -> new OrderStatus.Top();
                case Matched _ -> new OrderStatus.Matched();
                case SelfUndercut selfUndercut -> new OrderStatus.Undercut(selfUndercut.undercutAmount());
                case Undercut undercut -> new OrderStatus.Undercut(undercut.undercutAmount());
            };
        }

        default boolean sameSemanticState(BucketState other) {
            return switch (this) {
                case Unknown _ -> other instanceof Unknown;
                case Top _ -> other instanceof Top;
                case Matched _ -> other instanceof Matched;
                case Undercut _ -> other instanceof Undercut;
                case SelfUndercut self -> other instanceof SelfUndercut otherSelf
                    && Double.compare(self.bestOwnPrice(), otherSelf.bestOwnPrice()) == 0;
            };
        }

        record Unknown() implements BucketState {
            static final Unknown INSTANCE = new Unknown();
        }

        record Top() implements BucketState {
            static final Top INSTANCE = new Top();
        }

        record Matched(int externalOrders, int externalItems) implements BucketState {}

        record SelfUndercut(double bestOwnPrice, double undercutAmount) implements BucketState {}

        record Undercut(double undercutAmount, int ordersAhead, int itemsAhead) implements BucketState {}
    }
}
