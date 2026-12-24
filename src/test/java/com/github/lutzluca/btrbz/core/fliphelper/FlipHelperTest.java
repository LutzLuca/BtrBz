package com.github.lutzluca.btrbz.core.fliphelper;

import com.github.lutzluca.btrbz.core.trackedorders.OrderManagerConfig;
import com.github.lutzluca.btrbz.core.trackedorders.TrackedOrderManager;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.BazaarData.MarketSnapshot;
import com.github.lutzluca.btrbz.data.BazaarMessageDispatcher.BazaarMessage;
import com.github.lutzluca.btrbz.data.OrderModels.OrderInfo;
import com.github.lutzluca.btrbz.data.OrderModels.OrderStatus;
import com.github.lutzluca.btrbz.data.OrderModels.OrderType;
import com.github.lutzluca.btrbz.data.ProductIdentity;
import java.lang.reflect.Field;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import net.hypixel.api.reply.skyblock.SkyBlockBazaarReply;
import net.hypixel.api.reply.skyblock.SkyBlockBazaarReply.Product;
import net.hypixel.api.reply.skyblock.SkyBlockBazaarReply.Product.Summary;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class FlipHelperTest {
    @Test
    void pendingCancellationRetainsSelectionButWorkflowResetClearsIt() {
        var data = new BazaarData();
        var context = new FlipProductContext();
        var selected = ProductIdentity.fromRuntime("Test Product", "TEST", null);
        var submissions = new FlipSubmissionTracker();
        var orders = new TrackedOrderManager(data);
        var helper = new FlipHelper(data, context, submissions, orders);
        helper.onOrderClick(new OrderInfo.FilledOrderInfo(selected, "Test Product", OrderType.Buy,
            10, 100, 10, 10, 0));

        helper.cancelPendingFlip();

        Assertions.assertEquals(selected, context.getSelectedProduct().orElseThrow());

        helper.resetWorkflow();

        Assertions.assertTrue(context.getSelectedProduct().isEmpty());
    }

    @Test
    void handleFlippedAddsTrackedSellOrderOnlyWhenSubmissionWasRecorded() {
        var data = new BazaarData();
        var context = new FlipProductContext();
        var product = ProductIdentity.fromRuntime("Enchanted Diamond", "ENCHANTED_DIAMOND", null);
        var submissions = new FlipSubmissionTracker();
        var orders = new TrackedOrderManager(data);
        var helper = new FlipHelper(data, context, submissions, orders);

        // Unrecorded flip relies on later Bazaar Orders sync rather than inventing a price.
        helper.handleFlipped(new BazaarMessage.OrderFlipped(64, "Enchanted Diamond", 64_000.0));
        Assertions.assertTrue(orders.getTrackedOrders().isEmpty());

        submissions.recordSubmittedFlip(product, 999.9);
        helper.handleFlipped(new BazaarMessage.OrderFlipped(64, "Enchanted Diamond", 63_993.6));

        Assertions.assertEquals(1, orders.getTrackedOrders().size());
        var tracked = orders.getTrackedOrders().getFirst();
        Assertions.assertEquals(OrderType.Sell, tracked.type);
        Assertions.assertEquals(64, tracked.volume);
        Assertions.assertEquals(999.9, tracked.pricePerUnit);
        Assertions.assertEquals(product, tracked.product);
    }

    @Test
    void handleFlippedInstallsFreshnessGateSoLaggingSnapshotKeepsOfferUnknown() {
        var data = new BazaarData();
        var productIdentity = ProductIdentity.fromRuntime("Enchanted Diamond", "ENCHANTED_DIAMOND", null);
        var baseline = Instant.parse("2026-12-24T01:00:00Z");

        var oldMarket = product("ENCHANTED_DIAMOND");
        setBuySummaries(oldMarket, List.of(summary(oldMarket, 1_000.0, 64, 1)));
        var baselineSnapshot = MarketSnapshot.fromProducts(Map.of("ENCHANTED_DIAMOND", oldMarket), baseline);
        data.publishSnapshot(baselineSnapshot);

        var cfg = new OrderManagerConfig();
        cfg.enabled = false;
        var context = new FlipProductContext();
        var submissions = new FlipSubmissionTracker();
        var orders = new TrackedOrderManager(data, () -> cfg);
        orders.syncOrders(List.of(new OrderInfo.UnfilledOrderInfo(
            productIdentity, "Enchanted Diamond", OrderType.Sell, 64, 1_000.0, 0, 0, 19)));
        orders.onBazaarUpdate(baselineSnapshot);
        Assertions.assertInstanceOf(OrderStatus.Top.class, orders.getTrackedOrders().getFirst().status);

        var helper = new FlipHelper(data, context, submissions, orders);
        submissions.recordSubmittedFlip(productIdentity, 999.9);
        helper.handleFlipped(new BazaarMessage.OrderFlipped(64, "Enchanted Diamond", 63_993.6));

        var existing = orders.getTrackedOrders().get(0);
        var flipped = orders.getTrackedOrders().get(1);

        // Lagging market snapshot must keep the newly flipped sell offer Unknown instead of
        // prematurely self-undercutting the existing offer.
        orders.onBazaarUpdate(MarketSnapshot.fromProducts(
            Map.of("ENCHANTED_DIAMOND", oldMarket), baseline.plusSeconds(1)));
        Assertions.assertInstanceOf(OrderStatus.Top.class, existing.status);
        Assertions.assertInstanceOf(OrderStatus.Unknown.class, flipped.status);

        // Fresh snapshot reflecting 999.9 lifts the freshness gate.
        var freshMarket = product("ENCHANTED_DIAMOND");
        setBuySummaries(freshMarket, List.of(
            summary(freshMarket, 999.9, 64, 1),
            summary(freshMarket, 1_000.0, 64, 1)));
        orders.onBazaarUpdate(MarketSnapshot.fromProducts(
            Map.of("ENCHANTED_DIAMOND", freshMarket), baseline.plusSeconds(2)));
        Assertions.assertInstanceOf(OrderStatus.Top.class, flipped.status);
        Assertions.assertInstanceOf(OrderStatus.Undercut.class, existing.status);
    }

    private static Product product(String productId) {
        var reply = new SkyBlockBazaarReply();
        var product = reply.new Product();
        setField(product, "productId", productId);
        return product;
    }

    private static Summary summary(Product product, double pricePerUnit, long amount, long orders) {
        var summary = product.new Summary();
        setField(summary, "pricePerUnit", pricePerUnit);
        setField(summary, "amount", amount);
        setField(summary, "orders", orders);
        return summary;
    }

    private static void setBuySummaries(Product product, List<Summary> buySummary) {
        setField(product, "sellSummary", List.of());
        setField(product, "buySummary", buySummary);
    }

    private static void setField(Object target, String name, Object value) {
        try {
            Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.set(target, value);
        } catch (ReflectiveOperationException err) {
            throw new LinkageError("Failed to set " + name + " on " + target.getClass().getName(), err);
        }
    }
}
