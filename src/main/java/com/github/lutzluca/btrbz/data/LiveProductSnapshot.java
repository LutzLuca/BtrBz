package com.github.lutzluca.btrbz.data;

import com.github.lutzluca.btrbz.data.BazaarData.BazaarProduct;
import com.github.lutzluca.btrbz.data.BazaarData.OrderSummary;
import com.github.lutzluca.btrbz.data.BazaarData.SideActivity;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.TreeMap;

/** Immutable market book snapshot using the player's order-side terminology. */
public record LiveProductSnapshot(
    ProductIdentity product,
    Optional<Instant> sourceUpdatedAt,
    MarketSide buyOrders,
    MarketSide sellOffers
) {
    /** Highest open buy order price (instant-sell price). */
    public Optional<Double> highestBuyOrderPrice() {
        return this.buyOrders.levels().stream().findFirst().map(PriceLevel::price);
    }

    /** Lowest open sell offer price (instant-buy price). */
    public Optional<Double> lowestSellOfferPrice() {
        return this.sellOffers.levels().stream().findFirst().map(PriceLevel::price);
    }

    /** Exact difference between lowest sell offer and highest buy order. */
    public Optional<Double> spread() {
        return this.lowestSellOfferPrice().flatMap(sellOffer -> this.highestBuyOrderPrice()
            .map(buyOrder -> BigDecimal.valueOf(sellOffer).subtract(BigDecimal.valueOf(buyOrder)).doubleValue()));
    }

    static LiveProductSnapshot fromProduct(
        ProductIdentity identity,
        Optional<Instant> sourceUpdatedAt,
        BazaarProduct raw
    ) {
        var activity = raw.activity();
        var buyTotals = activity == null ? Optional.<SideTotals>empty() : totals(activity.buyOrders());
        var sellTotals = activity == null ? Optional.<SideTotals>empty() : totals(activity.sellOffers());
        return new LiveProductSnapshot(
            identity,
            sourceUpdatedAt,
            side(raw.buyOrders(), Comparator.reverseOrder(), buyTotals),
            side(raw.sellOffers(), Comparator.naturalOrder(), sellTotals));
    }

    private static Optional<SideTotals> totals(SideActivity activity) {
        return activity.listedItems() >= 0 && activity.orders() >= 0 && activity.movingWeek() >= 0
            ? Optional.of(new SideTotals(activity.listedItems(), activity.orders(), activity.movingWeek()))
            : Optional.empty();
    }

    private static MarketSide side(
        List<OrderSummary> summaries,
        Comparator<Double> order,
        Optional<SideTotals> totals
    ) {
        var levels = new TreeMap<Double, PriceLevel>(order);
        if (summaries != null) {
            for (var summary : summaries) {
                if (summary == null
                    || !Double.isFinite(summary.pricePerUnit())
                    || summary.pricePerUnit() <= 0
                    || summary.amount() <= 0
                    || summary.orders() <= 0) {
                    continue;
                }
                var level = new PriceLevel(summary.pricePerUnit(), summary.amount(), summary.orders());
                levels.merge(level.price(), level, (left, right) -> new PriceLevel(
                    left.price(),
                    saturatedAdd(left.items(), right.items()),
                    saturatedAdd(left.orders(), right.orders())));
            }
        }
        return new MarketSide(List.copyOf(levels.values()), totals);
    }

    private static long saturatedAdd(long left, long right) {
        return left > Long.MAX_VALUE - right ? Long.MAX_VALUE : left + right;
    }

    public record MarketSide(List<PriceLevel> levels, Optional<SideTotals> totals) {
        public MarketSide {
            levels = List.copyOf(levels);
        }
    }

    public record PriceLevel(double price, long items, long orders) {}

    public record SideTotals(long items, long orders, long movingWeek) {}
}
