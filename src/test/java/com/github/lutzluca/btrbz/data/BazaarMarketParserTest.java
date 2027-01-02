package com.github.lutzluca.btrbz.data;

import com.github.lutzluca.btrbz.data.BazaarData.OrderSummary;
import com.google.gson.stream.JsonReader;
import java.io.IOException;
import java.io.StringReader;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class BazaarMarketParserTest {

    @Test
    void parsesEnvelopeIndependentOfFieldOrderAndPreservesRawSidesAndNonFiniteQuotes() throws IOException {
        String json = """
            {
              "products": {
                "DIAMOND": {
                  "buy_summary": [
                    {"pricePerUnit": 120.5, "amount": 50, "orders": 2},
                    {"pricePerUnit": "Infinity", "amount": 1, "orders": 1}
                  ],
                  "sell_summary": [
                    {"pricePerUnit": 110.0, "amount": 0, "orders": 1},
                    {"pricePerUnit": 110.0, "amount": 25, "orders": 3},
                    {"pricePerUnit": "NaN", "amount": 4, "orders": 1}
                  ],
                  "quick_status": {
                    "productId": "DIAMOND",
                    "sellPrice": 110.0,
                    "sellVolume": 1500,
                    "sellMovingWeek": 42000,
                    "sellOrders": 12,
                    "buyPrice": 120.5,
                    "buyVolume": 900,
                    "buyMovingWeek": 31000,
                    "buyOrders": 7
                  },
                  "unknown_extra": {"nested": [1, 2, 3]}
                },
                "NO_STATUS": {
                  "sell_summary": null,
                  "buy_summary": []
                }
              },
              "lastUpdated": 1700000000000,
              "success": true,
              "extraTopLevel": "ignored"
            }
            """;

        var parsed = parse(json);
        Assertions.assertEquals(1_700_000_000_000L, parsed.lastUpdated());
        Assertions.assertEquals(Instant.ofEpochMilli(1_700_000_000_000L),
            parsed.snapshot().sourceUpdatedAt().orElseThrow());
        Assertions.assertEquals(2, parsed.snapshot().size());

        var diamond = ProductIdentity.fromRuntime("Diamond", "DIAMOND", null);
        var lists = parsed.snapshot().getOrderLists(diamond);
        // Raw ordering, zero-item ghost entries, duplicates, and NaN/Infinity preserved for downstream contracts.
        Assertions.assertEquals(3, lists.buyOrders().size());
        Assertions.assertEquals(new OrderSummary(110.0, 0, 1), lists.buyOrders().get(0));
        Assertions.assertEquals(new OrderSummary(110.0, 25, 3), lists.buyOrders().get(1));
        Assertions.assertTrue(Double.isNaN(lists.buyOrders().get(2).pricePerUnit()));

        Assertions.assertEquals(2, lists.sellOffers().size());
        Assertions.assertEquals(new OrderSummary(120.5, 50, 2), lists.sellOffers().get(0));
        Assertions.assertTrue(Double.isInfinite(lists.sellOffers().get(1).pricePerUnit()));

        var activity = parsed.snapshot().productActivity(diamond).orElseThrow();
        Assertions.assertEquals(12, activity.buyOrders().orders());
        Assertions.assertEquals(1500, activity.buyOrders().listedItems());
        Assertions.assertEquals(42_000, activity.buyOrders().movingWeek());
        Assertions.assertEquals(7, activity.sellOffers().orders());
        Assertions.assertEquals(900, activity.sellOffers().listedItems());
        Assertions.assertEquals(31_000, activity.sellOffers().movingWeek());

        var noStatus = ProductIdentity.fromRuntime("No Status", "NO_STATUS", null);
        Assertions.assertTrue(parsed.snapshot().productActivity(noStatus).isEmpty());
        Assertions.assertTrue(parsed.snapshot().getOrderLists(noStatus).buyOrders().isEmpty());
    }

    @Test
    void rejectsMalformedEnvelopesDuplicatesAndTrailingContent() {
        List<String> invalidPayloads = List.of(
            "{\"success\":false,\"lastUpdated\":1700000000000,\"products\":{\"A\":{}}}",
            "{\"success\":true,\"lastUpdated\":0,\"products\":{\"A\":{}}}",
            "{\"success\":true,\"lastUpdated\":1700000000000,\"products\":{}}",
            "{\"success\":true,\"lastUpdated\":1700000000000,\"products\":{\"A\":null}}",
            "{\"success\":true,\"lastUpdated\":1700000000000,\"products\":{\"A\":{},\"A\":{}}}",
            "{\"success\":true,\"success\":true,\"lastUpdated\":1700000000000,\"products\":{\"A\":{}}}",
            "{\"success\":true,\"lastUpdated\":1700000000000,"
                + "\"products\":{\"A\":{\"sell_summary\":[],\"sell_summary\":[]}}}",
            "{\"success\":true,\"lastUpdated\":1700000000000,\"products\":{\"A\":{}}} {}",
            "{\"success\":true,\"lastUpdated\":1700000000000,"
                + "\"products\":{\"A\":{\"sell_summary\":[{\"pricePerUnit\":NaN}]}}}");

        for (String payload : invalidPayloads) {
            Assertions.assertThrows(IOException.class, () -> parse(payload), "Expected rejection for: " + payload);
        }
    }

    @Test
    void enforcesPerSideSummaryCap() {
        var sb = new StringBuilder(
            "{\"success\":true,\"lastUpdated\":1700000000000,\"products\":{\"A\":{\"sell_summary\":[");
        for (int i = 0; i <= BazaarMarketParser.MAX_SUMMARIES_PER_SIDE; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append("{\"pricePerUnit\":1,\"amount\":1,\"orders\":1}");
        }
        sb.append("]}}}");

        var err = Assertions.assertThrows(IOException.class, () -> parse(sb.toString()));
        Assertions.assertTrue(err.getMessage().contains("maximum summaries per side"));
    }

    private static BazaarMarketParser.ParsedMarketReply parse(String json) throws IOException {
        try (var reader = new JsonReader(new StringReader(json))) {
            return BazaarMarketParser.parseReply(reader);
        }
    }
}
