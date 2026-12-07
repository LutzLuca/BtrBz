package com.github.lutzluca.btrbz.data;

import com.google.gson.Gson;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import net.hypixel.api.reply.skyblock.SkyBlockBazaarReply;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class LiveProductSnapshotTest {
    @Test
    void mapsPlayerSidesSortsMergesDuplicatesAndPreservesTimestamp() {
        var market = new BazaarData();
        var updatedAt = Instant.parse("2026-12-07T04:00:00Z");
        var reply = new Gson().fromJson("""
            {"products":{"ENCHANTED_DIAMOND_BLOCK":{
                "quick_status":{
                    "sellVolume":15000,"sellOrders":42,"sellMovingWeek":120000,
                    "buyVolume":8000,"buyOrders":19,"buyMovingWeek":95000
                },
                "sell_summary":[
                    {"pricePerUnit":202203.1,"amount":100,"orders":1},
                    {"pricePerUnit":202203.5,"amount":50,"orders":2},
                    {"pricePerUnit":202203.5,"amount":25,"orders":1},
                    {"pricePerUnit":0,"amount":99,"orders":1},
                    {"pricePerUnit":202200.0,"amount":-5,"orders":1}
                ],
                "buy_summary":[
                    {"pricePerUnit":205598.4,"amount":40,"orders":2},
                    {"pricePerUnit":205598.1,"amount":12,"orders":1},
                    {"pricePerUnit":"NaN","amount":10,"orders":1}
                ]
            }}}
            """, SkyBlockBazaarReply.class);
        market.publishSnapshot(BazaarData.MarketSnapshot.fromProducts(reply.getProducts(), updatedAt));

        var identity = ProductIdentity.fromRuntime("Enchanted Diamond Block", "ENCHANTED_DIAMOND_BLOCK", null);
        var snapshot = market.liveProduct(identity).orElseThrow();

        Assertions.assertEquals(Optional.of(updatedAt), snapshot.sourceUpdatedAt());
        Assertions.assertEquals(Optional.of(202_203.5), snapshot.highestBuyOrderPrice());
        Assertions.assertEquals(Optional.of(205_598.1), snapshot.lowestSellOfferPrice());
        Assertions.assertEquals(Optional.of(3_394.6), snapshot.spread());

        Assertions.assertEquals(
            List.of(
                new LiveProductSnapshot.PriceLevel(202_203.5, 75, 3),
                new LiveProductSnapshot.PriceLevel(202_203.1, 100, 1)),
            snapshot.buyOrders().levels());
        Assertions.assertEquals(
            List.of(
                new LiveProductSnapshot.PriceLevel(205_598.1, 12, 1),
                new LiveProductSnapshot.PriceLevel(205_598.4, 40, 2)),
            snapshot.sellOffers().levels());

        Assertions.assertEquals(
            Optional.of(new LiveProductSnapshot.SideTotals(15_000, 42, 120_000)),
            snapshot.buyOrders().totals());
        Assertions.assertEquals(
            Optional.of(new LiveProductSnapshot.SideTotals(8_000, 19, 95_000)),
            snapshot.sellOffers().totals());
    }

    @Test
    void missingSideHasNoSpreadAndEmptyBookWhenCleared() {
        var market = new BazaarData();
        var reply = new Gson().fromJson("""
            {"products":{"ONE_SIDED":{
                "sell_summary":[{"pricePerUnit":10.5,"amount":5,"orders":1}],
                "buy_summary":[]
            }}}
            """, SkyBlockBazaarReply.class);
        market.publishSnapshot(BazaarData.MarketSnapshot.fromProducts(reply.getProducts()));

        var identity = ProductIdentity.fromRuntime("One Sided", "ONE_SIDED", null);
        var snapshot = market.liveProduct(identity).orElseThrow();

        Assertions.assertTrue(snapshot.sourceUpdatedAt().isEmpty());
        Assertions.assertEquals(Optional.of(10.5), snapshot.highestBuyOrderPrice());
        Assertions.assertTrue(snapshot.lowestSellOfferPrice().isEmpty());
        Assertions.assertTrue(snapshot.spread().isEmpty());

        market.clearMarketData();
        Assertions.assertTrue(market.liveProduct(identity).isEmpty());
    }
}
