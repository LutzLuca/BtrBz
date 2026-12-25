package com.github.lutzluca.btrbz.data;

import com.google.gson.Gson;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import net.hypixel.api.reply.skyblock.SkyBlockBazaarReply;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class DepthQuoteTest {

    private static final ProductIdentity DIAMOND = ProductIdentity.fromRuntime("Diamond", "DIAMOND", null);

    @Test
    void walksSellOffersAscendingForInstantBuyWithZeroFeeAndPositiveSlippage() {
        var live = snapshot("""
            {"products":{"DIAMOND":{
                "quick_status":{"buyVolume":500,"buyOrders":10,"buyMovingWeek":1000,
                                "sellVolume":500,"sellOrders":10,"sellMovingWeek":1000},
                "buy_summary":[
                    {"pricePerUnit":100.0,"amount":2,"orders":1},
                    {"pricePerUnit":110.0,"amount":1,"orders":1},
                    {"pricePerUnit":120.0,"amount":10,"orders":2}
                ],
                "sell_summary":[
                    {"pricePerUnit":95.0,"amount":10,"orders":1}
                ]
            }}}
            """);

        // Non-terminating division check: qty = 3 -> (2*100 + 1*110) / 3 = 310 / 3 = 103.3333...
        var quote = DepthQuote.quote(live, DepthQuote.Side.InstantBuy, 3, 1.125).orElseThrow();
        Assertions.assertEquals(3, quote.filledQuantity());
        Assertions.assertEquals(0, quote.shortfall());
        Assertions.assertEquals(DepthQuote.Coverage.Full, quote.coverage());
        Assertions.assertEquals(2, quote.levelsConsumed());
        Assertions.assertEquals(100.0, quote.bestUnitPrice());
        Assertions.assertEquals(110.0, quote.worstUnitPrice());
        Assertions.assertEquals(0, BigDecimal.valueOf(310).compareTo(quote.grossTotal()));
        Assertions.assertEquals(0, BigDecimal.ZERO.compareTo(quote.feeAmount()));
        Assertions.assertEquals(0, BigDecimal.valueOf(310).compareTo(quote.netTotal()));
        Assertions.assertEquals(310.0 / 3.0, quote.weightedAveragePrice(), 1e-6);
        Assertions.assertEquals(310.0 / 3.0, quote.effectiveUnitPrice(), 1e-6);
        Assertions.assertEquals(10.0 / 3.0, quote.slippagePercent(), 1e-6);
    }

    @Test
    void walksBuyOrdersDescendingForInstantSellApplyingBazaarTaxAndNonNegativeSlippage() {
        var live = snapshot("""
            {"products":{"DIAMOND":{
                "quick_status":{"buyVolume":100,"buyOrders":5,"buyMovingWeek":1000,
                                "sellVolume":100,"sellOrders":5,"sellMovingWeek":1000},
                "buy_summary":[{"pricePerUnit":105.0,"amount":10,"orders":1}],
                "sell_summary":[
                    {"pricePerUnit":100.0,"amount":4,"orders":1},
                    {"pricePerUnit":90.0,"amount":3,"orders":1}
                ]
            }}}
            """);

        // Non-terminating division check: qty = 7 -> gross = 4*100 + 3*90 = 670; tax 1.25% = 8.375; net = 661.625
        var quote = DepthQuote.quote(live, DepthQuote.Side.InstantSell, 7, 1.25).orElseThrow();
        Assertions.assertEquals(7, quote.filledQuantity());
        Assertions.assertEquals(0, quote.shortfall());
        Assertions.assertEquals(DepthQuote.Coverage.Full, quote.coverage());
        Assertions.assertEquals(100.0, quote.bestUnitPrice());
        Assertions.assertEquals(90.0, quote.worstUnitPrice());
        Assertions.assertEquals(0, new BigDecimal("670").compareTo(quote.grossTotal()));
        Assertions.assertEquals(0, new BigDecimal("8.375").compareTo(quote.feeAmount()));
        Assertions.assertEquals(0, new BigDecimal("661.625").compareTo(quote.netTotal()));
        Assertions.assertEquals(670.0 / 7.0, quote.weightedAveragePrice(), 1e-6);
        Assertions.assertEquals(661.625 / 7.0, quote.effectiveUnitPrice(), 1e-6);
        Assertions.assertTrue(quote.slippagePercent() > 4.28 && quote.slippagePercent() < 4.29);
    }

    @Test
    void distinguishesHiddenDepthExhaustedBookAndUnknownTotalsOnShortfall() {
        var levels = List.of(
            new LiveProductSnapshot.PriceLevel(10.0, 50, 1),
            new LiveProductSnapshot.PriceLevel(12.0, 50, 1));

        var hidden = DepthQuote.quoteLevels(
            levels,
            Optional.of(new LiveProductSnapshot.SideTotals(500, 10, 1000)),
            DepthQuote.Side.InstantBuy,
            250,
            1.125).orElseThrow();
        Assertions.assertEquals(100, hidden.filledQuantity());
        Assertions.assertEquals(150, hidden.shortfall());
        Assertions.assertEquals(100, hidden.visibleDepthTotal());
        Assertions.assertEquals(OptionalLong.of(500), hidden.totalBookVolume());
        Assertions.assertEquals(DepthQuote.Coverage.PartialHiddenDepth, hidden.coverage());

        var exhausted = DepthQuote.quoteLevels(
            levels,
            Optional.of(new LiveProductSnapshot.SideTotals(100, 2, 1000)),
            DepthQuote.Side.InstantBuy,
            250,
            1.125).orElseThrow();
        Assertions.assertEquals(DepthQuote.Coverage.ExhaustedBook, exhausted.coverage());

        var unknown = DepthQuote.quoteLevels(
            levels,
            Optional.empty(),
            DepthQuote.Side.InstantBuy,
            250,
            1.125).orElseThrow();
        Assertions.assertEquals(DepthQuote.Coverage.PartialUnknownDepth, unknown.coverage());
    }

    @Test
    void returnsEmptyForNonPositiveQuantityOrEmptyBook() {
        Assertions.assertTrue(DepthQuote.quoteLevels(
            List.of(), Optional.empty(), DepthQuote.Side.InstantBuy, 64, 1.125).isEmpty());
        Assertions.assertTrue(DepthQuote.quoteLevels(
            List.of(new LiveProductSnapshot.PriceLevel(10.0, 100, 1)),
            Optional.empty(),
            DepthQuote.Side.InstantBuy,
            0,
            1.125).isEmpty());
    }

    private static LiveProductSnapshot snapshot(String json) {
        var reply = new Gson().fromJson(json, SkyBlockBazaarReply.class);
        return BazaarData.MarketSnapshot.fromProducts(reply.getProducts(), Instant.EPOCH)
            .liveProduct(DIAMOND)
            .orElseThrow();
    }
}
