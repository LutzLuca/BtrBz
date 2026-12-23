package com.github.lutzluca.btrbz.core.widgets.ui;

import com.github.lutzluca.btrbz.data.OrderModels.TrackedOrderId;
import com.github.lutzluca.btrbz.core.orderdisplay.OrderTooltipData;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.kit.UiKeyedList;
import com.github.lutzluca.btrbz.core.widgets.data.BazaarWidgetViewData;
import com.github.lutzluca.btrbz.core.widgets.hud.BazaarOrdersWidgetView;
import com.github.lutzluca.btrbz.core.widgets.trackedorders.TrackedOrdersWidgetView;
import com.github.lutzluca.btrbz.core.widgets.trackedorders.TrackedOrdersWidgetConfig;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

class BazaarPresentationTest {
    @Test
    void exactPriceKeepsItsFullWidthBeforeMetadata() {
        Assertions.assertEquals(
            new BazaarOrderRowComponent.PriorityWidths(62, 25),
            BazaarOrderRowComponent.priorityWidths(90, 62, 55));
        Assertions.assertEquals(
            new BazaarOrderRowComponent.PriorityWidths(62, 0),
            BazaarOrderRowComponent.priorityWidths(55, 62, 55));
    }

    @Test
    void compactHudShowsOnlyNonZeroStatusesInUrgencyOrder() {
        var data = new BazaarWidgetViewData.OrdersData(List.of(
            order("best", BazaarWidgetViewData.OrderStatus.Top),
            order("undercut", BazaarWidgetViewData.OrderStatus.Undercut)));

        var entries = BazaarOrdersWidgetView.visibleStatusEntries(data);
        Assertions.assertEquals(List.of("Undercut", "Best"),
            entries.stream().map(BazaarOrdersWidgetView.StatusEntry::label).toList());
        Assertions.assertEquals(List.of(UiStyles.palette().undercut(), UiStyles.palette().best()),
            entries.stream().map(BazaarOrdersWidgetView.StatusEntry::color).toList());
    }

    @Test
    void compactHudPlacesFilledBeforeUnknown() {
        var data = new BazaarWidgetViewData.OrdersData(
            List.of(order("unknown", BazaarWidgetViewData.OrderStatus.Unknown)), 2);

        Assertions.assertEquals(
            List.of("Filled", "Unknown"),
            BazaarOrdersWidgetView.visibleStatusEntries(data).stream()
                .map(BazaarOrdersWidgetView.StatusEntry::label)
                .toList());
    }

    @Test
    void detailedHudDistinguishesFullyEmptyFromFilledHistory() {
        Assertions.assertEquals("No active or filled orders", BazaarOrdersWidgetView.emptyText(
            new BazaarWidgetViewData.OrdersData(List.of(), 0)));
        Assertions.assertEquals("No active orders", BazaarOrdersWidgetView.emptyText(
            new BazaarWidgetViewData.OrdersData(List.of(), 2)));
    }

    @Test
    void newestIsDerivedWithoutMutatingManualOrder() {
        var old = order("old", BazaarWidgetViewData.OrderStatus.Top, 1);
        var fresh = order("fresh", BazaarWidgetViewData.OrderStatus.Top, 2);
        var manual = new ArrayList<>(List.of(old, fresh));

        Assertions.assertEquals(List.of(fresh, old), TrackedOrdersWidgetView.sortedOrders(
            manual, TrackedOrdersWidgetConfig.TrackedSort.Newest));
        Assertions.assertEquals(List.of(old, fresh), manual,
            "the newest view leaves the unsorted manual list unchanged");
    }

    @Test
    void scrolledOrderRowsKeepTooltipsActiveInContentCoordinates() {
        int rowHeight = 15;
        int viewportHeight = WidgetLayoutTokens.listViewportHeight(rowHeight, 3);
        var list = new UiKeyedList<String, BazaarOrderRowComponent.BazaarRow, BazaarOrderRowComponent>(
            viewportHeight, WidgetLayoutTokens.LIST_GAP, true);
        var rows = new ArrayList<BazaarOrderRowComponent.BazaarRow>();
        for (int i = 0; i < 6; i++) {
            rows.add(new BazaarOrderRowComponent.BazaarRow(
                "row-" + i, Component.literal("Preset " + i), "", "", 0, 0,
                List.of(Component.literal("Tip " + i)), _ -> {}));
        }

        list.reconcile(
            rows,
            BazaarOrderRowComponent.BazaarRow::id,
            (row, _) -> new BazaarOrderRowComponent(list, row, true, rowHeight, true),
            (row, item, _) -> row.update(item, true, rowHeight, true),
            viewportHeight,
            true);
        list.layout(10, 20, 100, viewportHeight);
        list.scrollToOffset(40, true);

        var lastRow = list.rows().getLast();
        int contentMouseX = lastRow.x() + 5;
        int contentMouseY = lastRow.y() + 5;
        Assertions.assertTrue(contentMouseY > list.y() + list.height());
        Assertions.assertTrue(lastRow.shouldDrawTooltip(contentMouseX, contentMouseY));
    }

    private static BazaarWidgetViewData.Order order(String id, BazaarWidgetViewData.OrderStatus status) {
        return order(id, status, 0);
    }

    private static BazaarWidgetViewData.Order order(String id, BazaarWidgetViewData.OrderStatus status, long sequence) {
        return new BazaarWidgetViewData.Order(
            new TrackedOrderId(UUID.nameUUIDFromBytes(id.getBytes(StandardCharsets.UTF_8))),
            BazaarWidgetViewData.OrderSide.Buy, "Product", Component.literal("Product"),
            Optional.empty(), 1, 1,
            Optional.of(new BazaarWidgetViewData.FillProgress(0, 1)),
            status, Optional.empty(), OrderTooltipData.EMPTY, sequence);
    }

}
