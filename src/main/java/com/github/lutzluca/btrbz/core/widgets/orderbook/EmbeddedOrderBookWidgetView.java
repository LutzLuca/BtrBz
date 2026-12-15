package com.github.lutzluca.btrbz.core.widgets.orderbook;

import com.github.lutzluca.btrbz.compat.mc.TextCompat;
import com.github.lutzluca.btrbz.core.orderbook.OrderBookHintConfig;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.kit.UiAlign;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiInsets;
import com.github.lutzluca.btrbz.core.ui.kit.UiItem;
import com.github.lutzluca.btrbz.core.ui.kit.UiLabel;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiScrollView;
import com.github.lutzluca.btrbz.core.ui.kit.UiSize;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.kit.UiWrappedLabel;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.WidgetView;
import com.github.lutzluca.btrbz.core.widgets.data.BazaarWidgetViewData;
import com.github.lutzluca.btrbz.core.widgets.data.BazaarWidgetViewData.OrderSide;
import com.github.lutzluca.btrbz.core.widgets.orderbook.OrderBookDepth.Level;
import com.github.lutzluca.btrbz.core.widgets.orderbook.OrderBookDepthTable.DepthMode;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import com.github.lutzluca.btrbz.core.widgets.ui.RetainedRows;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetLayoutTokens;
import com.github.lutzluca.btrbz.data.OrderModels.OrderType;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;

/** Dense numeric order book whose price actions belong to the sign workflow. */
final class EmbeddedOrderBookWidgetView
    implements WidgetView<OrderBookWidgetData.Snapshot, OrderBookPriceWidgetConfig, OrderBookAction> {
    private static final int SIDE_GAP = 4;
    private static final int COLUMN_GAP = 4;
    private static final int SCROLLBAR_THICKNESS = 2;
    private static final int INSET = WidgetLayoutTokens.ROW_HORIZONTAL_PADDING + SCROLLBAR_THICKNESS;

    private final Supplier<OrderBookHintConfig> hintConfig;
    private final UiFlow root = UiFlow.vertical(UiSizing.fixed(1), UiSizing.content());
    private final UiFlow header = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content());
    private @Nullable UiItem item;
    private final UiWrappedLabel itemName = new UiWrappedLabel(Component.empty(), UiTokens.colors().textPrimary());
    private final UiLabel sideTitle = new UiLabel(Component.empty(), UiTokens.colors().buyOrder());
    private final UiFlow sides = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content());
    private final UiFlow stackedSides = UiFlow.vertical(UiSizing.fill(100), UiSizing.content());
    private final Side buy = new Side(OrderSide.Buy);
    private final Side sell = new Side(OrderSide.Sell);

    private OrderBookWidgetData.Snapshot data;
    private OrderBookDepth book;
    private OrderBookPriceWidgetConfig config;
    private OrderType workflowSide;
    private Consumer<OrderBookAction> actions = _ -> {};
    private boolean hasItem;

    EmbeddedOrderBookWidgetView(Supplier<OrderBookHintConfig> hintConfig) {
        this.hintConfig = hintConfig;
        this.header.verticalAlignment(UiAlign.Vertical.CENTER);
        this.header.gap(3);
        this.header.padding(UiInsets.of(0, 2, INSET, INSET));
        this.itemName.horizontalSizing(UiSizing.expand(100));
        this.sides.gap(SIDE_GAP);
        this.stackedSides.gap(SIDE_GAP);
    }

    @Override
    public UiNode root() {
        return this.root;
    }

    @Override
    public void update(
        OrderBookWidgetData.Snapshot data,
        OrderBookPriceWidgetConfig config,
        WidgetSession session,
        Consumer<OrderBookAction> actions
    ) {
        this.data = data;
        this.book = OrderBookDepth.from(data, DepthMode.Hidden, this.hintConfig.get());
        this.config = config;
        this.workflowSide = session.side().orElseThrow();
        this.actions = actions;
        this.itemName.text(UiTokens.readableOnDark(UiStyles.productName(data.nativeName(), false)));

        var headerChildren = new ArrayList<UiNode>(3);
        var itemStack = data.itemStack();
        this.hasItem = itemStack.isPresent();
        if (itemStack.isPresent()) {
            var stack = itemStack.orElseThrow();
            if (this.item == null) {
                this.item = new UiItem(stack, 16);
            } else {
                this.item.stack(stack);
            }
            headerChildren.add(this.item);
        }
        headerChildren.add(this.itemName);
        if (OrderBookWidget.embeddedVisibleSideCount(config, data) == 1) {
            var side = data.appropriateSide().orElseThrow();
            this.sideTitle.text(Component.literal(title(side)).withStyle(UiStyles.color(side.role())));
            headerChildren.add(this.sideTitle);
        }
        this.header.setChildren(headerChildren);
    }

    @Override
    public void updateLayout(UiSize availableSpace) {
        boolean showBuy = OrderBookWidget.showsEmbeddedSide(this.config, this.data, OrderSide.Buy);
        boolean showSell = OrderBookWidget.showsEmbeddedSide(this.config, this.data, OrderSide.Sell);
        boolean single = !showBuy || !showSell;
        var font = Minecraft.getInstance().font;
        var measured = OrderBookColumns.measure(showBuy ? this.book.buy() : List.of(),
            showSell ? this.book.sell() : List.of(), font::width);
        int preferredContentWidth = OrderBookWidget.embeddedContentWidth(this.config, this.data);
        int preferredWidth = single ? preferredContentWidth : Math.max(1, (preferredContentWidth - SIDE_GAP) / 2);
        int minimumWidth = OrderBookColumns.numeric(1, measured, this.config.showOrderCount, INSET, COLUMN_GAP).width();
        boolean stacked = !single && minimumWidth * 2 + SIDE_GAP > availableSpace.width();
        int fittingWidth = single || stacked ? availableSpace.width() : (availableSpace.width() - SIDE_GAP) / 2;
        var columns = OrderBookColumns.numeric(Math.min(preferredWidth, Math.max(1, fittingWidth)),
            measured, this.config.showOrderCount, INSET, COLUMN_GAP);
        int width = single || stacked ? columns.width() : columns.width() * 2 + SIDE_GAP;
        this.root.horizontalSizing(UiSizing.fixed(width));

        int nameWidth = Math.max(1, width - INSET * 2 - (this.hasItem ? 16 + this.header.gap() : 0)
            - (single ? font.width(this.sideTitle.text()) + this.header.gap() : 0));
        int nameLines = Math.max(1, font.split(this.itemName.text(), nameWidth).size());
        int nameHeight = nameLines * font.lineHeight + Math.max(0, nameLines - 1) * 2;
        int headerHeight = Math.max(this.hasItem ? 16 : 0, nameHeight) + this.header.padding().vertical();
        int columnHeaderHeight = font.lineHeight + 4 + (single ? 0 : font.lineHeight + 1);
        int availableHeight = availableSpace.height() - headerHeight;
        int viewportSpace = (stacked ? (availableHeight - SIDE_GAP) / 2 : availableHeight) - columnHeaderHeight;
        int rowHeight = WidgetLayoutTokens.singleLineRowHeight(font.lineHeight);
        int fittingRows = Math.max(1, (viewportSpace + WidgetLayoutTokens.LIST_GAP)
            / (rowHeight + WidgetLayoutTokens.LIST_GAP));
        int levelCount = Math.max(showBuy ? this.book.buy().size() : 0, showSell ? this.book.sell().size() : 0);
        int visibleRows = Math.min(Math.max(1, levelCount),
            Math.min(Math.max(1, this.config.visibleRows), fittingRows));
        int viewportHeight = WidgetLayoutTokens.listViewportHeight(rowHeight, visibleRows);

        this.buy.update(this.book.buy(), columns, rowHeight, viewportHeight, columnHeaderHeight, single,
            this.workflowSide, this.actions);
        this.sell.update(this.book.sell(), columns, rowHeight, viewportHeight, columnHeaderHeight, single,
            this.workflowSide, this.actions);

        var sideNodes = new ArrayList<UiNode>(2);
        if (showBuy) {
            sideNodes.add(this.buy);
        }
        if (showSell) {
            sideNodes.add(this.sell);
        }

        if (stacked) {
            this.sides.clearChildren();
            this.stackedSides.setChildren(sideNodes);
        } else {
            this.stackedSides.clearChildren();
            this.sides.setChildren(sideNodes);
        }
        this.root.setChildren(List.of(this.header, stacked ? this.stackedSides : this.sides));
    }

    private static String title(OrderSide side) {
        return side == OrderSide.Buy ? "Buy orders" : "Sell offers";
    }

    private static List<Component> priceTooltip(Level level, OrderType workflowSide) {
        var entry = level.entry();
        double submittedPrice = OrderBookPriceComponent.adjustPrice(entry.price(), workflowSide);
        String adjustment = Double.compare(submittedPrice, entry.price()) == 0
            ? "" : workflowSide == OrderType.Buy ? " (+0.1)" : " (-0.1)";
        var tooltip = OrderBookRow.priceTooltip(level, false);
        tooltip.add(Component.empty());
        tooltip.add(
            Component.literal("Click: submit ").withStyle(UiStyles.label())
                .append(Component.literal(BazaarWidgetViewData.formatPrice(submittedPrice)).withStyle(UiStyles.money()))
                .append(Component.literal(adjustment).withStyle(UiStyles.money())));
        tooltip.add(Component.literal("Ctrl-click: copy ").withStyle(UiStyles.label())
            .append(Component.literal(entry.priceText()).withStyle(UiStyles.money())));
        return tooltip;
    }

    private static final class Side extends UiNode {
        private final Headers headers;
        private final UiFlow rowFlow = UiFlow.vertical(UiSizing.fill(100), UiSizing.content())
            .gap(WidgetLayoutTokens.LIST_GAP);
        private final UiScrollView scroller;
        private final RetainedRows<Long, OrderBookRow> retainedRows = new RetainedRows<>();
        private List<OrderBookRow> rows = List.of();
        private final UiLabel empty;
        private final List<UiNode> children;

        private Side(OrderSide side) {
            this.headers = new Headers(side);
            this.scroller = new UiScrollView(UiSizing.fill(100), UiSizing.fixed(1), this.rowFlow)
                .scrollbarThickness(SCROLLBAR_THICKNESS)
                .scrollbarColor(UiTokens.colors().scrollbar());
            this.empty = new UiLabel(
                Component.literal(side == OrderSide.Buy ? "No buy orders" : "No sell offers"),
                UiTokens.colors().textMuted());
            this.empty.margins(UiInsets.of(0, 0, INSET, 0));
            this.children = List.of(this.headers, this.scroller);
            this.attachChild(this.headers);
            this.attachChild(this.scroller);
            this.sizing(UiSizing.fixed(1), UiSizing.fixed(1));
        }

        private void update(
            List<Level> levels,
            OrderBookColumns columns,
            int rowHeight,
            int viewportHeight,
            int headerHeight,
            boolean single,
            OrderType workflowSide,
            Consumer<OrderBookAction> actions
        ) {
            this.rows = this.retainedRows.reconcile(levels,
                level -> Double.doubleToLongBits(level.entry().price()),
                (level, _) -> new OrderBookRow(level, this.scroller, true),
                (row, level, index) -> row.update(level, columns, 0, rowHeight, priceTooltip(level, workflowSide),
                    actions, index == 0));

            var listRows = new ArrayList<UiNode>(this.rows);
            if (levels.isEmpty()) {
                this.empty.verticalSizing(UiSizing.fixed(rowHeight));
                listRows.add(this.empty);
            }
            this.rowFlow.setChildren(listRows);
            this.scroller.verticalSizing(UiSizing.fixed(viewportHeight));
            this.headers.update(columns, headerHeight, !single);
            this.sizing(UiSizing.fixed(columns.width()), UiSizing.fixed(headerHeight + viewportHeight));
        }

        @Override
        public List<UiNode> children() {
            return this.children;
        }

        @Override
        protected void onLayout() {
            int headerH = this.headers.measure(UiSize.of(this.width, this.height)).height();
            this.headers.layout(this.x, this.y, this.width, headerH);
            this.scroller.layout(this.x, this.y + headerH, this.width, Math.max(0, this.height - headerH));
        }

        @Override
        public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
            if (!this.visible) {
                return;
            }
            boolean suppress = !this.scroller.isPointerInsideViewport(mouseX, mouseY)
                || this.scroller.thumbCaptured();
            for (var row : this.rows) {
                row.suppressHover(suppress);
            }
            super.draw(graphics, mouseX, mouseY, partialTick, delta);
            this.headers.draw(graphics, mouseX, mouseY, partialTick, delta);
            this.scroller.draw(graphics, mouseX, mouseY, partialTick, delta);
        }
    }

    private static final class Headers extends UiNode {
        private final OrderSide side;
        private final TextCompat.RetainedRow text = new TextCompat.RetainedRow();
        private final FormattedCharSequence title;
        private final FormattedCharSequence price = Component.literal("Price").getVisualOrderText();
        private final FormattedCharSequence quantity = Component.literal("Quantity").getVisualOrderText();
        private final FormattedCharSequence orders = Component.literal("Orders").getVisualOrderText();
        private OrderBookColumns columns;
        private boolean showTitle;

        private Headers(OrderSide side) {
            this.side = side;
            this.title = Component.literal(title(side)).getVisualOrderText();
        }

        private void update(OrderBookColumns columns, int height, boolean showTitle) {
            this.columns = columns;
            this.showTitle = showTitle;
            this.sizing(UiSizing.fill(100), UiSizing.fixed(height));
        }

        @Override
        public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
            if (!this.visible || this.columns == null) {
                return;
            }
            var font = Minecraft.getInstance().font;
            int headerY = this.y + (this.showTitle ? font.lineHeight + 1 : 0);
            this.text.begin();
            if (this.showTitle) {
                int titleX = this.side == OrderSide.Buy ? INSET : this.width - INSET - font.width(this.title);
                this.text.draw(graphics, font, this.title, this.x + titleX, this.y,
                    UiStyles.argb(this.side.role()), false);
            }
            this.text.draw(graphics, font, this.price,
                this.x + this.columns.priceTextX(this.side, font.width(this.price)), headerY,
                UiTokens.colors().textSecondary(), false);
            this.text.draw(graphics, font, this.quantity,
                this.x + this.columns.quantityTextX(this.side, font.width(this.quantity)), headerY,
                UiTokens.colors().textSecondary(), false);
            if (this.columns.hasOrders()) {
                this.text.draw(graphics, font, this.orders,
                    this.x + this.columns.ordersTextX(this.side, font.width(this.orders)), headerY,
                    UiTokens.colors().textSecondary(), false);
            }
            graphics.fill(this.x + INSET, this.y + this.height - 2,
                this.x + this.width - INSET, this.y + this.height - 1, OrderBookStyles.dividerColor());
        }
    }
}
