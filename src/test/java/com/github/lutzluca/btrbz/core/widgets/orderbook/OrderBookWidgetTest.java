package com.github.lutzluca.btrbz.core.widgets.orderbook;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.lutzluca.btrbz.core.widgets.data.BazaarWidgetViewData;
import com.github.lutzluca.btrbz.core.widgets.orderbook.OrderBookDepthTable.DepthMode;
import com.github.lutzluca.btrbz.core.orderbook.OrderBookHintConfig.Mode;
import com.github.lutzluca.btrbz.core.orderbook.OrderBookHintConfig;
import com.github.lutzluca.btrbz.core.orderbook.OrderBookMatches.Match;
import java.util.OptionalLong;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import net.minecraft.network.chat.Component;

class OrderBookWidgetTest {
    @Test
    void appropriateSideOptionRestrictsSellWorkflowsToSellOffers() {
        var options = options(OrderBookPriceWidgetConfig.EmbeddedSideDisplay.Relevant);
        var book = book(Optional.of(BazaarWidgetViewData.OrderSide.Sell));

        assertFalse(EmbeddedOrderBookWidgetView.showsEmbeddedSide(
            options, book, BazaarWidgetViewData.OrderSide.Buy));
        assertTrue(EmbeddedOrderBookWidgetView.showsEmbeddedSide(
            options, book, BazaarWidgetViewData.OrderSide.Sell));
    }

    @Test
    void configuredSidesRemainVisibleWithoutRestrictionOrWorkflowSide() {
        assertTrue(EmbeddedOrderBookWidgetView.showsEmbeddedSide(
            options(OrderBookPriceWidgetConfig.EmbeddedSideDisplay.Both),
            book(Optional.of(BazaarWidgetViewData.OrderSide.Sell)),
            BazaarWidgetViewData.OrderSide.Buy));
        assertTrue(EmbeddedOrderBookWidgetView.showsEmbeddedSide(
            options(OrderBookPriceWidgetConfig.EmbeddedSideDisplay.Relevant),
            book(Optional.empty()), BazaarWidgetViewData.OrderSide.Buy));
    }

    @Test
    void embeddedContentWidthUsesConfiguredTotalWidthForOneOrTwoSides() {
        var sellWorkflow = book(Optional.of(BazaarWidgetViewData.OrderSide.Sell));

        assertEquals(220, EmbeddedOrderBookWidgetView.embeddedContentWidth(
            options(OrderBookPriceWidgetConfig.EmbeddedSideDisplay.Relevant), sellWorkflow));
        assertEquals(1, EmbeddedOrderBookWidgetView.embeddedVisibleSideCount(
            options(OrderBookPriceWidgetConfig.EmbeddedSideDisplay.Relevant), sellWorkflow));
        assertEquals(220, EmbeddedOrderBookWidgetView.embeddedContentWidth(
            options(OrderBookPriceWidgetConfig.EmbeddedSideDisplay.Both), sellWorkflow));
        assertEquals(2, EmbeddedOrderBookWidgetView.embeddedVisibleSideCount(
            options(OrderBookPriceWidgetConfig.EmbeddedSideDisplay.Both), sellWorkflow));
    }

    @Test
    void numericColumnsFitExactPricesAndWideCountsOnBothMirroredSides() {
        var buy = BazaarWidgetViewData.OrderSide.Buy;
        var sell = BazaarWidgetViewData.OrderSide.Sell;
        var measured = OrderBookColumns.measure(
            List.of(new OrderBookDepth.Level(level(buy, 100, 1, 1), 1, Optional.empty())),
            List.of(new OrderBookDepth.Level(
                new OrderBookWidgetData.Entry(sell, 12_515_660.2, 3_000_000_000L, 1_234_567L,
                    new Match(2, OptionalLong.of(28))),
                3_000_000_000L, Optional.of(new OrderBookDepth.Hint(new Match(2, OptionalLong.of(28)), true, false)))),
            String::length);
        assertEquals("12,515,660.2".length() + OrderBookRow.MARKER_WIDTH + OrderBookRow.MARKER_GAP, measured.price());
        assertEquals("3,000,000,000".length(), measured.quantity());
        assertEquals("1,234,567 (2)".length(), measured.orders());
        var columns = OrderBookColumns.numeric(20, measured, true, 5, 4);
        assertTrue(columns.priceWidth() >= measured.price());
        assertTrue(columns.quantityWidth() >= measured.quantity());
        assertTrue(columns.ordersWidth() >= measured.orders());
        assertEquals(5, columns.priceX(buy));
        assertEquals(5, columns.ordersX(sell));
        assertEquals(columns.width() - 5, columns.priceTextX(sell, 0));
        assertEquals(columns.width() - 5, columns.ordersTextX(buy, 0));
        assertEquals(columns.quantityX(buy) + columns.quantityWidth() + 4, columns.ordersX(buy));
        assertEquals(columns.ordersX(sell) + columns.ordersWidth() + 4, columns.quantityX(sell));
        assertFalse(columns.hasDepth());
        var withoutOrders = OrderBookColumns.numeric(20, measured, false, 5, 4);
        assertFalse(withoutOrders.hasOrders());
        assertEquals(5, withoutOrders.quantityX(sell));
        assertTrue(withoutOrders.width() < columns.width());

        var unmirrored = OrderBookColumns.numeric(20, measured, true, 5, 7, false);
        assertEquals(5, unmirrored.priceX(sell));
        assertEquals(unmirrored.priceX(buy), unmirrored.priceX(sell));
        assertEquals(unmirrored.quantityX(buy), unmirrored.quantityX(sell));
        assertEquals(unmirrored.ordersX(buy), unmirrored.ordersX(sell));
    }

    @Test
    void hintModesPreservePublicRowsAndVolumes() {
        var entry = new OrderBookWidgetData.Entry(BazaarWidgetViewData.OrderSide.Buy, 12.3, 41, 9,
            new Match(2, OptionalLong.of(28)));
        var snapshot = new OrderBookWidgetData.Snapshot(Component.literal("Product"), Optional.empty(),
            List.of(entry), List.of(), Optional.empty());

        for (var mode : Mode.values()) {
            var book = OrderBookDepth.from(snapshot, DepthMode.Relative, hints(mode));
            assertEquals(List.of(entry), book.buy().stream().map(OrderBookDepth.Level::entry).toList());
            assertEquals(41, book.maximum());
            assertEquals("9 orders", book.buy().getFirst().ordersText());
            assertEquals(mode != Mode.Off, book.buy().getFirst().hint().isPresent());
            assertEquals(mode == Mode.Detailed ? "9 (2)" : "9", book.buy().getFirst().ordersColumnText());
        }
    }

    @Test
    void widgetRemainingPreferenceControlsOnlyPersonalTooltipDetails() {
        var match = new Match(2, OptionalLong.of(28));
        var entry = new OrderBookWidgetData.Entry(BazaarWidgetViewData.OrderSide.Buy, 12.3, 41, 9, match);
        var snapshot = new OrderBookWidgetData.Snapshot(Component.literal("Product"), Optional.empty(),
            List.of(entry), List.of(), Optional.empty());
        var settings = hints(Mode.Detailed);

        for (boolean showRemaining : List.of(false, true)) {
            settings.showRemainingInWidgetTooltips = showRemaining;
            var level = OrderBookDepth.from(snapshot, DepthMode.Relative, settings).buy().getFirst();
            var tooltip = OrderBookRow.priceTooltip(level, false);
            assertEquals(showRemaining
                ? List.of("41 items at 12.3 coins", "9 orders", "", "Your orders: 2", "Unfilled: ~28 items")
                : List.of("41 items at 12.3 coins", "9 orders", "", "Your orders: 2"),
                tooltip.stream().map(Component::getString).toList());
            assertEquals("41", level.entry().quantityText());
        }

        var unknown = new OrderBookDepth.Level(entry, 41,
            Optional.of(new OrderBookDepth.Hint(new Match(2, OptionalLong.empty()), true, true)));
        var tooltip = OrderBookRow.priceTooltip(unknown, false);
        assertEquals("Unfilled: Unknown", tooltip.getLast().getString());
        settings.mode = Mode.Highlight;
        tooltip = OrderBookRow.priceTooltip(
            OrderBookDepth.from(snapshot, DepthMode.Relative, settings).buy().getFirst(), false);
        assertEquals(List.of("41 items at 12.3 coins", "9 orders"),
            tooltip.stream().map(Component::getString).toList());
    }

    @Test
    void depthModesUseSortedExactPricesAndOneScale() {
        var buys = List.of(
            level(BazaarWidgetViewData.OrderSide.Buy, 46_749_992.9, 1, 1),
            level(BazaarWidgetViewData.OrderSide.Buy, 60_000_000.2, 4, 1),
            level(BazaarWidgetViewData.OrderSide.Buy, 46_749_995.5, 1, 1),
            level(BazaarWidgetViewData.OrderSide.Buy, 60_000_000.3, 1, 1));
        var sells = List.of(
            level(BazaarWidgetViewData.OrderSide.Sell, 69_689_998.5, 1, 1),
            level(BazaarWidgetViewData.OrderSide.Sell, 69_689_998.6, 2, 1),
            level(BazaarWidgetViewData.OrderSide.Sell, 69_689_999.6, 1, 1),
            level(BazaarWidgetViewData.OrderSide.Sell, 75_000_000.0, 1, 1),
            level(BazaarWidgetViewData.OrderSide.Sell, 75_425_921.9, 5, 1),
            level(BazaarWidgetViewData.OrderSide.Sell, 84_059_983.1, 2, 1),
            level(BazaarWidgetViewData.OrderSide.Sell, 93_999_998.2, 6, 1),
            level(BazaarWidgetViewData.OrderSide.Sell, 93_999_987.3, 1, 1));
        var snapshot = new OrderBookWidgetData.Snapshot(
            Component.literal("Flash V"), Optional.empty(), buys, sells, Optional.empty());
        var depth = OrderBookDepth.from(snapshot, DepthMode.Cumulative, hints(Mode.Off));

        assertEquals(List.of(1L, 5L, 6L, 7L), depth.buy().stream().map(OrderBookDepth.Level::depth).toList());
        assertEquals(List.of(1L, 3L, 4L, 5L, 10L, 12L, 13L, 19L),
            depth.sell().stream().map(OrderBookDepth.Level::depth).toList());
        assertEquals(60_000_000.3, depth.buy().getFirst().entry().price());
        assertEquals("60,000,000.2", depth.buy().get(1).entry().priceText());
        assertEquals(93_999_987.3, depth.sell().get(6).entry().price());
        assertEquals("9,689,998.2 coins", depth.spreadText());
        assertEquals(19, depth.maximum());
        assertEquals(7.0 / 19, depth.buy().getLast().fillFraction(depth.maximum()), 0.000001);
        assertEquals(1, depth.sell().getLast().fillFraction(depth.maximum()));
        assertEquals(depth.buy().getFirst().fillFraction(depth.maximum()),
            depth.sell().getFirst().fillFraction(depth.maximum()));
        assertEquals(5, depth.sell().get(4).entry().quantity());
        assertEquals("1 order", depth.sell().get(4).ordersText());
        assertEquals("10 items at 75,425,921.9 coins or cheaper", depth.sell().get(4).boundText(depth.mode()));
        assertEquals("5 items at 60,000,000.2 coins or higher", depth.buy().get(1).boundText(depth.mode()));

        var relative = OrderBookDepth.from(snapshot, DepthMode.Relative, hints(Mode.Off));
        assertEquals(List.of(1L, 4L, 1L, 1L),
            relative.buy().stream().map(OrderBookDepth.Level::depth).toList());
        assertEquals(List.of(1L, 2L, 1L, 1L, 5L, 2L, 1L, 6L),
            relative.sell().stream().map(OrderBookDepth.Level::depth).toList());
        assertEquals(6, relative.maximum());
        assertEquals(4.0 / 6, relative.buy().get(1).fillFraction(relative.maximum()), 0.000001);
        assertEquals(5.0 / 6, relative.sell().get(4).fillFraction(relative.maximum()), 0.000001);
        assertEquals(relative.buy().getFirst().fillFraction(relative.maximum()),
            relative.sell().getFirst().fillFraction(relative.maximum()));
        assertEquals("5 items at 75,425,921.9 coins", relative.sell().get(4).boundText(relative.mode()));
        assertEquals(depth.spreadText(), relative.spreadText());
    }

    @Test
    void missingSidesAndZeroDepthHaveNoSpreadAndWideCountsRemainExact() {
        var empty = OrderBookDepth.from(book(Optional.empty()), DepthMode.Cumulative, hints(Mode.Off));
        assertEquals(0, empty.maximum());
        assertTrue(empty.spread().isEmpty());
        var sell = BazaarWidgetViewData.OrderSide.Sell;
        var depth = OrderBookDepth.from(new OrderBookWidgetData.Snapshot(
            Component.literal("Product"), Optional.empty(), List.of(), List.of(
                level(sell, 101.2, 3_000_000_000L, 9),
                level(sell, 101.1, 0, 0),
                level(sell, 101.3, 3_000_000_000L, 2)),
            Optional.empty()), DepthMode.Cumulative, hints(Mode.Off));
        assertTrue(depth.spread().isEmpty());
        assertEquals("Unavailable", depth.spreadText());
        assertEquals(0, depth.sell().getFirst().fillFraction(depth.maximum()));
        assertEquals(0, depth.sell().getFirst().fillFraction(0));
        assertEquals(6_000_000_000L, depth.maximum());
        assertEquals("6,000,000,000", depth.sell().getLast().depthText());
        assertEquals("9 orders", depth.sell().get(1).ordersText());
        assertEquals("3,000,000,000", depth.sell().get(1).entry().quantityText());
    }

    private static OrderBookHintConfig hints(Mode mode) {
        var hints = new OrderBookHintConfig();
        hints.mode = mode;
        return hints;
    }

    private static OrderBookWidgetData.Entry level(
        BazaarWidgetViewData.OrderSide side,
        double price,
        long quantity,
        long orders
    ) {
        return new OrderBookWidgetData.Entry(side, price, quantity, orders, new Match(0, OptionalLong.empty()));
    }

    private static OrderBookPriceWidgetConfig options(
        OrderBookPriceWidgetConfig.EmbeddedSideDisplay sideDisplay
    ) {
        var options = new OrderBookPriceWidgetConfig();
        options.sideDisplay = sideDisplay;
        return options;
    }

    private static OrderBookWidgetData.Snapshot book(
        Optional<BazaarWidgetViewData.OrderSide> appropriateSide
    ) {
        return new OrderBookWidgetData.Snapshot(
            Component.literal("Product"), Optional.empty(), List.of(), List.of(), appropriateSide);
    }
}
