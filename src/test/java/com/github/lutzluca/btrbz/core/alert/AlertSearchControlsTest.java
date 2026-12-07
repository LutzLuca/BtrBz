package com.github.lutzluca.btrbz.core.alert;

import com.github.lutzluca.btrbz.core.ui.ProductSearchControls;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.google.gson.Gson;
import net.hypixel.api.reply.skyblock.SkyBlockBazaarReply;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class AlertSearchControlsTest {
    @Test
    void availabilityChangesEmptyResultEqualityAndHintsInBothDirections() {
        var data = new BazaarData();
        var waiting = ProductSearchControls.marketResults(data, "unmatched");
        Assertions.assertTrue(waiting.matches().isEmpty());
        Assertions.assertFalse(waiting.emptyHint().isEmpty());
        Assertions.assertFalse(ProductSearchControls.marketResults(data, "").emptyHint().isEmpty());

        data.publishSnapshot(BazaarData.MarketSnapshot.fromProducts(new Gson().fromJson("""
            {"products":{"OTHER":{"sell_summary":[],"buy_summary":[]}}}
            """, SkyBlockBazaarReply.class).getProducts()));
        var ready = ProductSearchControls.marketResults(data, "unmatched");

        Assertions.assertEquals(waiting.matches(), ready.matches());
        Assertions.assertNotEquals(waiting, ready);
        Assertions.assertNotEquals(waiting.emptyHint(), ready.emptyHint());
        Assertions.assertTrue(ProductSearchControls.marketResults(data, "").emptyHint().isEmpty());
        Assertions.assertNotEquals(ProductSearchControls.marketResults(data, "").emptyHint(), ready.emptyHint());
        Assertions.assertEquals(ready, ProductSearchControls.marketResults(data, "unmatched"));

        data.clearMarketData();
        Assertions.assertEquals(waiting, ProductSearchControls.marketResults(data, "unmatched"));
    }
}
