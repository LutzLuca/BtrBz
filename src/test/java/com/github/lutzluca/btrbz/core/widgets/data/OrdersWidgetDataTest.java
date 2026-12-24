package com.github.lutzluca.btrbz.core.widgets.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.lutzluca.btrbz.core.trackedorders.OrderManagerConfig;
import com.github.lutzluca.btrbz.core.trackedorders.TrackedOrderManager;
import com.github.lutzluca.btrbz.core.trackedorders.TrackedOrderManager.TrackedOrderSnapshot;
import com.github.lutzluca.btrbz.cache.CacheToken;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.BazaarData.MarketSnapshot;
import com.github.lutzluca.btrbz.data.OrderModels.OrderInfo.FilledOrderInfo;
import com.github.lutzluca.btrbz.data.OrderModels.OrderInfo.UnfilledOrderInfo;
import com.github.lutzluca.btrbz.data.OrderModels.OrderType;
import com.github.lutzluca.btrbz.data.ProductIdentity;
import com.github.lutzluca.btrbz.core.orderdisplay.OrderHighlightManager;
import com.github.lutzluca.btrbz.core.orderdisplay.OrderTooltipProvider;
import com.github.lutzluca.btrbz.core.orderdisplay.OrderTooltipFormatter;
import com.github.lutzluca.btrbz.core.orderdisplay.OrderListTooltipConfig;
import com.github.lutzluca.btrbz.data.OrderModels.TrackedOrderId;
import com.github.lutzluca.btrbz.data.OrderModels.OrderStatus;
import java.lang.reflect.Field;
import java.util.Map;
import net.hypixel.api.reply.skyblock.SkyBlockBazaarReply;
import net.minecraft.network.chat.Component;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.widgets.cache.MemoizedWidgetDataSource;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import com.github.lutzluca.btrbz.screen.ScreenTracker;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class OrdersWidgetDataTest {

    @Test
    void snapshotsReuseComputedStateAndFormatTooltipPresentation() {
        var market = new BazaarData();
        var manager = new TrackedOrderManager(market);
        var provider = new OrderTooltipProvider(market, new OrderHighlightManager());
        var ordersScreen = CacheToken.named("test.orders");
        var themed = new MemoizedWidgetDataSource<>(new OrdersWidgetData(
            market, manager, provider, ordersScreen));
        var unthemed = new MemoizedWidgetDataSource<>(new OrdersWidgetData(
            market, manager, null, ordersScreen));
        var session = new WidgetSession(1, true, false,
            Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), 0);
        var originalThemed = themed.snapshot(session);
        var originalUnthemed = unthemed.snapshot(session);
        var order = new TrackedOrderSnapshot(
            TrackedOrderId.create(),
            ProductIdentity.fromRuntime("Diamond", "DIAMOND", null),
            "Diamond",
            "Diamond",
            OrderType.Buy,
            64,
            10,
            new OrderStatus.Matched(),
            -1,
            0,
            0L);
        var settings = new OrderListTooltipConfig();
        var tooltip = provider.listTooltip(order, settings);

        Assertions.assertSame(originalThemed, themed.snapshot(session));
        Assertions.assertSame(originalUnthemed, unthemed.snapshot(session));
        Assertions.assertSame(tooltip, provider.listTooltip(order, settings));
        var currentLines = OrderTooltipFormatter.format(tooltip);
        Assertions.assertEquals(List.of("Matched!", "", "Your Order", "Price: 10.0", "Volume: 64", "",
            "Current Prices", "Buy Orders: N/A", "Sell Offers: N/A"),
            currentLines.stream().map(Component::getString).toList());
        Assertions.assertEquals(
            UiStyles.palette().matched() & 0xFFFFFF,
            currentLines.getFirst().getStyle().getColor().getValue());
    }

    @Test
    void exposesTheManagerOwnedFilledOrderCount() {
        var market = new BazaarData();
        var manager = new TrackedOrderManager(market);
        manager.syncOrders(List.of(
            new FilledOrderInfo("First", OrderType.Buy, 1, 10.0, 1, 1, 0),
            new FilledOrderInfo("Second", OrderType.Sell, 1, 20.0, 1, 20, 1)));
        var data = new OrdersWidgetData(
            market, manager, null,
            CacheToken.named("test.orders"));

        assertEquals(2, data.computeSnapshot().filledOrderCount());
    }

    @Test
    void ignoresGlobalScreenAndInventoryInvalidationsOutsideOrdersToken() {
        var market = new BazaarData();
        var manager = new TrackedOrderManager(market);
        var memoized = new MemoizedWidgetDataSource<>(new OrdersWidgetData(market, manager, null));
        var session = new WidgetSession(1, true, false,
            Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), 0);

        var initial = memoized.snapshot(session);
        ScreenTracker.get().screenTransitions().invalidate("unrelated screen");
        ScreenTracker.get().inventoryChanges().invalidate("unrelated npc menu slot");
        Assertions.assertSame(initial, memoized.snapshot(session));

        ScreenTracker.get().ordersScreenChanges().invalidate("orders menu updated");
        Assertions.assertNotSame(initial, memoized.snapshot(session));
    }

    @Test
    void undercutPriceDifferenceUsesEvaluatedOrderStatusOverLaggingApiBest() throws Exception {
        var market = new BazaarData();
        var identity = ProductIdentity.fromRuntime("Test Gap Item", "TEST_GAP_ITEM", null);
        var reply = new SkyBlockBazaarReply();
        var product = reply.new Product();
        setField(product, "productId", "TEST_GAP_ITEM");
        var summary = product.new Summary();
        setField(summary, "pricePerUnit", 100.0);
        setField(summary, "amount", 64L);
        setField(summary, "orders", 1L);
        setField(product, "sellSummary", List.of(summary));
        setField(product, "buySummary", List.of());
        var laggingSnapshot = MarketSnapshot.fromProducts(Map.of("TEST_GAP_ITEM", product));
        market.publishSnapshot(laggingSnapshot);

        var cfg = new OrderManagerConfig();
        cfg.enabled = false;
        var manager = new TrackedOrderManager(market, () -> cfg);
        manager.syncOrders(List.of(
            new UnfilledOrderInfo(identity, "Test Gap Item", OrderType.Buy, 64, 100.0, 0, 0, 19),
            new UnfilledOrderInfo(identity, "Test Gap Item", OrderType.Buy, 64, 101.0, 0, 0, 20)));
        manager.onBazaarUpdate(laggingSnapshot);

        var data = new OrdersWidgetData(market, manager, null, CacheToken.named("test.orders"));
        var lowerOrder = data.computeSnapshot().orders().getFirst();

        assertEquals(BazaarWidgetViewData.OrderStatus.Undercut, lowerOrder.status());
        assertTrue(lowerOrder.marketInfo().isPresent());
        assertEquals(1.0, lowerOrder.marketInfo().orElseThrow().priceDifference().orElseThrow(), 1e-9);
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    @Nested
    @DisplayName("observed product validation")
    class ObservedProductValidation {

        @Test
        void acceptsMatchingProductIds() {
            var expected = ProductIdentity.fromRuntime("Enchanted Diamond", "ENCHANTED_DIAMOND", null);
            var observed = ProductIdentity.fromRuntime("Different UI Name", "ENCHANTED_DIAMOND", null);

            assertTrue(OrdersWidgetData.sameProduct(expected, observed));
        }

        @Test
        void rejectsDifferentProductIdsEvenWhenNamesMatch() {
            var expected = ProductIdentity.fromRuntime("Enchanted Diamond", "ENCHANTED_DIAMOND", null);
            var observed = ProductIdentity.fromRuntime("Enchanted Diamond", "DIAMOND", null);

            assertFalse(OrdersWidgetData.sameProduct(expected, observed));
        }

        @Test
        void fallsBackToNormalizedNamesWhenAnIdIsUnavailable() {
            var expected = ProductIdentity.fromRuntime(" Enchanted   Diamond ", "ENCHANTED_DIAMOND", null);
            var observed = ProductIdentity.fromName("enchanted diamond");

            assertTrue(OrdersWidgetData.sameProduct(expected, observed));
        }

        @Test
        void rejectsDifferentProductsWithoutIds() {
            assertFalse(OrdersWidgetData.sameProduct(
                ProductIdentity.fromName("Enchanted Diamond"),
                ProductIdentity.fromName("Enchanted Emerald")));
        }
    }
}
