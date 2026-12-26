package com.github.lutzluca.btrbz.data;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;

/**
 * Walks visible top-30 order-book price levels for a target quantity to compute exact
 * weighted cost or proceeds, Bazaar seller fees, slippage, and depth shortfall.
 */
public record DepthQuote(
    Side side,
    long requestedQuantity,
    long filledQuantity,
    long shortfall,
    long visibleDepthTotal,
    OptionalLong totalBookVolume,
    int levelsConsumed,
    double bestUnitPrice,
    double worstUnitPrice,
    double weightedAveragePrice,
    double effectiveUnitPrice,
    BigDecimal grossTotal,
    BigDecimal feeAmount,
    BigDecimal netTotal,
    double feePercent,
    double slippagePercent,
    Coverage coverage
) {
    private static final MathContext CALC_CONTEXT = MathContext.DECIMAL64;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    public enum Side {
        /** Walks open sell offers ({@code buy_summary}, lowest price first) with 0% Bazaar fee. */
        InstantBuy,
        /** Walks open buy orders ({@code sell_summary}, highest price first) with Bazaar seller tax. */
        InstantSell
    }

    public enum Coverage {
        /** Requested quantity is fully covered within visible top-30 levels. */
        Full,
        /** Top-30 visible levels ran out, while quick_status reports deeper open volume beyond them. */
        PartialHiddenDepth,
        /** Visible book ran out and quick_status reports no additional open volume beyond it. */
        ExhaustedBook,
        /** Top-30 visible levels ran out and total open book volume is unavailable. */
        PartialUnknownDepth
    }

    public boolean isPartial() {
        return this.shortfall > 0;
    }

    public static Optional<DepthQuote> quote(
        LiveProductSnapshot live,
        Side side,
        long requestedQuantity,
        double sellTaxPercent
    ) {
        Objects.requireNonNull(live, "live");
        Objects.requireNonNull(side, "side");
        var marketSide = switch (side) {
            case InstantBuy -> live.sellOffers();
            case InstantSell -> live.buyOrders();
        };
        return quoteLevels(marketSide.levels(), marketSide.totals(), side, requestedQuantity, sellTaxPercent);
    }

    public static Optional<DepthQuote> quoteLevels(
        List<LiveProductSnapshot.PriceLevel> levels,
        Optional<LiveProductSnapshot.SideTotals> totals,
        Side side,
        long requestedQuantity,
        double sellTaxPercent
    ) {
        Objects.requireNonNull(levels, "levels");
        Objects.requireNonNull(totals, "totals");
        Objects.requireNonNull(side, "side");
        if (requestedQuantity <= 0 || levels.isEmpty()) {
            return Optional.empty();
        }

        double clampedTax = side == Side.InstantSell && Double.isFinite(sellTaxPercent)
            ? Math.clamp(sellTaxPercent, 0.0, 100.0)
            : 0.0;

        long visibleDepthTotal = 0;
        long remaining = requestedQuantity;
        long filled = 0;
        int levelsConsumed = 0;
        double bestPrice = Double.NaN;
        double worstPrice = Double.NaN;
        BigDecimal grossTotal = BigDecimal.ZERO;

        for (var level : levels) {
            if (level == null
                || level.items() <= 0
                || !Double.isFinite(level.price())
                || level.price() <= 0) {
                continue;
            }
            visibleDepthTotal = saturatedAdd(visibleDepthTotal, level.items());
            if (remaining <= 0) {
                continue;
            }
            long take = Math.min(remaining, level.items());
            if (levelsConsumed == 0) {
                bestPrice = level.price();
            }
            worstPrice = level.price();
            levelsConsumed++;
            grossTotal = grossTotal.add(BigDecimal.valueOf(level.price()).multiply(BigDecimal.valueOf(take)));
            filled += take;
            remaining -= take;
        }

        if (filled <= 0 || !Double.isFinite(bestPrice)) {
            return Optional.empty();
        }

        BigDecimal filledDec = BigDecimal.valueOf(filled);
        BigDecimal feeAmount = side == Side.InstantSell && clampedTax > 0.0
            ? grossTotal.multiply(BigDecimal.valueOf(clampedTax))
                .divide(HUNDRED, 4, RoundingMode.HALF_UP)
            : BigDecimal.ZERO;
        BigDecimal netTotal = side == Side.InstantSell
            ? grossTotal.subtract(feeAmount)
            : grossTotal;

        BigDecimal weightedAvg = grossTotal.divide(filledDec, CALC_CONTEXT);
        BigDecimal effectiveUnit = netTotal.divide(filledDec, CALC_CONTEXT);

        BigDecimal bestDec = BigDecimal.valueOf(bestPrice);
        BigDecimal priceDelta = switch (side) {
            case InstantBuy -> weightedAvg.subtract(bestDec);
            case InstantSell -> bestDec.subtract(weightedAvg);
        };
        double slippagePct = bestDec.signum() > 0
            ? Math.max(0.0, priceDelta.multiply(HUNDRED).divide(bestDec, CALC_CONTEXT).doubleValue())
            : 0.0;

        long shortfall = requestedQuantity - filled;
        OptionalLong totalBookVolume = totals
            .filter(t -> t.items() >= 0)
            .map(t -> OptionalLong.of(t.items()))
            .orElseGet(OptionalLong::empty);

        Coverage coverage;
        if (shortfall == 0) {
            coverage = Coverage.Full;
        } else if (totalBookVolume.isEmpty()) {
            coverage = Coverage.PartialUnknownDepth;
        } else if (totalBookVolume.getAsLong() > visibleDepthTotal) {
            coverage = Coverage.PartialHiddenDepth;
        } else {
            coverage = Coverage.ExhaustedBook;
        }

        return Optional.of(new DepthQuote(
            side,
            requestedQuantity,
            filled,
            shortfall,
            visibleDepthTotal,
            totalBookVolume,
            levelsConsumed,
            bestPrice,
            worstPrice,
            weightedAvg.doubleValue(),
            effectiveUnit.doubleValue(),
            grossTotal,
            feeAmount,
            netTotal,
            clampedTax,
            slippagePct,
            coverage));
    }

    private static long saturatedAdd(long left, long right) {
        return left > Long.MAX_VALUE - right ? Long.MAX_VALUE : left + right;
    }
}
