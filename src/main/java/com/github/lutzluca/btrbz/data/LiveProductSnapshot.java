package com.github.lutzluca.btrbz.data;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.TreeMap;
import net.hypixel.api.reply.skyblock.SkyBlockBazaarReply.Product;
import net.hypixel.api.reply.skyblock.SkyBlockBazaarReply.Product.Summary;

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
        Product raw
    ) {
        // Hypixel action-based naming is inverted relative to player order sides:
        // sell_summary / sellVolume / sellOrders / sellMovingWeek describe open buy orders,
        // buy_summary / buyVolume / buyOrders / buyMovingWeek describe open sell offers.
        var status = raw.getQuickStatus();
        var buyTotals = status == null
            ? Optional.<SideTotals>empty()
            : totals(status.getSellVolume(), status.getSellOrders(), status.getSellMovingWeek());
        var sellTotals = status == null
            ? Optional.<SideTotals>empty()
            : totals(status.getBuyVolume(), status.getBuyOrders(), status.getBuyMovingWeek());
        return new LiveProductSnapshot(
            identity,
            sourceUpdatedAt,
            side(raw.getSellSummary(), Comparator.reverseOrder(), buyTotals),
            side(raw.getBuySummary(), Comparator.naturalOrder(), sellTotals));
    }

    private static Optional<SideTotals> totals(long items, long orders, long movingWeek) {
        return items >= 0 && orders >= 0 && movingWeek >= 0
            ? Optional.of(new SideTotals(items, orders, movingWeek))
            : Optional.empty();
    }

    private static MarketSide side(
        List<Summary> summaries,
        Comparator<Double> order,
        Optional<SideTotals> totals
    ) {
        var levels = new TreeMap<Double, PriceLevel>(order);
        if (summaries != null) {
            for (var summary : summaries) {
                if (summary == null
                    || !Double.isFinite(summary.getPricePerUnit())
                    || summary.getPricePerUnit() <= 0
                    || summary.getAmount() <= 0
                    || summary.getOrders() <= 0) {
                    continue;
                }
                var level = new PriceLevel(summary.getPricePerUnit(), summary.getAmount(), summary.getOrders());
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
