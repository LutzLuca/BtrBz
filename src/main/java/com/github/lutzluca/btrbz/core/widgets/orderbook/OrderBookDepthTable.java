package com.github.lutzluca.btrbz.core.widgets.orderbook;

import com.github.lutzluca.btrbz.core.orderbook.OrderBookHintConfig;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiSize;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.data.BazaarWidgetViewData.OrderSide;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetLayoutTokens;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.ARGB;

/** Mirrored native depth geometry reused by Item Info's Order Book tab. */
public final class OrderBookDepthTable extends UiNode {
    public enum DepthMode {
        Hidden, Relative, Cumulative
    }

    private static final int SIDE_GAP = 12;
    private static final int SCROLLBAR_THICKNESS = 2;
    static final int INSET = WidgetLayoutTokens.ROW_HORIZONTAL_PADDING
        + SCROLLBAR_THICKNESS + WidgetLayoutTokens.SCROLLBAR_CONTENT_GAP;
    private static final int COLUMN_GAP = 8;

    private final OrderBookSideSection buy = createSide(OrderSide.Buy);
    private final OrderBookSideSection sell = createSide(OrderSide.Sell);
    private final List<UiNode> children = List.of(this.buy, this.sell);
    private final Consumer<OrderBookAction> actions;
    private boolean stacked;
    private boolean synchronizing;
    private OrderBookSideSection scrollLeader = this.buy;

    public OrderBookDepthTable(DoubleConsumer onSelectPrice) {
        this.actions = action -> {
            if (action instanceof OrderBookAction.SelectPrice select) {
                onSelectPrice.accept(select.price());
            }
        };
        this.attachChild(this.buy);
        this.attachChild(this.sell);
        this.sizing(UiSizing.fixed(1), UiSizing.fixed(1));
        this.buy.scroller().onScroll((offset, instant) -> this.synchronizeScroll(this.buy, this.sell, offset, instant));
        this.sell.scroller()
            .onScroll((offset, instant) -> this.synchronizeScroll(this.sell, this.buy, offset, instant));
    }

    public void resetScroll() {
        this.buy.scroller().scrollToOffset(0, true);
        this.sell.scroller().scrollToOffset(0, true);
    }

    public void update(
        OrderBookWidgetData.Snapshot snapshot,
        OrderBookHintConfig hints,
        DepthMode mode,
        boolean showOrders,
        int availableWidth,
        int availableHeight
    ) {
        var book = OrderBookDepth.from(snapshot, mode, hints);
        var font = Minecraft.getInstance().font;
        var measured = OrderBookColumns.measure(book.buy(), book.sell(), font::width);
        int priceWidth = measured.price();
        int quantityWidth = measured.quantity();
        int ordersWidth = showOrders ? measured.orders() : 0;
        int totalWidth = font.width("Total");

        var levels = new ArrayList<>(book.buy());
        levels.addAll(book.sell());
        for (var level : levels) {
            totalWidth = Math.max(totalWidth, font.width(level.depthText()));
        }

        boolean cumulative = book.mode() == DepthMode.Cumulative;
        int minimumTotalWidth = cumulative ? Math.max(40, totalWidth + 6) : 0;
        if (book.mode() == DepthMode.Relative) {
            quantityWidth = Math.max(64, quantityWidth + 6);
        }
        int columnGaps = COLUMN_GAP * (1 + (showOrders ? 1 : 0) + (cumulative ? 1 : 0));
        int minimumSideWidth = priceWidth + quantityWidth + ordersWidth + minimumTotalWidth
            + columnGaps + INSET * 2;
        this.stacked = minimumSideWidth * 2 + SIDE_GAP > availableWidth;
        int sideWidth = this.stacked
            ? Math.max(minimumSideWidth, availableWidth)
            : Math.max(minimumSideWidth, (availableWidth - SIDE_GAP) / 2);
        int columnSpace = sideWidth - columnGaps - INSET * 2;
        int depthWidth = 0;
        switch (book.mode()) {
            case Hidden -> {
                var numeric = OrderBookColumns.numeric(sideWidth, measured, showOrders, INSET, COLUMN_GAP);
                priceWidth = numeric.priceWidth();
                quantityWidth = numeric.quantityWidth();
                ordersWidth = numeric.ordersWidth();
            }
            case Cumulative -> depthWidth = Math.max(1, columnSpace - priceWidth - quantityWidth - ordersWidth);
            case Relative -> quantityWidth = Math.max(1, columnSpace - priceWidth - ordersWidth);
        }
        var columns = new OrderBookColumns(sideWidth, priceWidth, quantityWidth,
            ordersWidth, depthWidth, book.mode() == DepthMode.Relative, INSET, COLUMN_GAP);
        int contentWidth = this.stacked ? sideWidth : sideWidth * 2 + SIDE_GAP;

        int rowHeight = font.lineHeight * 2 + 4;
        int headerHeight = font.lineHeight * 2 + 9;
        int maximumViewport = Math.max(rowHeight,
            (this.stacked ? (availableHeight - SIDE_GAP) / 2 : availableHeight) - headerHeight);
        int fittingRows = Math.max(1, (maximumViewport + WidgetLayoutTokens.LIST_GAP)
            / (rowHeight + WidgetLayoutTokens.LIST_GAP));
        int levelCount = Math.max(book.buy().size(), book.sell().size());
        int visibleRows = Math.min(Math.max(1, levelCount), fittingRows);
        int viewportHeight = WidgetLayoutTokens.listViewportHeight(rowHeight, visibleRows);
        int height = headerHeight + viewportHeight;

        boolean hasTotal = columns.hasTotal();
        this.buy.update(book.buy(), columns, book.maximum(), rowHeight, viewportHeight, headerHeight,
            true, levelCount, level -> OrderBookRow.priceTooltip(level, hasTotal), this.actions);
        this.sell.update(book.sell(), columns, book.maximum(), rowHeight, viewportHeight, headerHeight,
            true, levelCount, level -> OrderBookRow.priceTooltip(level, hasTotal), this.actions);
        int tableHeight = this.stacked ? height * 2 + SIDE_GAP : height;
        this.sizing(UiSizing.fixed(contentWidth), UiSizing.fixed(tableHeight));
    }

    @Override
    public List<UiNode> children() {
        return this.children;
    }

    @Override
    protected void onLayout() {
        int cursorX = this.x;
        int cursorY = this.y;
        for (var child : this.children) {
            var size = child.measure(UiSize.of(this.width, this.height));
            child.layout(cursorX, cursorY, size.width(), size.height());
            if (this.stacked) {
                cursorY += size.height() + SIDE_GAP;
            } else {
                cursorX += size.width() + SIDE_GAP;
            }
        }
        var follower = this.scrollLeader == this.buy ? this.sell : this.buy;
        this.synchronizeScroll(this.scrollLeader, follower, this.scrollLeader.scroller().scrollOffset(), true);
    }

    private void synchronizeScroll(
        OrderBookSideSection source,
        OrderBookSideSection follower,
        double offset,
        boolean instant
    ) {
        if (this.synchronizing) {
            return;
        }
        this.scrollLeader = source;
        this.synchronizing = true;
        try {
            follower.scroller().scrollToOffset(offset, instant);
        } finally {
            this.synchronizing = false;
        }
    }

    @Override
    public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
        if (!this.visible) {
            return;
        }
        super.draw(graphics, mouseX, mouseY, partialTick, delta);
        this.buy.draw(graphics, mouseX, mouseY, partialTick, delta);
        this.sell.draw(graphics, mouseX, mouseY, partialTick, delta);
    }

    private static OrderBookSideSection createSide(OrderSide side) {
        return new OrderBookSideSection(
            side,
            INSET,
            SCROLLBAR_THICKNESS,
            ARGB.multiplyAlpha(UiTokens.colors().scrollbar(), 0.55F),
            false,
            true);
    }
}
