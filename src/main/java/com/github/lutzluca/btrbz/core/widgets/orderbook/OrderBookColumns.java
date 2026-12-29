package com.github.lutzluca.btrbz.core.widgets.orderbook;

import com.github.lutzluca.btrbz.core.widgets.data.BazaarWidgetViewData.OrderSide;
import java.util.List;
import java.util.function.ToIntFunction;

/** Native text measurements and columns shared by both order books. */
record OrderBookColumns(
    int width, int priceWidth, int quantityWidth, int ordersWidth, int totalWidth,
    boolean quantityBar, int inset, int gap, boolean mirrored
) {
    private static final int PRICE_WEIGHT = 43;
    private static final int QUANTITY_WEIGHT = 32;
    private static final int ORDERS_WEIGHT = 17;

    OrderBookColumns(
        int width,
        int priceWidth,
        int quantityWidth,
        int ordersWidth,
        int totalWidth,
        boolean quantityBar,
        int inset,
        int gap
    ) {
        this(width, priceWidth, quantityWidth, ordersWidth, totalWidth, quantityBar, inset, gap, true);
    }

    static Widths measure(
        List<OrderBookDepth.Level> buy,
        List<OrderBookDepth.Level> sell,
        ToIntFunction<String> textWidth
    ) {
        return measure(buy, sell, textWidth, "Quantity");
    }

    static Widths measure(
        List<OrderBookDepth.Level> buy,
        List<OrderBookDepth.Level> sell,
        ToIntFunction<String> textWidth,
        String quantityHeader
    ) {
        int price = textWidth.applyAsInt("Price");
        int quantity = textWidth.applyAsInt(quantityHeader);
        int orders = textWidth.applyAsInt("Orders");
        for (var entries : List.of(buy, sell)) {
            for (var level : entries) {
                var entry = level.entry();
                int marker = level.hint().isPresent()
                    ? textWidth.applyAsInt(OrderBookRow.MARKER) + OrderBookRow.MARKER_GAP : 0;
                price = Math.max(price, textWidth.applyAsInt(entry.priceText()) + marker);
                quantity = Math.max(quantity, textWidth.applyAsInt(entry.quantityText()));
                orders = Math.max(orders, textWidth.applyAsInt(level.ordersColumnText()));
            }
        }
        return new Widths(price, quantity, orders);
    }

    static OrderBookColumns numeric(int preferredWidth, Widths measured, boolean showOrders, int inset, int gap) {
        return numeric(preferredWidth, measured, showOrders, inset, gap, true);
    }

    static OrderBookColumns numeric(
        int preferredWidth,
        Widths measured,
        boolean showOrders,
        int inset,
        int gap,
        boolean mirrored
    ) {
        int minimumOrders = showOrders ? measured.orders() : 0;
        int gaps = gap * (showOrders ? 2 : 1);
        int width = Math.max(preferredWidth, measured.price() + measured.quantity() + minimumOrders + gaps + inset * 2);
        int columnSpace = width - gaps - inset * 2;
        int orders = showOrders
            ? Math.clamp(columnSpace * ORDERS_WEIGHT / (PRICE_WEIGHT + QUANTITY_WEIGHT + ORDERS_WEIGHT),
                minimumOrders, columnSpace - measured.price() - measured.quantity())
            : 0;
        int priceAndQuantitySpace = columnSpace - orders;
        int price = Math.clamp(priceAndQuantitySpace * PRICE_WEIGHT / (PRICE_WEIGHT + QUANTITY_WEIGHT),
            measured.price(), priceAndQuantitySpace - measured.quantity());
        return new OrderBookColumns(
            width, price, priceAndQuantitySpace - price, orders, 0, false, inset, gap, mirrored);
    }

    boolean hasTotal() {
        return this.totalWidth > 0;
    }

    boolean hasOrders() {
        return this.ordersWidth > 0;
    }

    boolean hasDepth() {
        return this.hasTotal() || this.quantityBar;
    }

    private OrderSide layoutSide(OrderSide side) {
        return this.mirrored ? side : OrderSide.Buy;
    }

    int priceX(OrderSide side) {
        return this.layoutSide(side) == OrderSide.Buy ? this.inset : this.width - this.inset - this.priceWidth;
    }

    int priceTextX(OrderSide side, int textWidth) {
        return this.priceX(side) + this.priceWidth - textWidth;
    }

    int quantityX(OrderSide side) {
        var resolved = this.layoutSide(side);
        if (this.quantityBar) {
            return resolved == OrderSide.Buy ? this.width - this.inset - this.quantityWidth : this.inset;
        }
        return resolved == OrderSide.Buy
            ? this.inset + this.priceWidth + this.gap
            : this.priceX(side) - this.gap - this.quantityWidth;
    }

    int quantityTextX(OrderSide side, int textWidth) {
        if (this.quantityBar) {
            return this.quantityX(side) + 3
                + (this.layoutSide(side) == OrderSide.Buy ? this.quantityWidth - 6 - textWidth : 0);
        }
        return this.quantityX(side) + this.quantityWidth - textWidth;
    }

    int ordersX(OrderSide side) {
        var resolved = this.layoutSide(side);
        if (this.quantityBar) {
            return resolved == OrderSide.Buy
                ? this.priceX(side) + this.priceWidth + this.gap
                : this.priceX(side) - this.gap - this.ordersWidth;
        }
        return resolved == OrderSide.Buy
            ? this.quantityX(side) + this.quantityWidth + this.gap
            : this.quantityX(side) - this.gap - this.ordersWidth;
    }

    int ordersTextX(OrderSide side, int textWidth) {
        return this.ordersX(side) + this.ordersWidth - textWidth;
    }

    int totalX(OrderSide side) {
        return this.layoutSide(side) == OrderSide.Buy ? this.width - this.inset - this.totalWidth : this.inset;
    }

    int totalTextX(OrderSide side, int textWidth) {
        return this.totalX(side) + 3
            + (this.layoutSide(side) == OrderSide.Buy ? this.totalWidth - 6 - textWidth : 0);
    }

    int barX(OrderSide side) {
        return this.hasTotal() ? this.totalX(side) : this.quantityX(side);
    }

    int barWidth() {
        return this.hasTotal() ? this.totalWidth : this.quantityWidth;
    }

    record Widths(int price, int quantity, int orders) {}
}
