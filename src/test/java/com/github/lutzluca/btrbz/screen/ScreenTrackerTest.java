package com.github.lutzluca.btrbz.screen;

import com.github.lutzluca.btrbz.core.trackedorders.TrackedOrderManager;
import com.github.lutzluca.btrbz.core.widgets.cache.MemoizedWidgetDataSource;
import com.github.lutzluca.btrbz.core.widgets.data.OrdersWidgetData;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.screen.ScreenTracker.BazaarMenuType;
import java.util.Optional;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("ScreenTracker orders invalidation scoping")
final class ScreenTrackerTest {

    @Test
    void unrelatedScreenAndInventoryUpdatesDoNotInvalidateOrdersWidgetData() {
        var tracker = new ScreenTracker();
        var market = new BazaarData();
        var manager = new TrackedOrderManager(market);
        var ordersData = new MemoizedWidgetDataSource<>(
            new OrdersWidgetData(market, manager, null, tracker.ordersScreenChanges()));
        var session = new WidgetSession(
            1, true, false,
            Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), 0);

        var initial = ordersData.snapshot(session);
        long transitionsBefore = tracker.screenTransitions().revision();
        long inventoryBefore = tracker.inventoryChanges().revision();
        long ordersBefore = tracker.ordersScreenChanges().revision();

        // Unrelated NPC menus (e.g. Blacksmith, Lift Operator) and other Bazaar menus.
        tracker.onScreenTransitioned(null, null);
        tracker.onInventorySlotUpdated(null, null);
        tracker.onInventoryLoaded(null);
        tracker.onScreenTransitioned(null, BazaarMenuType.Main);
        tracker.onInventorySlotUpdated(BazaarMenuType.Main, BazaarMenuType.Main);
        tracker.onInventoryLoaded(BazaarMenuType.Main);
        tracker.onScreenTransitioned(BazaarMenuType.Main, BazaarMenuType.Item);
        tracker.onInventorySlotUpdated(BazaarMenuType.Item, BazaarMenuType.Item);
        tracker.onInventoryLoaded(BazaarMenuType.Item);

        Assertions.assertTrue(tracker.screenTransitions().revision() > transitionsBefore);
        Assertions.assertTrue(tracker.inventoryChanges().revision() > inventoryBefore);
        Assertions.assertEquals(ordersBefore, tracker.ordersScreenChanges().revision());
        Assertions.assertSame(initial, ordersData.snapshot(session));

        // Entering Orders invalidates OrdersWidgetData.
        tracker.onScreenTransitioned(BazaarMenuType.Main, BazaarMenuType.Orders);
        var enteredOrders = ordersData.snapshot(session);
        Assertions.assertNotSame(initial, enteredOrders);

        // Slot update while on Orders invalidates OrdersWidgetData.
        tracker.onInventorySlotUpdated(BazaarMenuType.Orders, BazaarMenuType.Orders);
        var updatedOrders = ordersData.snapshot(session);
        Assertions.assertNotSame(enteredOrders, updatedOrders);

        // Inventory load on Orders invalidates OrdersWidgetData.
        tracker.onInventoryLoaded(BazaarMenuType.Orders);
        var loadedOrders = ordersData.snapshot(session);
        Assertions.assertNotSame(updatedOrders, loadedOrders);

        // Leaving Orders invalidates OrdersWidgetData so observed stacks clear.
        tracker.onScreenTransitioned(BazaarMenuType.Orders, null);
        var leftOrders = ordersData.snapshot(session);
        Assertions.assertNotSame(loadedOrders, leftOrders);
    }
}
