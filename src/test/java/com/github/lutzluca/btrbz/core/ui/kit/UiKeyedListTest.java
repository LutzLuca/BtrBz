package com.github.lutzluca.btrbz.core.ui.kit;

import com.github.lutzluca.btrbz.core.trackedorders.TrackedOrderManager;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.OrderModels.OrderInfo;
import com.github.lutzluca.btrbz.data.OrderModels.OrderType;
import com.github.lutzluca.btrbz.data.OrderModels.TrackedOrderId;
import com.github.lutzluca.btrbz.data.ProductIdentity;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

final class UiKeyedListTest {
    @Test
    void downwardDropsUseOriginalGapsForTrackedOrders() {
        Assertions.assertEquals(List.of("B", "A", "C"), dragFirstOrderTo(35, 2));
        Assertions.assertEquals(List.of("B", "C", "A"), dragFirstOrderTo(55, 3));
    }

    private static List<String> dragFirstOrderTo(int y, int expectedGap) {
        var manager = new TrackedOrderManager(new BazaarData());
        manager.syncOrders(List.of(
            new OrderInfo.UnfilledOrderInfo(ProductIdentity.fromName("A"), "A", OrderType.Buy, 1, 10.0, 0, 0, 0),
            new OrderInfo.UnfilledOrderInfo(ProductIdentity.fromName("B"), "B", OrderType.Buy, 1, 10.0, 0, 0, 1),
            new OrderInfo.UnfilledOrderInfo(ProductIdentity.fromName("C"), "C", OrderType.Buy, 1, 10.0, 0, 0, 2)));
        List<TrackedOrderId> ids = manager.currentOrders().stream()
            .map(TrackedOrderManager.TrackedOrderSnapshot::id).toList();
        var list = rows(ids, 60);
        list.reorderable(true, (key, gap) -> {
            Assertions.assertEquals(expectedGap, gap.intValue());
            Assertions.assertTrue(manager.reorder(key, gap));
        });
        Assertions.assertTrue(list.onMouseDown(pointer(5), false));
        Assertions.assertTrue(list.onMouseDrag(pointer(y), 0, y - 5));
        Assertions.assertTrue(list.onMouseUp(pointer(y)));
        return manager.currentOrders().stream().map(TrackedOrderManager.TrackedOrderSnapshot::productName).toList();
    }

    @Test
    void stationaryHoldAtViewportEdgeClicksWithoutScrolling() {
        var clicks = new ArrayList<String>();
        var list = rows(List.of("A", "B", "C"), 40);
        list.reorderable(true, (_, _) -> Assertions.fail("Unexpected reorder"));
        list.onItemClick((key, _) -> clicks.add(key));
        var press = pointer(39);
        Assertions.assertTrue(list.onMouseDown(press, false));
        list.update(3.0f, 10, 39);
        Assertions.assertFalse(list.isDragging());
        Assertions.assertEquals(0.0, list.scrollOffset());
        Assertions.assertTrue(list.onMouseUp(press));
        Assertions.assertEquals(List.of("B"), clicks);
    }

    @Test
    void fractionalScrollUsesTheRenderedRowBoundaryForClicks() {
        var clicks = new ArrayList<String>();
        var list = rows(List.of("A", "B", "C"), 40);
        list.reorderable(true, (_, _) -> {});
        list.onItemClick((key, _) -> clicks.add(key));
        list.scrollToOffset(0.6, true);
        Assertions.assertTrue(list.onMouseDown(pointer(19), false));
        Assertions.assertTrue(list.onMouseUp(pointer(19)));
        Assertions.assertEquals(List.of("B"), clicks);
    }

    @Test
    void dragThresholdUsesDistanceFromPressOrigin() {
        var list = rows(List.of("A", "B"), 40);
        list.reorderable(true, (_, _) -> {});
        list.onMouseDown(pointer(5), false);
        Assertions.assertFalse(list.onMouseDrag(pointer(7), 0, 2));
        Assertions.assertTrue(list.onMouseDrag(pointer(8), 0, 1));
    }

    private static <K> UiKeyedList<K, K, UiFlow> rows(List<K> keys, int height) {
        var list = new UiKeyedList<K, K, UiFlow>(height, 0, true);
        list.reconcile(keys, key -> key, (_, _) -> UiFlow.vertical(UiSizing.fill(100), UiSizing.fixed(20)),
            (_, _, _) -> {}, height, true);
        list.layout(0, 0, 100, height);
        return list;
    }

    private static MouseButtonEvent pointer(int y) {
        return new MouseButtonEvent(10, y, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
    }

    @Test
    void oneRowDragScrollsTowardTheNearerEdge() {
        Assertions.assertTrue(UiKeyedList.autoScrollDistance(107, 100, 17, 1) < 0);
        Assertions.assertEquals(0, UiKeyedList.autoScrollDistance(108.5, 100, 17, 1));
        Assertions.assertTrue(UiKeyedList.autoScrollDistance(110, 100, 17, 1) > 0);
    }

    @Test
    void autoScrollDistanceScalesNearEdges() {
        Assertions.assertTrue(UiKeyedList.autoScrollDistance(100.0, 100, 100, 1.0f) < 0.0);
        Assertions.assertEquals(0.0, UiKeyedList.autoScrollDistance(150.0, 100, 100, 1.0f), 1e-9);
        Assertions.assertTrue(UiKeyedList.autoScrollDistance(200.0, 100, 100, 1.0f) > 0.0);
        Assertions.assertEquals(0.0, UiKeyedList.autoScrollDistance(200.0, 100, 100, 0.0f), 1e-9);
    }
}
