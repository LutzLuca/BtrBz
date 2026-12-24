package com.github.lutzluca.btrbz.core.trackedorders;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import com.github.lutzluca.btrbz.core.trackedorders.TrackedOrderStatusEvaluator.BucketState;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.BazaarData.MarketSnapshot;
import com.github.lutzluca.btrbz.data.BazaarMessageDispatcher.BazaarMessage.OrderFilled;
import com.github.lutzluca.btrbz.data.BazaarMessageDispatcher.BazaarMessage.OrderSetup;
import com.github.lutzluca.btrbz.data.OrderModels.OrderInfo;
import com.github.lutzluca.btrbz.data.OrderModels.OrderInfo.FilledOrderInfo;
import com.github.lutzluca.btrbz.data.OrderModels.OrderStatus;
import com.github.lutzluca.btrbz.data.OrderModels.OrderType;
import com.github.lutzluca.btrbz.data.OrderModels.OutstandingOrderInfo;
import com.github.lutzluca.btrbz.data.OrderModels.TrackedOrder;
import com.github.lutzluca.btrbz.data.OrderModels.TrackedOrderId;
import com.github.lutzluca.btrbz.data.ProductIdentity;
import com.github.lutzluca.btrbz.data.conversions.ConversionIndexService;
import java.lang.reflect.Field;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import net.hypixel.api.reply.skyblock.SkyBlockBazaarReply;
import net.hypixel.api.reply.skyblock.SkyBlockBazaarReply.Product;
import net.hypixel.api.reply.skyblock.SkyBlockBazaarReply.Product.Summary;
import net.minecraft.ChatFormatting;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assertions;

class TrackedOrderManagerTest {

    @Test
    void expiryRemovesTrackingButRetainsTheCompleteConsumerSnapshot() {
        var manager = new TrackedOrderManager(new BazaarData());
        var received = new AtomicReference<List<OrderInfo>>();
        var removed = new AtomicReference<TrackedOrder>();
        manager.afterOrderSync(received::set);
        manager.addOnOrderRemovedListener(removed::set);
        manager.syncOrders(List.of(
            new OrderInfo.UnfilledOrderInfo("Product", OrderType.Buy, 10, 5.0, 4, 2, 10)));
        var tracked = manager.getTrackedOrders().getFirst();

        List<OrderInfo> snapshot = List.of(
            new OrderInfo.ExpiredOrderInfo("Product", OrderType.Buy, 10, 5.0, 4, 2, 10),
            new OrderInfo.ExpiredOrderInfo("Expired Sell", OrderType.Sell, 8, 7.0, 8, 11, 11),
            new FilledOrderInfo("Filled Sell", OrderType.Sell, 1, 9.0, 1, 9, 12));
        manager.syncOrders(snapshot);

        Assertions.assertEquals(tracked, removed.get());
        Assertions.assertTrue(manager.getTrackedOrders().isEmpty());
        Assertions.assertTrue(manager.currentOrders().isEmpty());
        Assertions.assertEquals(1, manager.filledOrderCount());
        Assertions.assertEquals(snapshot, received.get());
    }

    @Test
    void marketInvalidationKeepsOrdersButDiscardsTheirPriceStatus() {
        var data = new BazaarData();
        var manager = new TrackedOrderManager(data);
        data.addListener(manager::onBazaarUpdate);
        var order = trackedOrder(ProductIdentity.fromName("Test Product"));
        manager.addTrackedOrder(order);
        order.status = new OrderStatus.Top();
        long revision = manager.dataChanges().revision();

        data.clearMarketData();

        assertInstanceOf(OrderStatus.Unknown.class, order.status);
        assertEquals(List.of(order.id()), manager.creationOrder());
        assertTrue(manager.dataChanges().revision() > revision);
    }

    @Nested
    @DisplayName("stable identity and ordering")
    class StableIdentityAndOrdering {

        @Test
        void keepsSessionIdentityAcrossSnapshots() {
            var manager = new TrackedOrderManager(new BazaarData());
            var order = trackedOrder(ProductIdentity.fromName("Troubled Bubble"));
            var otherOrder = trackedOrder(ProductIdentity.fromName("Other Product"));
            manager.addTrackedOrder(order);
            manager.addTrackedOrder(otherOrder);

            var firstSnapshot = manager.currentOrders().getFirst();
            var secondSnapshot = manager.currentOrders().getFirst();

            assertEquals(order.id(), firstSnapshot.id());
            assertEquals(firstSnapshot.id(), secondSnapshot.id());
            assertNotEquals(otherOrder.id(), firstSnapshot.id());
        }

        @Test
        void reordersByStableIdAndDropIndex() {
            var manager = new TrackedOrderManager(new BazaarData());
            var first = trackedOrder(ProductIdentity.fromName("First"), 1.0);
            var second = trackedOrder(ProductIdentity.fromName("Second"), 2.0);
            var third = trackedOrder(ProductIdentity.fromName("Third"), 3.0);
            manager.addTrackedOrder(first);
            manager.addTrackedOrder(second);
            manager.addTrackedOrder(third);

            assertTrue(manager.reorder(first.id(), 2));

            assertEquals(
                List.of(second.id(), first.id(), third.id()),
                manager.currentOrders().stream().map(TrackedOrderManager.TrackedOrderSnapshot::id).toList());
            assertEquals(
                List.of(1L, 0L, 2L),
                manager.currentOrders().stream()
                    .map(TrackedOrderManager.TrackedOrderSnapshot::creationSequence)
                    .toList());
            assertEquals(List.of(first.id(), second.id(), third.id()), manager.creationOrder());
            assertFalse(manager.reorder(new TrackedOrderId(UUID.randomUUID()), 0));
        }

        @Test
        void ignoresAnEffectiveNoOpWithoutAdvancingTheRevision() {
            var manager = new TrackedOrderManager(new BazaarData());
            var first = trackedOrder(ProductIdentity.fromName("First"), 1.0);
            var second = trackedOrder(ProductIdentity.fromName("Second"), 2.0);
            manager.addTrackedOrder(first);
            manager.addTrackedOrder(second);
            long revision = manager.dataChanges().revision();

            assertFalse(manager.reorder(first.id(), 1));
            assertEquals(revision, manager.dataChanges().revision());
            assertEquals(
                List.of(first.id(), second.id()),
                manager.currentOrders().stream().map(TrackedOrderManager.TrackedOrderSnapshot::id).toList());
        }

        @Test
        void preservesDuplicateOrderIdentityAcrossDisplayReorderAndSync() {
            var manager = new TrackedOrderManager(new BazaarData());
            var product = ProductIdentity.fromName("Duplicate Product");
            var firstInfo = unfilledOrder(product, 2, 5);
            var secondInfo = unfilledOrder(product, 7, 6);
            var first = new TrackedOrder(unfilledOrder(product, 1, 5));
            var second = new TrackedOrder(unfilledOrder(product, 4, 6));
            manager.addTrackedOrder(first);
            manager.addTrackedOrder(second);
            var updated = new java.util.ArrayList<TrackedOrderId>();
            manager.addOnOrderUpdatedListener(order -> updated.add(order.id()));

            assertTrue(manager.reorder(first.id(), 2));
            manager.syncOrders(List.of(firstInfo, secondInfo));

            assertEquals(List.of(second.id(), first.id()), manager
                .currentOrders()
                .stream()
                .map(TrackedOrderManager.TrackedOrderSnapshot::id)
                .toList());
            var snapshotsById = manager.currentOrders().stream().collect(Collectors.toMap(
                TrackedOrderManager.TrackedOrderSnapshot::id,
                snapshot -> snapshot));
            assertEquals(5, snapshotsById.get(first.id()).slot());
            assertEquals(2, snapshotsById.get(first.id()).fillAmountSnapshot());
            assertEquals(6, snapshotsById.get(second.id()).slot());
            assertEquals(7, snapshotsById.get(second.id()).fillAmountSnapshot());
            assertEquals(List.of(first.id(), second.id()), updated);
            manager.syncOrders(List.of(firstInfo, secondInfo));
            assertEquals(2, updated.size(), "unchanged sync leaves cached consumers intact");
        }

        @Test
        void cancellingFilledDuplicateOrderRemovesThatOrderInsteadOfWipingFillHistory() {
            var manager = new TrackedOrderManager(new BazaarData());
            var product = ProductIdentity.fromRuntime("Flawed Topaz", "FLAWED_TOPAZ_GEM", null);
            var filled = new TrackedOrder(new OrderInfo.UnfilledOrderInfo(
                product, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 93, 0, 19));
            var second = new TrackedOrder(new OrderInfo.UnfilledOrderInfo(
                product, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 0, 0, 20));
            var third = new TrackedOrder(new OrderInfo.UnfilledOrderInfo(
                product, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 0, 0, 21));
            manager.addTrackedOrder(filled);
            manager.addTrackedOrder(second);
            manager.addTrackedOrder(third);

            // Player cancels slot 19 (which had 93 filled); Hypixel shifts the remaining two zero-fill orders left.
            manager.syncOrders(List.of(
                new OrderInfo.UnfilledOrderInfo(product, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 0, 0, 19),
                new OrderInfo.UnfilledOrderInfo(product, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 0, 0, 20)));

            assertEquals(
                List.of(second.id(), third.id()),
                manager.currentOrders().stream().map(TrackedOrderManager.TrackedOrderSnapshot::id).toList());
            assertEquals(19, manager.currentOrders().get(0).slot());
            assertEquals(20, manager.currentOrders().get(1).slot());
        }

        @Test
        void cancelSlotHintRemovesClickedZeroFillDuplicateOrder() {
            var manager = new TrackedOrderManager(new BazaarData());
            var product = ProductIdentity.fromRuntime("Flawed Topaz", "FLAWED_TOPAZ_GEM", null);
            var firstInfo = new OrderInfo.UnfilledOrderInfo(
                product, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 0, 0, 19);
            var secondInfo = new OrderInfo.UnfilledOrderInfo(
                product, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 0, 0, 20);
            var thirdInfo = new OrderInfo.UnfilledOrderInfo(
                product, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 0, 0, 21);
            var first = new TrackedOrder(firstInfo);
            var second = new TrackedOrder(secondInfo);
            var third = new TrackedOrder(thirdInfo);
            manager.addTrackedOrder(first);
            manager.addTrackedOrder(second);
            manager.addTrackedOrder(third);

            manager.observeOrderClick(secondInfo);
            manager.observeCancelOrderClick();

            manager.syncOrders(List.of(
                new OrderInfo.UnfilledOrderInfo(product, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 0, 0, 19),
                new OrderInfo.UnfilledOrderInfo(product, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 0, 0, 20)));

            assertEquals(
                List.of(first.id(), third.id()),
                manager.currentOrders().stream().map(TrackedOrderManager.TrackedOrderSnapshot::id).toList());
            assertEquals(19, manager.currentOrders().get(0).slot());
            assertEquals(20, manager.currentOrders().get(1).slot());
        }

        @Test
        void cancellingFirstOfThreeZeroFillDuplicateOrdersPreservesSurvivorOrder() {
            var manager = new TrackedOrderManager(new BazaarData());
            var product = ProductIdentity.fromRuntime("Flawed Topaz", "FLAWED_TOPAZ_GEM", null);
            var firstInfo = new OrderInfo.UnfilledOrderInfo(
                product, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 0, 0, 19);
            var secondInfo = new OrderInfo.UnfilledOrderInfo(
                product, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 0, 0, 20);
            var thirdInfo = new OrderInfo.UnfilledOrderInfo(
                product, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 0, 0, 21);
            var first = new TrackedOrder(firstInfo);
            var second = new TrackedOrder(secondInfo);
            var third = new TrackedOrder(thirdInfo);
            manager.addTrackedOrder(first);
            manager.addTrackedOrder(second);
            manager.addTrackedOrder(third);

            manager.observeOrderClick(firstInfo);
            manager.observeCancelOrderClick();

            manager.syncOrders(List.of(
                new OrderInfo.UnfilledOrderInfo(product, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 0, 0, 19),
                new OrderInfo.UnfilledOrderInfo(product, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 0, 0, 20)));

            assertEquals(
                List.of(second.id(), third.id()),
                manager.currentOrders().stream().map(TrackedOrderManager.TrackedOrderSnapshot::id).toList());
            assertEquals(19, manager.currentOrders().get(0).slot());
            assertEquals(20, manager.currentOrders().get(1).slot());
        }

        @Test
        void cancellingFirstDuplicateWhileSurvivorStartsFillingPreservesRelativeSlotIdentities() {
            var manager = new TrackedOrderManager(new BazaarData());
            var product = ProductIdentity.fromRuntime("Flawed Topaz", "FLAWED_TOPAZ_GEM", null);
            var firstInfo = new OrderInfo.UnfilledOrderInfo(
                product, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 0, 0, 19);
            var secondInfo = new OrderInfo.UnfilledOrderInfo(
                product, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 0, 0, 20);
            var thirdInfo = new OrderInfo.UnfilledOrderInfo(
                product, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 0, 0, 21);
            var first = new TrackedOrder(firstInfo);
            var second = new TrackedOrder(secondInfo);
            var third = new TrackedOrder(thirdInfo);
            manager.addTrackedOrder(first);
            manager.addTrackedOrder(second);
            manager.addTrackedOrder(third);

            manager.observeOrderClick(firstInfo);
            manager.observeCancelOrderClick();

            manager.syncOrders(List.of(
                new OrderInfo.UnfilledOrderInfo(product, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 5, 0, 19),
                new OrderInfo.UnfilledOrderInfo(product, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 0, 0, 20)));

            assertEquals(
                List.of(second.id(), third.id()),
                manager.currentOrders().stream().map(TrackedOrderManager.TrackedOrderSnapshot::id).toList());
            assertEquals(19, manager.currentOrders().get(0).slot());
            assertEquals(5, manager.currentOrders().get(0).fillAmountSnapshot());
            assertEquals(20, manager.currentOrders().get(1).slot());
            assertEquals(0, manager.currentOrders().get(1).fillAmountSnapshot());
        }

        @Test
        void initialSyncPreservesSlotOrderAcrossInterleavedProducts() {
            var manager = new TrackedOrderManager(new BazaarData());
            var productA = ProductIdentity.fromRuntime("Product A", "PRODUCT_A", null);
            var productB = ProductIdentity.fromRuntime("Product B", "PRODUCT_B", null);

            manager.syncOrders(List.of(
                new OrderInfo.UnfilledOrderInfo(productA, "Product A", OrderType.Buy, 10, 100.0, 0, 0, 19),
                new OrderInfo.UnfilledOrderInfo(productB, "Product B", OrderType.Buy, 10, 200.0, 0, 0, 20),
                new OrderInfo.UnfilledOrderInfo(productA, "Product A", OrderType.Buy, 10, 100.0, 0, 0, 21)));

            var orders = manager.currentOrders();
            assertEquals(List.of(19, 20, 21),
                orders.stream().map(TrackedOrderManager.TrackedOrderSnapshot::slot).toList());
            assertEquals(
                List.of("Product A", "Product B", "Product A"),
                orders.stream().map(TrackedOrderManager.TrackedOrderSnapshot::productName).toList());
            assertTrue(orders.get(0).creationSequence() < orders.get(1).creationSequence());
            assertTrue(orders.get(1).creationSequence() < orders.get(2).creationSequence());
        }

        @Test
        void unchangedDuplicateGroupPreservesSlotIdentityWhenOneOrderStartsFilling() {
            var manager = new TrackedOrderManager(new BazaarData());
            var product = ProductIdentity.fromRuntime("Flawed Topaz", "FLAWED_TOPAZ_GEM", null);
            var first = new TrackedOrder(new OrderInfo.UnfilledOrderInfo(
                product, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 0, 0, 19));
            var second = new TrackedOrder(new OrderInfo.UnfilledOrderInfo(
                product, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 0, 0, 20));
            manager.addTrackedOrder(first);
            manager.addTrackedOrder(second);

            manager.syncOrders(List.of(
                new OrderInfo.UnfilledOrderInfo(product, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 93, 0, 19),
                new OrderInfo.UnfilledOrderInfo(product, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 0, 0, 20)));

            assertEquals(
                List.of(first.id(), second.id()),
                manager.currentOrders().stream().map(TrackedOrderManager.TrackedOrderSnapshot::id).toList());
            assertEquals(19, manager.currentOrders().get(0).slot());
            assertEquals(93, manager.currentOrders().get(0).fillAmountSnapshot());
            assertEquals(20, manager.currentOrders().get(1).slot());
            assertEquals(0, manager.currentOrders().get(1).fillAmountSnapshot());
        }

        @Test
        void unrelatedOrderShiftPreservesFilledAndUnfilledSiblingIdentities() {
            var manager = new TrackedOrderManager(new BazaarData());
            var product = ProductIdentity.fromRuntime("Flawed Topaz", "FLAWED_TOPAZ_GEM", null);
            var zeroFill = new TrackedOrder(new OrderInfo.UnfilledOrderInfo(
                product, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 0, 0, 20));
            var filled = new TrackedOrder(new OrderInfo.UnfilledOrderInfo(
                product, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 93, 0, 21));
            manager.addTrackedOrder(zeroFill);
            manager.addTrackedOrder(filled);

            // An unrelated order in slot 19 disappears, shifting both siblings left by one slot.
            manager.syncOrders(List.of(
                new OrderInfo.UnfilledOrderInfo(product, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 0, 0, 19),
                new OrderInfo.UnfilledOrderInfo(product, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 93, 0, 20)));

            assertEquals(
                List.of(zeroFill.id(), filled.id()),
                manager.currentOrders().stream().map(TrackedOrderManager.TrackedOrderSnapshot::id).toList());
            assertEquals(19, manager.currentOrders().get(0).slot());
            assertEquals(0, manager.currentOrders().get(0).fillAmountSnapshot());
            assertEquals(20, manager.currentOrders().get(1).slot());
            assertEquals(93, manager.currentOrders().get(1).fillAmountSnapshot());
        }

        @Test
        void staleOrContradictoryCancelHintDoesNotOverrideFillEvidence() {
            var clock = new MutableClock(Instant.parse("2026-12-23T21:00:00Z"));
            var manager = new TrackedOrderManager(new BazaarData(), OrderManagerConfig::new, clock,
                (_, _, _, _, _, _) -> {});
            var product = ProductIdentity.fromRuntime("Flawed Topaz", "FLAWED_TOPAZ_GEM", null);
            var firstInfo = new OrderInfo.UnfilledOrderInfo(
                product, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 0, 0, 19);
            var secondInfo = new OrderInfo.UnfilledOrderInfo(
                product, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 93, 0, 20);
            var first = new TrackedOrder(firstInfo);
            var second = new TrackedOrder(secondInfo);
            manager.addTrackedOrder(first);
            manager.addTrackedOrder(second);

            // Player clicked cancel on slot 19 (fill=0), but slot 20 (fill=93) disappeared instead.
            manager.observeOrderClick(firstInfo);
            manager.observeCancelOrderClick();

            manager.syncOrders(List.of(
                new OrderInfo.UnfilledOrderInfo(product, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 0, 0, 19)));

            assertEquals(
                List.of(first.id()),
                manager.currentOrders().stream().map(TrackedOrderManager.TrackedOrderSnapshot::id).toList());

            // An expired cancel hint targeting the first order is ignored (fallback keeps first, drops third).
            var thirdInfo = new OrderInfo.UnfilledOrderInfo(
                product, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 0, 0, 20);
            var third = new TrackedOrder(thirdInfo);
            manager.addTrackedOrder(third);
            manager.observeOrderClick(firstInfo);
            manager.observeCancelOrderClick();
            clock.advance(TrackedOrderManager.CANCEL_HINT_TTL.plusSeconds(1));

            manager.syncOrders(List.of(
                new OrderInfo.UnfilledOrderInfo(product, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 0, 0, 19)));
            assertEquals(
                List.of(first.id()),
                manager.currentOrders().stream().map(TrackedOrderManager.TrackedOrderSnapshot::id).toList());
        }

        @Test
        void syncPreservesOrderIdentityAcrossNameAndMarketIdUpgradesAndDowngrades() {
            var manager = new TrackedOrderManager(new BazaarData());
            var nameOnly = ProductIdentity.fromName("Troubled Bubble");
            var withId = ProductIdentity.fromRuntime("Troubled Bubble", "TROUBLED_BUBBLE", null);
            var tracked = new TrackedOrder(new OrderInfo.UnfilledOrderInfo(
                nameOnly, "Troubled Bubble", OrderType.Buy, 10, 100.0, 0, 0, 19));
            manager.addTrackedOrder(tracked);

            // Upgrade name-only -> market-ID without recreating the order.
            manager.syncOrders(List.of(new OrderInfo.UnfilledOrderInfo(
                withId, "Troubled Bubble", OrderType.Buy, 10, 100.0, 2, 0, 19)));
            assertEquals(List.of(tracked.id()), manager.creationOrder());
            assertEquals(withId, manager.getTrackedOrders().getFirst().product);
            assertEquals(2, manager.getTrackedOrders().getFirst().fillAmountSnapshot);

            // Incoming name-only evidence keeps the existing order and its stronger market ID.
            manager.syncOrders(List.of(new OrderInfo.UnfilledOrderInfo(
                nameOnly, "Troubled Bubble", OrderType.Buy, 10, 100.0, 4, 0, 19)));
            assertEquals(List.of(tracked.id()), manager.creationOrder());
            assertEquals(withId, manager.getTrackedOrders().getFirst().product);
            assertEquals(4, manager.getTrackedOrders().getFirst().fillAmountSnapshot);
        }

        @Test
        void leftShiftOfIdenticalZeroFillOrdersPreservesSlotOrderWithoutRotating() {
            var manager = new TrackedOrderManager(new BazaarData());
            var product = ProductIdentity.fromRuntime("Enchanted Diamond Block", "ENCHANTED_DIAMOND_BLOCK", null);
            var first = new TrackedOrder(new OrderInfo.UnfilledOrderInfo(
                product, "Enchanted Diamond Block", OrderType.Buy, 4, 202_153.0, 0, 0, 21));
            var second = new TrackedOrder(new OrderInfo.UnfilledOrderInfo(
                product, "Enchanted Diamond Block", OrderType.Buy, 4, 202_153.0, 0, 0, 22));
            var third = new TrackedOrder(new OrderInfo.UnfilledOrderInfo(
                product, "Enchanted Diamond Block", OrderType.Buy, 4, 202_153.0, 0, 0, 23));
            manager.addTrackedOrder(first);
            manager.addTrackedOrder(second);
            manager.addTrackedOrder(third);

            // Claiming an earlier filled order shifts [21, 22, 23] left to [20, 21, 22].
            manager.syncOrders(List.of(
                new OrderInfo.UnfilledOrderInfo(
                    product, "Enchanted Diamond Block", OrderType.Buy, 4, 202_153.0, 0, 0, 20),
                new OrderInfo.UnfilledOrderInfo(
                    product, "Enchanted Diamond Block", OrderType.Buy, 4, 202_153.0, 0, 0, 21),
                new OrderInfo.UnfilledOrderInfo(
                    product, "Enchanted Diamond Block", OrderType.Buy, 4, 202_153.0, 0, 0, 22)));
            assertEquals(20, first.slot);
            assertEquals(21, second.slot);
            assertEquals(22, third.slot);

            // A second consecutive left shift [20, 21, 22] -> [19, 20, 21] also preserves order.
            manager.syncOrders(List.of(
                new OrderInfo.UnfilledOrderInfo(
                    product, "Enchanted Diamond Block", OrderType.Buy, 4, 202_153.0, 0, 0, 19),
                new OrderInfo.UnfilledOrderInfo(
                    product, "Enchanted Diamond Block", OrderType.Buy, 4, 202_153.0, 0, 0, 20),
                new OrderInfo.UnfilledOrderInfo(
                    product, "Enchanted Diamond Block", OrderType.Buy, 4, 202_153.0, 0, 0, 21)));
            assertEquals(19, first.slot);
            assertEquals(20, second.slot);
            assertEquals(21, third.slot);
        }

        @Test
        void leftShiftWithNewPartialFillPreservesRelativeSlotIdentities() {
            var manager = new TrackedOrderManager(new BazaarData());
            var product = ProductIdentity.fromRuntime("Flawed Topaz", "FLAWED_TOPAZ_GEM", null);
            var first = new TrackedOrder(new OrderInfo.UnfilledOrderInfo(
                product, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 0, 0, 20));
            var second = new TrackedOrder(new OrderInfo.UnfilledOrderInfo(
                product, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 0, 0, 21));
            manager.addTrackedOrder(first);
            manager.addTrackedOrder(second);

            // Earlier unrelated order disappears while first starts filling: [20:0, 21:0] -> [19:93, 20:0].
            manager.syncOrders(List.of(
                new OrderInfo.UnfilledOrderInfo(product, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 93, 0, 19),
                new OrderInfo.UnfilledOrderInfo(product, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 0, 0, 20)));

            assertEquals(19, first.slot);
            assertEquals(93, first.fillAmountSnapshot);
            assertEquals(20, second.slot);
            assertEquals(0, second.fillAmountSnapshot);
        }

        @Test
        void compactFillRoundingAcrossThousandBoundaryPreservesOrderIdentity() {
            var manager = new TrackedOrderManager(new BazaarData());
            var product = ProductIdentity.fromRuntime("Flawed Topaz", "FLAWED_TOPAZ_GEM", null);
            var tracked = new TrackedOrder(new OrderInfo.UnfilledOrderInfo(
                product, "Flawed Topaz", OrderType.Buy, 65_000, 380.0, 999, 0, 19));
            manager.addTrackedOrder(tracked);

            // Crossing 999 -> 1k/65k (1.5%) yields 975 via compact percentage rounding; must keep same order.
            manager.syncOrders(List.of(new OrderInfo.UnfilledOrderInfo(
                product, "Flawed Topaz", OrderType.Buy, 65_000, 380.0, 975, 0, 19)));
            assertEquals(List.of(tracked.id()), manager.creationOrder());
            assertEquals(975, tracked.fillAmountSnapshot);

            // Exact 999 -> 900 at volume 65,000 exceeds single-snapshot 0.1% bound (65) and must be rejected.
            var highExact = new TrackedOrder(new OrderInfo.UnfilledOrderInfo(
                product, "Flawed Topaz", OrderType.Buy, 65_000, 382.0, 999, 0, 21));
            manager.addTrackedOrder(highExact);
            manager.syncOrders(List.of(
                new OrderInfo.UnfilledOrderInfo(product, "Flawed Topaz", OrderType.Buy, 65_000, 380.0, 975, 0, 19),
                new OrderInfo.UnfilledOrderInfo(product, "Flawed Topaz", OrderType.Buy, 65_000, 382.0, 900, 0, 21)));
            assertFalse(manager.creationOrder().contains(highExact.id()));

            // Exact fills well below 1,000 must still reject decreases (e.g., 93 -> 50 cannot be compact rounding).
            var smallFill = new TrackedOrder(new OrderInfo.UnfilledOrderInfo(
                product, "Flawed Topaz", OrderType.Buy, 51_200, 381.0, 93, 0, 20));
            manager.addTrackedOrder(smallFill);
            manager.syncOrders(List.of(
                new OrderInfo.UnfilledOrderInfo(product, "Flawed Topaz", OrderType.Buy, 65_000, 380.0, 975, 0, 19),
                new OrderInfo.UnfilledOrderInfo(product, "Flawed Topaz", OrderType.Buy, 65_000, 382.0, 900, 0, 21),
                new OrderInfo.UnfilledOrderInfo(product, "Flawed Topaz", OrderType.Buy, 51_200, 381.0, 50, 0, 20)));
            assertFalse(manager.creationOrder().contains(smallFill.id()));
        }

        @Test
        void maximumMatchingPreservesAllLiveOrdersAndHonorsCancelHint() {
            var clock = new MutableClock(Instant.parse("2026-12-23T21:00:00Z"));
            var manager = new TrackedOrderManager(
                new BazaarData(),
                OrderManagerConfig::new,
                clock,
                (_, _, _, _, _, _) -> {});
            var nameOnly = ProductIdentity.fromName("Gemstone");
            var id1 = ProductIdentity.fromRuntime("Gemstone", "GEMSTONE_A", null);
            var id2 = ProductIdentity.fromRuntime("Gemstone", "GEMSTONE_B", null);

            // A (name-only, fill=100) sorts before B (id1, fill=50) and matches both incoming IDs.
            // Greedy matching would let A take id1@19, stranding B and rejecting the cancel hint for H.
            var first = new TrackedOrder(new OrderInfo.UnfilledOrderInfo(
                nameOnly, "Gemstone", OrderType.Buy, 1_000, 100.0, 100, 0, 19));
            var second = new TrackedOrder(new OrderInfo.UnfilledOrderInfo(
                id1, "Gemstone", OrderType.Buy, 1_000, 100.0, 50, 0, 20));
            var hintedInfo = new OrderInfo.UnfilledOrderInfo(
                nameOnly, "Gemstone", OrderType.Buy, 1_000, 100.0, 0, 0, 21);
            var hinted = new TrackedOrder(hintedInfo);
            manager.addTrackedOrder(first);
            manager.addTrackedOrder(second);
            manager.addTrackedOrder(hinted);

            manager.observeOrderClick(hintedInfo);
            manager.observeCancelOrderClick();

            manager.syncOrders(List.of(
                new OrderInfo.UnfilledOrderInfo(id1, "Gemstone", OrderType.Buy, 1_000, 100.0, 100, 0, 19),
                new OrderInfo.UnfilledOrderInfo(id2, "Gemstone", OrderType.Buy, 1_000, 100.0, 100, 0, 20)));

            assertEquals(List.of(first.id(), second.id()), manager.creationOrder());
            assertEquals(id2, first.product);
            assertEquals(20, first.slot);
            assertEquals(id1, second.product);
            assertEquals(19, second.slot);
        }
    }

    @Nested
    @DisplayName("filled order count")
    class FilledOrderCount {

        @Test
        void incrementsForEachMatchingFillAndRemovesOneOrder() {
            var manager = new TrackedOrderManager(new BazaarData());
            manager.addTrackedOrder(trackedOrder(ProductIdentity.fromName("Troubled Bubble")));
            manager.addTrackedOrder(trackedOrder(ProductIdentity.fromName("Troubled Bubble")));
            var filled = new OrderFilled(OrderType.Buy, 1, "Troubled Bubble");

            manager.handleOrderFilled(filled);

            assertEquals(1, manager.filledOrderCount());
            assertEquals(1, manager.currentOrders().size());

            manager.handleOrderFilled(filled);

            assertEquals(2, manager.filledOrderCount());
            assertTrue(manager.currentOrders().isEmpty());
        }

        @Test
        void incrementsWhenNoTrackedOrderMatches() {
            var manager = new TrackedOrderManager(new BazaarData());

            manager.handleOrderFilled(new OrderFilled(OrderType.Sell, 64, "Untracked Product"));

            assertEquals(1, manager.filledOrderCount());
            assertTrue(manager.currentOrders().isEmpty());
        }

        @Test
        void screenSyncReplacesTheProvisionalCount() {
            var manager = new TrackedOrderManager(new BazaarData());
            manager.addTrackedOrder(trackedOrder(ProductIdentity.fromName("Troubled Bubble")));
            manager.addTrackedOrder(trackedOrder(ProductIdentity.fromName("Troubled Bubble")));
            var filledMessage = new OrderFilled(OrderType.Buy, 1, "Troubled Bubble");
            manager.handleOrderFilled(filledMessage);
            manager.handleOrderFilled(filledMessage);
            assertEquals(2, manager.filledOrderCount());

            manager.syncOrders(List.of(filledOrder("First"), filledOrder("Second"), filledOrder("Third")));
            assertEquals(3, manager.filledOrderCount());

            manager.syncOrders(List.of(filledOrder("Only")));
            assertEquals(1, manager.filledOrderCount());

            manager.addTrackedOrder(trackedOrder(ProductIdentity.fromName("Troubled Bubble")));
            manager.handleOrderFilled(filledMessage);
            assertEquals(2, manager.filledOrderCount());
        }

        @Test
        void resetClearsActiveAndFilledOrders() {
            var manager = new TrackedOrderManager(new BazaarData());
            manager.syncOrders(List.of(filledOrder("Filled Product")));
            manager.addTrackedOrder(trackedOrder(ProductIdentity.fromName("Troubled Bubble")));

            manager.resetTrackedOrders();

            assertTrue(manager.currentOrders().isEmpty());
            assertEquals(0, manager.filledOrderCount());
        }
    }

    @Nested
    @DisplayName("tracked status")
    class TrackedStatus {

        @Test
        void usesRuntimeBazaarProductIdForMarketLookup() {
            var marketProduct = product("TROUBLED_BUBBLE");
            setSummaries(
                marketProduct,
                List.of(summary(marketProduct, 10.0, 64, 1)),
                List.of());
            var snapshot = snapshot(Map.of("TROUBLED_BUBBLE", marketProduct));
            var evaluator = new TrackedOrderStatusEvaluator();
            var order = trackedOrder(ProductIdentity.fromRuntime(
                "Troubled Bubble",
                "TROUBLED_BUBBLE",
                ChatFormatting.GOLD + "Troubled Bubble"));

            var evaluations = evaluator.evaluateBuckets(List.of(order), snapshot);

            assertEquals(1, evaluations.size());
            assertInstanceOf(BucketState.Top.class, evaluations.getFirst().state());
            assertInstanceOf(OrderStatus.Top.class, evaluations.getFirst().state().toOrderStatus());
        }

        @Test
        void unresolvedProductWithoutRawIdDoesNotUseMarketLookup() {
            var marketProduct = product("TROUBLED_BUBBLE");
            setSummaries(
                marketProduct,
                List.of(summary(marketProduct, 10.0, 64, 1)),
                List.of());
            var snapshot = snapshot(Map.of("TROUBLED_BUBBLE", marketProduct));
            var evaluator = new TrackedOrderStatusEvaluator();
            var order = trackedOrder(ProductIdentity.fromRuntime(
                "Troubled Bubble",
                null,
                ChatFormatting.GOLD + "Troubled Bubble"));

            var evaluations = evaluator.evaluateBuckets(List.of(order), snapshot);

            assertEquals(1, evaluations.size());
            assertInstanceOf(BucketState.Unknown.class, evaluations.getFirst().state());
        }

        @Test
        void emitsChangedAmountForAnAlreadyUndercutOrder() {
            var marketProduct = product("TROUBLED_BUBBLE");
            setSummaries(
                marketProduct,
                List.of(summary(marketProduct, 12.0, 64, 1)),
                List.of());
            var snapshot = snapshot(Map.of("TROUBLED_BUBBLE", marketProduct));
            var evaluator = new TrackedOrderStatusEvaluator();
            var order = trackedOrder(ProductIdentity.fromRuntime(
                "Troubled Bubble",
                "TROUBLED_BUBBLE",
                null));
            order.status = new OrderStatus.Undercut(1.0);

            var evaluations = evaluator.evaluateBuckets(List.of(order), snapshot);

            assertEquals(1, evaluations.size());
            var current = assertInstanceOf(OrderStatus.Undercut.class, evaluations.getFirst().state().toOrderStatus());
            assertEquals(2.0, current.amount);
            assertTrue(order.status.sameVariant(current));
        }

        @Test
        void treatsExternalOrdersAtBestPriceAsMatchedAndSubtractsOwnOrders() {
            var marketProduct = product("TROUBLED_BUBBLE");
            setSummaries(
                marketProduct,
                List.of(summary(marketProduct, 10.0, 10, 2)),
                List.of());
            var snapshot = snapshot(Map.of("TROUBLED_BUBBLE", marketProduct));
            var evaluator = new TrackedOrderStatusEvaluator();
            var order = trackedOrder(ProductIdentity.fromRuntime(
                "Troubled Bubble",
                "TROUBLED_BUBBLE",
                null));

            var evaluations = evaluator.evaluateBuckets(List.of(order), snapshot);

            assertEquals(1, evaluations.size());
            var matched = assertInstanceOf(BucketState.Matched.class, evaluations.getFirst().state());
            assertEquals(1, matched.externalOrders());
            assertEquals(9, matched.externalItems());
        }

        @Test
        void reportsMatchedWheneverMarketOrdersExceedOwnOrdersEvenWithStalePartialFills() {
            var identity = ProductIdentity.fromRuntime("Combo IV", "ENCHANTMENT_ULTIMATE_COMBO_4", null);
            var order = new TrackedOrder(new OrderInfo.UnfilledOrderInfo(
                identity, "Combo IV", OrderType.Buy, 100, 200.3, 0, 0, 19));
            var evaluator = new TrackedOrderStatusEvaluator();

            // Local fill snapshot is still 0 (remaining upper bound 100), while 40 items filled
            // unobserved and a competitor joined with 10 items (orders=2, amount=70).
            // Must still report Matched rather than silently masking the competitor.
            var stalePartialFillProduct = product("ENCHANTMENT_ULTIMATE_COMBO_4");
            setSummaries(
                stalePartialFillProduct,
                List.of(summary(stalePartialFillProduct, 200.3, 70, 2)),
                List.of());
            var eval = evaluator.evaluateBuckets(
                List.of(order),
                snapshot(Map.of("ENCHANTMENT_ULTIMATE_COMBO_4", stalePartialFillProduct)));
            assertEquals(1, eval.size());
            var matched = assertInstanceOf(BucketState.Matched.class, eval.getFirst().state());
            assertEquals(1, matched.externalOrders());
            assertEquals(0, matched.externalItems());
        }

        @Test
        void liftsUncontestedMultiOrderTopBucketToTop() {
            var marketProduct = product("TROUBLED_BUBBLE");
            setSummaries(
                marketProduct,
                List.of(summary(marketProduct, 10.0, 200, 2)),
                List.of());
            var snapshot = snapshot(Map.of("TROUBLED_BUBBLE", marketProduct));
            var evaluator = new TrackedOrderStatusEvaluator();
            var identity = ProductIdentity.fromRuntime("Troubled Bubble", "TROUBLED_BUBBLE", null);
            var first = trackedOrder(identity, 10.0);
            var second = trackedOrder(identity, 10.0);

            var evaluations = evaluator.evaluateBuckets(List.of(first, second), snapshot);

            assertEquals(1, evaluations.size());
            assertInstanceOf(BucketState.Top.class, evaluations.getFirst().state());
        }
    }

    @Nested
    @DisplayName("product grouping")
    class ProductGrouping {

        @Test
        void runtimeProductsWithIdsGroupByBazaarProductIdFirst() {
            var first = TrackedOrderGrouping.productKey(
                ProductIdentity.fromRuntime("Troubled Bubble", "TROUBLED_BUBBLE", null),
                "Troubled Bubble");
            var second = TrackedOrderGrouping.productKey(
                ProductIdentity.fromRuntime("Different UI Text", "TROUBLED_BUBBLE", null),
                "Different UI Text");

            assertEquals(first, second);
        }

        @Test
        void unresolvedProductsWithoutRawIdsGroupByNormalizedFallbackName() {
            var first = TrackedOrderGrouping.productKey(ProductIdentity.fromName("Troubled Bubble"), "Troubled Bubble");
            var second = TrackedOrderGrouping.productKey(
                ProductIdentity.fromName("Different UI Text"),
                "  troubled   bubble  ");

            assertEquals(first, second);
        }
    }

    @Nested
    @DisplayName("product updater")
    class ProductUpdater {

        @Test
        void upgradesNameOnlyIdentityToRuntimeIdentityWithBazaarProductId() {
            var updater = new TrackedOrderProductUpdater(new ConversionIndexService());
            var current = ProductIdentity.fromName("Troubled Bubble");
            var incoming = ProductIdentity.fromRuntime(
                "Troubled Bubble",
                "TROUBLED_BUBBLE",
                ChatFormatting.GOLD + "Troubled Bubble");

            assertEquals(incoming, updater.strongestProduct(current, incoming, "Troubled Bubble"));
        }

        @Test
        void keepsRuntimeIdentityWhenIncomingEvidenceHasNoBazaarProductId() {
            var updater = new TrackedOrderProductUpdater(new ConversionIndexService());
            var current = ProductIdentity.fromRuntime("Troubled Bubble", "TROUBLED_BUBBLE", null);
            var incoming = ProductIdentity.fromName("Troubled Bubble");

            assertEquals(current, updater.strongestProduct(current, incoming, "Troubled Bubble"));
        }
    }

    @Nested
    @DisplayName("unified bucket transitions and notifications")
    class UnifiedBucketNotifications {

        @Test
        void strangerJoiningAndLeavingMultiOrderTopBucketEmitsCleanTransitions() {
            var cfg = new OrderManagerConfig();
            cfg.groupOrders = true;
            var events = new ArrayList<RecordedNotification>();
            var data = new BazaarData();
            var clock = new MutableClock(Instant.parse("2026-12-23T21:00:00Z"));
            var manager = new TrackedOrderManager(data, () -> cfg, clock,
                (key, orders, prev, curr, _, _) -> events.add(new RecordedNotification(
                    key.pricePerUnit(), orders.size(), prev, curr)));
            var identity = ProductIdentity.fromRuntime("Flawed Topaz", "FLAWED_TOPAZ_GEM", null);
            manager.addTrackedOrder(new TrackedOrder(new OrderInfo.UnfilledOrderInfo(
                identity, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 0, 0, 19)));
            manager.addTrackedOrder(new TrackedOrder(new OrderInfo.UnfilledOrderInfo(
                identity, "Flawed Topaz", OrderType.Buy, 51_200, 380.0, 0, 0, 20)));

            // Initially uncontested: both orders become Top; initial Top is suppressed by onlyOnPriorityRegain.
            var p1 = product("FLAWED_TOPAZ_GEM");
            setSummaries(p1, List.of(summary(p1, 380.0, 102_400, 2)), List.of());
            manager.onBazaarUpdate(MarketSnapshot.fromProducts(Map.of("FLAWED_TOPAZ_GEM", p1), clock.instant()));
            assertTrue(events.isEmpty());
            assertTrue(manager.getTrackedOrders().stream().allMatch(o -> o.status instanceof OrderStatus.Top));

            // Stranger matches at 380.0 -> Top -> Matched(externalOrders=1, externalItems=10_000).
            var p2 = product("FLAWED_TOPAZ_GEM");
            setSummaries(p2, List.of(summary(p2, 380.0, 112_400, 3)), List.of());
            manager.onBazaarUpdate(MarketSnapshot.fromProducts(
                Map.of("FLAWED_TOPAZ_GEM", p2), clock.instant().plusSeconds(2)));
            assertEquals(1, events.size());
            var matched = assertInstanceOf(BucketState.Matched.class, events.getFirst().curr());
            assertEquals(1, matched.externalOrders());
            assertEquals(10_000, matched.externalItems());
            assertEquals(2, events.getFirst().orderCount());

            // Stranger leaves cleanly -> Matched -> Top (regained best!).
            var p3 = product("FLAWED_TOPAZ_GEM");
            setSummaries(p3, List.of(summary(p3, 380.0, 102_400, 2)), List.of());
            manager.onBazaarUpdate(MarketSnapshot.fromProducts(
                Map.of("FLAWED_TOPAZ_GEM", p3), clock.instant().plusSeconds(4)));
            assertEquals(2, events.size());
            assertInstanceOf(BucketState.Matched.class, events.get(1).prev());
            assertInstanceOf(BucketState.Top.class, events.get(1).curr());
            assertTrue(manager.getTrackedOrders().stream().allMatch(o -> o.status instanceof OrderStatus.Top));
        }

        @Test
        void stalePartialFillWhileMatchedPreservesMatchedInsteadOfFalseRegain() {
            var cfg = new OrderManagerConfig();
            var events = new ArrayList<RecordedNotification>();
            var data = new BazaarData();
            var clock = new MutableClock(Instant.parse("2026-12-23T23:42:00Z"));
            var manager = new TrackedOrderManager(data, () -> cfg, clock,
                (key, orders, prev, curr, _, _) -> events.add(new RecordedNotification(
                    key.pricePerUnit(), orders.size(), prev, curr)));
            var identity = ProductIdentity.fromRuntime("Combo IV", "ENCHANTMENT_ULTIMATE_COMBO_4", null);
            manager.addTrackedOrder(new TrackedOrder(new OrderInfo.UnfilledOrderInfo(
                identity, "Combo IV", OrderType.Buy, 4, 200.2, 0, 0, 19)));
            manager.addTrackedOrder(new TrackedOrder(new OrderInfo.UnfilledOrderInfo(
                identity, "Combo IV", OrderType.Buy, 4, 200.2, 0, 0, 20)));
            manager.addTrackedOrder(new TrackedOrder(new OrderInfo.UnfilledOrderInfo(
                identity, "Combo IV", OrderType.Buy, 4, 200.2, 0, 0, 21)));

            // Initially Top (3 own orders, 12 items).
            var p1 = product("ENCHANTMENT_ULTIMATE_COMBO_4");
            setSummaries(p1, List.of(summary(p1, 200.2, 12, 3)), List.of());
            manager.onBazaarUpdate(MarketSnapshot.fromProducts(
                Map.of("ENCHANTMENT_ULTIMATE_COMBO_4", p1), clock.instant()));
            assertTrue(events.isEmpty());

            // Stranger matches with 1x (orders=4, amount=13) -> Top -> Matched(1, 1).
            var p2 = product("ENCHANTMENT_ULTIMATE_COMBO_4");
            setSummaries(p2, List.of(summary(p2, 200.2, 13, 4)), List.of());
            manager.onBazaarUpdate(MarketSnapshot.fromProducts(
                Map.of("ENCHANTMENT_ULTIMATE_COMBO_4", p2), clock.instant().plusSeconds(20)));
            assertEquals(1, events.size());
            assertInstanceOf(BucketState.Matched.class, events.getFirst().curr());

            // Own order partially fills by 1 without menu sync (stale localRemaining=12, market=12, orders=4).
            // Must stay Matched instead of falsely emitting REGAINED BEST.
            var p3 = product("ENCHANTMENT_ULTIMATE_COMBO_4");
            setSummaries(p3, List.of(summary(p3, 200.2, 12, 4)), List.of());
            manager.onBazaarUpdate(MarketSnapshot.fromProducts(
                Map.of("ENCHANTMENT_ULTIMATE_COMBO_4", p3), clock.instant().plusSeconds(40)));
            assertEquals(1, events.size());
            assertTrue(manager.getTrackedOrders().stream().allMatch(o -> o.status instanceof OrderStatus.Matched));

            // After opening Manage Orders (fill=1 synced -> localRemaining=11), stays Matched with no ping-pong.
            manager.syncOrders(List.of(
                new OrderInfo.UnfilledOrderInfo(identity, "Combo IV", OrderType.Buy, 4, 200.2, 1, 0, 19),
                new OrderInfo.UnfilledOrderInfo(identity, "Combo IV", OrderType.Buy, 4, 200.2, 0, 0, 20),
                new OrderInfo.UnfilledOrderInfo(identity, "Combo IV", OrderType.Buy, 4, 200.2, 0, 0, 21)));
            var p4 = product("ENCHANTMENT_ULTIMATE_COMBO_4");
            setSummaries(p4, List.of(summary(p4, 200.2, 12, 4)), List.of());
            manager.onBazaarUpdate(MarketSnapshot.fromProducts(
                Map.of("ENCHANTMENT_ULTIMATE_COMBO_4", p4), clock.instant().plusSeconds(60)));
            assertEquals(1, events.size());
            assertTrue(manager.getTrackedOrders().stream().allMatch(o -> o.status instanceof OrderStatus.Matched));
        }

        @Test
        void ungroupedNewMemberJoiningAlreadyUndercutBucketNotifiesOnlyNewMember() {
            var cfg = new OrderManagerConfig();
            cfg.groupOrders = false;
            var events = new ArrayList<RecordedNotification>();
            var data = new BazaarData();
            var clock = new MutableClock(Instant.parse("2026-12-23T21:00:00Z"));
            var manager = new TrackedOrderManager(data, () -> cfg, clock,
                (key, orders, prev, curr, _, _) -> events.add(new RecordedNotification(
                    key.pricePerUnit(), orders.size(), prev, curr)));
            var identity = ProductIdentity.fromRuntime("Enchanted Diamond", "ENCHANTED_DIAMOND", null);
            manager.addTrackedOrder(trackedOrder(identity, 10.0));

            var market = product("ENCHANTED_DIAMOND");
            setSummaries(market, List.of(
                summary(market, 11.0, 5, 1),
                summary(market, 10.0, 2, 2)), List.of());
            manager.onBazaarUpdate(MarketSnapshot.fromProducts(Map.of("ENCHANTED_DIAMOND", market), clock.instant()));
            assertEquals(1, events.size());
            assertEquals(1, events.getFirst().orderCount());
            assertInstanceOf(BucketState.Undercut.class, events.getFirst().curr());

            // A second order joins the already-Undercut bucket -> only the new member notifies when ungrouped.
            manager.addTrackedOrder(trackedOrder(identity, 10.0));
            manager.onBazaarUpdate(MarketSnapshot.fromProducts(
                Map.of("ENCHANTED_DIAMOND", market), clock.instant().plusSeconds(20)));
            assertEquals(2, events.size());
            assertEquals(1, events.get(1).orderCount());
            assertInstanceOf(BucketState.Unknown.class, events.get(1).prev());
            assertInstanceOf(BucketState.Undercut.class, events.get(1).curr());

            // Subsequent unchanged polls do not re-notify either member.
            manager.onBazaarUpdate(MarketSnapshot.fromProducts(
                Map.of("ENCHANTED_DIAMOND", market), clock.instant().plusSeconds(40)));
            assertEquals(2, events.size());

            // When groupOrders=true, a third order joining an unchanged Undercut bucket stays quiet.
            cfg.groupOrders = true;
            manager.addTrackedOrder(trackedOrder(identity, 10.0));
            manager.onBazaarUpdate(MarketSnapshot.fromProducts(
                Map.of("ENCHANTED_DIAMOND", market), clock.instant().plusSeconds(60)));
            assertEquals(2, events.size());
        }

        @Test
        void ungroupedNewMemberJoiningDuringUndercutToTopDoesNotGetFalseRegainAlert() {
            var cfg = new OrderManagerConfig();
            cfg.groupOrders = false;
            cfg.onlyOnPriorityRegain = true;
            var events = new ArrayList<RecordedNotification>();
            var data = new BazaarData();
            var clock = new MutableClock(Instant.parse("2026-12-23T21:00:00Z"));
            var manager = new TrackedOrderManager(data, () -> cfg, clock,
                (key, orders, prev, curr, _, _) -> events.add(new RecordedNotification(
                    key.pricePerUnit(), orders.size(), prev, curr)));
            var identity = ProductIdentity.fromRuntime("Enchanted Diamond", "ENCHANTED_DIAMOND", null);
            manager.addTrackedOrder(trackedOrder(identity, 10.0));

            // Order 1 starts Undercut.
            var undercutMarket = product("ENCHANTED_DIAMOND");
            setSummaries(undercutMarket, List.of(
                summary(undercutMarket, 11.0, 5, 1),
                summary(undercutMarket, 10.0, 1, 1)), List.of());
            manager.onBazaarUpdate(MarketSnapshot.fromProducts(
                Map.of("ENCHANTED_DIAMOND", undercutMarket), clock.instant()));
            assertEquals(1, events.size());

            // Order 2 joins in Unknown right as the undercutter disappears -> Undercut -> Top.
            // Only Order 1 (existing member) should receive the regain alert; Order 2 stays quiet.
            manager.addTrackedOrder(trackedOrder(identity, 10.0));
            var topMarket = product("ENCHANTED_DIAMOND");
            setSummaries(topMarket, List.of(summary(topMarket, 10.0, 2, 2)), List.of());
            manager.onBazaarUpdate(MarketSnapshot.fromProducts(
                Map.of("ENCHANTED_DIAMOND", topMarket), clock.instant().plusSeconds(20)));
            assertEquals(2, events.size());
            assertEquals(1, events.get(1).orderCount());
            assertInstanceOf(BucketState.Undercut.class, events.get(1).prev());
            assertInstanceOf(BucketState.Top.class, events.get(1).curr());
            assertTrue(manager.getTrackedOrders().stream().allMatch(o -> o.status instanceof OrderStatus.Top));
        }

        @Test
        void selfUndercutReplacesExternalUndercutAndTransitionsCleanlyWhenStrangerBeatsBoth() {
            var cfg = new OrderManagerConfig();
            cfg.groupOrders = true;
            var events = new ArrayList<RecordedNotification>();
            var data = new BazaarData();
            var clock = new MutableClock(Instant.parse("2026-12-23T21:00:00Z"));
            var manager = new TrackedOrderManager(data, () -> cfg, clock,
                (key, orders, prev, curr, _, _) -> events.add(new RecordedNotification(
                    key.pricePerUnit(), orders.size(), prev, curr)));
            var identity = ProductIdentity.fromRuntime("Enchanted Diamond", "ENCHANTED_DIAMOND", null);
            manager.addTrackedOrder(trackedOrder(identity, 10.0));
            manager.addTrackedOrder(trackedOrder(identity, 9.0));

            // Player holds top at 10.0 and older order at 9.0 -> single SelfUndercut, no external undercut.
            var p1 = product("ENCHANTED_DIAMOND");
            setSummaries(p1, List.of(
                summary(p1, 10.0, 1, 1),
                summary(p1, 9.0, 1, 1)), List.of());
            manager.onBazaarUpdate(MarketSnapshot.fromProducts(Map.of("ENCHANTED_DIAMOND", p1), clock.instant()));
            assertEquals(1, events.size());
            assertEquals(9.0, events.getFirst().price());
            var self = assertInstanceOf(BucketState.SelfUndercut.class, events.getFirst().curr());
            assertEquals(10.0, self.bestOwnPrice());

            // Repeating the same snapshot emits no duplicate self-undercut notification.
            manager.onBazaarUpdate(MarketSnapshot.fromProducts(
                Map.of("ENCHANTED_DIAMOND", p1), clock.instant().plusSeconds(2)));
            assertEquals(1, events.size());

            // Stranger beats 10.0 with 11.0 -> both 10.0 and 9.0 transition to external Undercut.
            var p2 = product("ENCHANTED_DIAMOND");
            setSummaries(p2, List.of(
                summary(p2, 11.0, 5, 1),
                summary(p2, 10.0, 1, 1),
                summary(p2, 9.0, 1, 1)), List.of());
            manager.onBazaarUpdate(MarketSnapshot.fromProducts(
                Map.of("ENCHANTED_DIAMOND", p2), clock.instant().plusSeconds(4)));
            assertEquals(3, events.size());
            assertInstanceOf(BucketState.Undercut.class, events.get(1).curr());
            assertInstanceOf(BucketState.Undercut.class, events.get(2).curr());
        }

        @Test
        void freshnessGatePreventsDualTopUntilMarketReflectsConfirmedOrderOrTimesOut() {
            var cfg = new OrderManagerConfig();
            var events = new ArrayList<RecordedNotification>();
            var data = new BazaarData();
            var clock = new MutableClock(Instant.parse("2026-12-23T21:20:28Z"));
            var manager = new TrackedOrderManager(data, () -> cfg, clock,
                (key, orders, prev, curr, _, _) -> events.add(new RecordedNotification(
                    key.pricePerUnit(), orders.size(), prev, curr)));
            var identity = ProductIdentity.fromRuntime("Enchanted Diamond Block", "ENCHANTED_DIAMOND_BLOCK", null);

            var baseline = Instant.parse("2026-12-23T21:20:26Z");
            var oldProd = product("ENCHANTED_DIAMOND_BLOCK");
            setSummaries(oldProd, List.of(summary(oldProd, 202_157.1, 1, 1)), List.of());
            var baselineSnapshot = MarketSnapshot.fromProducts(Map.of("ENCHANTED_DIAMOND_BLOCK", oldProd), baseline);
            data.publishSnapshot(baselineSnapshot);

            var existing = trackedOrder(identity, 202_157.1);
            manager.addTrackedOrder(existing);
            manager.onBazaarUpdate(baselineSnapshot);
            assertInstanceOf(OrderStatus.Top.class, existing.status);

            // Confirm a new higher buy order at 202,157.2 while baseline snapshot is still active.
            manager.addOutstandingOrder(new OutstandingOrderInfo(
                identity, "Enchanted Diamond Block", OrderType.Buy, 1, 202_157.2, 202_157.2));
            manager.confirmOutstanding(new OrderSetup(OrderType.Buy, 1, "Enchanted Diamond Block", 202_157.2));
            var newlyConfirmed = manager.getTrackedOrders().get(1);

            // Stale snapshot (same timestamp or newer timestamp still showing 202,157.1) keeps new order Unknown.
            manager.onBazaarUpdate(baselineSnapshot);
            assertInstanceOf(OrderStatus.Top.class, existing.status);
            assertInstanceOf(OrderStatus.Unknown.class, newlyConfirmed.status);

            var laggingSnapshot = MarketSnapshot.fromProducts(
                Map.of("ENCHANTED_DIAMOND_BLOCK", oldProd), baseline.plusSeconds(1));
            manager.onBazaarUpdate(laggingSnapshot);
            assertInstanceOf(OrderStatus.Top.class, existing.status);
            assertInstanceOf(OrderStatus.Unknown.class, newlyConfirmed.status);

            // Fresh snapshot reflecting 202,157.2 lifts the gate: 202,157.2 is Top, 202,157.1 is SelfUndercut.
            var freshProd = product("ENCHANTED_DIAMOND_BLOCK");
            setSummaries(freshProd, List.of(
                summary(freshProd, 202_157.2, 1, 1),
                summary(freshProd, 202_157.1, 1, 1)), List.of());
            manager.onBazaarUpdate(MarketSnapshot.fromProducts(
                Map.of("ENCHANTED_DIAMOND_BLOCK", freshProd), baseline.plusSeconds(3)));
            assertInstanceOf(OrderStatus.Top.class, newlyConfirmed.status);
            assertInstanceOf(OrderStatus.Undercut.class, existing.status);
            assertEquals(1, events.size());
            assertInstanceOf(BucketState.SelfUndercut.class, events.getFirst().curr());

            // Fallback timeout releases a gated order without creating dual Top on a stale book.
            manager.addOutstandingOrder(new OutstandingOrderInfo(
                identity, "Enchanted Diamond Block", OrderType.Buy, 1, 202_157.5, 202_157.5));
            manager.confirmOutstanding(new OrderSetup(OrderType.Buy, 1, "Enchanted Diamond Block", 202_157.5));
            var timedOutOrder = manager.getTrackedOrders().get(2);
            clock.advance(TrackedOrderManager.FRESHNESS_FALLBACK_TIMEOUT);
            manager.onBazaarUpdate(MarketSnapshot.fromProducts(
                Map.of("ENCHANTED_DIAMOND_BLOCK", freshProd), baseline.plusSeconds(3)));
            assertInstanceOf(OrderStatus.Top.class, timedOutOrder.status);
            assertInstanceOf(OrderStatus.Undercut.class, newlyConfirmed.status);
            assertInstanceOf(OrderStatus.Undercut.class, existing.status);
        }

        @Test
        void unresolvedProductPreservesFreshnessGateUntilResolvedAndReflected() {
            var cfg = new OrderManagerConfig();
            var data = new BazaarData();
            var clock = new MutableClock(Instant.parse("2026-12-23T21:20:28Z"));
            var manager = new TrackedOrderManager(data, () -> cfg, clock, (_, _, _, _, _, _) -> {});
            var unresolved = ProductIdentity.fromName("Mystic Gem");
            var resolved = ProductIdentity.fromRuntime("Mystic Gem", "MYSTIC_GEM", null);

            var baseline = Instant.parse("2026-12-23T21:20:26Z");
            var otherProd = product("OTHER_ITEM");
            setSummaries(otherProd, List.of(summary(otherProd, 5.0, 1, 1)), List.of());
            data.publishSnapshot(MarketSnapshot.fromProducts(Map.of("OTHER_ITEM", otherProd), baseline));

            manager.addOutstandingOrder(new OutstandingOrderInfo(
                unresolved, "Mystic Gem", OrderType.Buy, 1, 50.0, 50.0));
            manager.confirmOutstanding(new OrderSetup(OrderType.Buy, 1, "Mystic Gem", 50.0));
            var order = manager.getTrackedOrders().getFirst();

            // Poll while unresolved must NOT consume the freshness gate.
            manager.onBazaarUpdate(MarketSnapshot.fromProducts(
                Map.of("OTHER_ITEM", otherProd), baseline.plusSeconds(1)));
            assertInstanceOf(OrderStatus.Unknown.class, order.status);

            // Product resolves via sync, then lagging snapshot (market best 40.0 < 50.0) still keeps it Unknown.
            manager.syncOrders(List.of(new OrderInfo.UnfilledOrderInfo(
                resolved, "Mystic Gem", OrderType.Buy, 1, 50.0, 0, 0, 19)));
            var laggingProd = product("MYSTIC_GEM");
            setSummaries(laggingProd, List.of(summary(laggingProd, 40.0, 1, 1)), List.of());
            manager.onBazaarUpdate(MarketSnapshot.fromProducts(
                Map.of("MYSTIC_GEM", laggingProd), baseline.plusSeconds(2)));
            assertInstanceOf(OrderStatus.Unknown.class, order.status);

            // Once the snapshot reflects 50.0, the order transitions to Top.
            var freshProd = product("MYSTIC_GEM");
            setSummaries(freshProd, List.of(summary(freshProd, 50.0, 1, 1)), List.of());
            manager.onBazaarUpdate(MarketSnapshot.fromProducts(
                Map.of("MYSTIC_GEM", freshProd), baseline.plusSeconds(3)));
            assertInstanceOf(OrderStatus.Top.class, order.status);
        }
    }

    private record RecordedNotification(double price, int orderCount, BucketState prev, BucketState curr) {}

    private static final class MutableClock extends Clock {
        private Instant current;

        private MutableClock(Instant initial) {
            this.current = initial;
        }

        void advance(Duration duration) {
            this.current = this.current.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return this.current;
        }
    }

    private static TrackedOrder trackedOrder(ProductIdentity product) {
        return trackedOrder(product, 10.0);
    }

    private static TrackedOrder trackedOrder(ProductIdentity product, double pricePerUnit) {
        return new TrackedOrder(new OrderInfo.UnfilledOrderInfo(
            product,
            "Troubled Bubble",
            OrderType.Buy,
            1,
            pricePerUnit,
            0,
            0,
            0));
    }

    private static OrderInfo.UnfilledOrderInfo unfilledOrder(
        ProductIdentity product,
        int filledAmount,
        int slot
    ) {
        return new OrderInfo.UnfilledOrderInfo(
            product,
            "Duplicate Product",
            OrderType.Buy,
            10,
            10.0,
            filledAmount,
            0,
            slot);
    }

    private static FilledOrderInfo filledOrder(String productName) {
        return new FilledOrderInfo(productName, OrderType.Sell, 1, 10.0, 1, 10, 0);
    }

    private static MarketSnapshot snapshot(Map<String, Product> products) {
        var data = data(products);
        var snapshot = new AtomicReference<MarketSnapshot>();
        data.addListener(snapshot::set);
        data.publishSnapshot(BazaarData.MarketSnapshot.fromProducts(products));
        return snapshot.get();
    }

    private static BazaarData data(Map<String, Product> products) {
        var data = new BazaarData();
        data.publishSnapshot(BazaarData.MarketSnapshot.fromProducts(products));
        return data;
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

    private static void setSummaries(Product product, List<Summary> sellSummary, List<Summary> buySummary) {
        setField(product, "sellSummary", sellSummary);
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
