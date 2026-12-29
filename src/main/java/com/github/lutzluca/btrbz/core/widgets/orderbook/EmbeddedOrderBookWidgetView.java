package com.github.lutzluca.btrbz.core.widgets.orderbook;

import com.github.lutzluca.btrbz.core.orderbook.OrderBookHintConfig;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.kit.UiAlign;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiInsets;
import com.github.lutzluca.btrbz.core.ui.kit.UiItem;
import com.github.lutzluca.btrbz.core.ui.kit.UiLabel;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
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
import com.github.lutzluca.btrbz.core.widgets.ui.BazaarUi;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetChrome;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetLayoutTokens;
import com.github.lutzluca.btrbz.data.OrderModels.OrderType;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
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
    private final UiNode collapseToggle;
    private @Nullable UiItem item;
    private final UiWrappedLabel itemName = new UiWrappedLabel(Component.empty(), UiTokens.colors().textPrimary());
    private final UiLabel sideTitle = new UiLabel(Component.empty(), UiTokens.colors().buyOrder());
    private final UiFlow collapsedHeader = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
        .verticalAlignment(UiAlign.Vertical.CENTER)
        .gap(WidgetChrome.COLLAPSE_TOGGLE_GAP);
    private final UiNode collapsedExpandIcon = WidgetChrome.expandIcon();
    private final UiLabel collapsedTitle = new UiLabel(
        Component.literal("Order Book").withStyle(UiStyles.heading()),
        UiTokens.colors().textPrimary());
    private final UiNode collapsedSpacer = BazaarUi.spacer();
    private final UiLabel collapsedSideTitle = new UiLabel(Component.empty(), UiTokens.colors().buyOrder());
    private final UiFlow sides = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content());
    private final UiFlow stackedSides = UiFlow.vertical(UiSizing.fill(100), UiSizing.content());
    private final OrderBookSideSection buy = createSide(OrderSide.Buy);
    private final OrderBookSideSection sell = createSide(OrderSide.Sell);

    private OrderBookWidgetData.Snapshot data;
    private OrderBookDepth book;
    private OrderBookPriceWidgetConfig config;
    private OrderType workflowSide;
    private Consumer<OrderBookAction> actions = _ -> {};
    private boolean collapsed;
    private Runnable onToggleCollapse = () -> {};

    EmbeddedOrderBookWidgetView(Supplier<OrderBookHintConfig> hintConfig) {
        this.hintConfig = hintConfig;
        this.collapseToggle = WidgetChrome.collapseToggle("Order Book Price", () -> this.onToggleCollapse.run());
        this.header.verticalAlignment(UiAlign.Vertical.CENTER);
        this.header.gap(3);
        this.header.padding(UiInsets.of(0, 2, 0, INSET));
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
        this.itemName.text(UiStyles.productName(data.nativeName(), false));

        var headerChildren = new ArrayList<UiNode>(4);
        headerChildren.add(this.collapseToggle);
        var itemStack = data.itemStack();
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

        var collapsedChildren = new ArrayList<UiNode>(4);
        collapsedChildren.add(this.collapsedExpandIcon);
        collapsedChildren.add(this.collapsedTitle);

        if (embeddedVisibleSideCount(config, data) == 1) {
            var side = data.appropriateSide().orElseThrow();
            var sideComponent = Component.literal(title(side)).withStyle(UiStyles.color(side.role()));
            this.sideTitle.text(sideComponent);
            this.collapsedSideTitle.text(sideComponent);
            headerChildren.add(this.sideTitle);
            collapsedChildren.add(this.collapsedSpacer);
            collapsedChildren.add(this.collapsedSideTitle);
        }
        this.header.setChildren(headerChildren);
        this.collapsedHeader.setChildren(collapsedChildren);
    }

    @Override
    public void updateCollapsed(boolean collapsed, Runnable onToggleCollapse) {
        this.collapsed = collapsed;
        this.onToggleCollapse = onToggleCollapse;
    }

    @Override
    public void updateLayout(UiSize availableSpace) {
        boolean showBuy = showsEmbeddedSide(this.config, this.data, OrderSide.Buy);
        boolean showSell = showsEmbeddedSide(this.config, this.data, OrderSide.Sell);
        boolean single = !showBuy || !showSell;
        var font = Minecraft.getInstance().font;
        var measured = OrderBookColumns.measure(showBuy ? this.book.buy() : List.of(),
            showSell ? this.book.sell() : List.of(), font::width);
        int preferredContentWidth = embeddedContentWidth(this.config, this.data);
        int minimumWidth = OrderBookColumns.numeric(1, measured, this.config.showOrderCount, INSET, COLUMN_GAP).width();
        boolean stacked = !single && minimumWidth * 2 + SIDE_GAP > availableSpace.width();
        int preferredWidth = single || stacked
            ? preferredContentWidth
            : Math.max(1, (preferredContentWidth - SIDE_GAP) / 2);
        int fittingWidth = single || stacked ? availableSpace.width() : (availableSpace.width() - SIDE_GAP) / 2;
        var columns = OrderBookColumns.numeric(Math.min(preferredWidth, Math.max(1, fittingWidth)),
            measured, this.config.showOrderCount, INSET, COLUMN_GAP);
        int width = single || stacked ? columns.width() : columns.width() * 2 + SIDE_GAP;
        this.root.horizontalSizing(UiSizing.fixed(width));

        if (this.collapsed) {
            int sideReserve = single ? font.width(this.collapsedSideTitle.text()) + 6 : 0;
            this.collapsedTitle.maxWidth(Math.max(16, width - WidgetChrome.COLLAPSE_TOGGLE_RESERVATION - sideReserve));
            this.root.setChildren(List.of(this.collapsedHeader));
            return;
        }

        int headerHeight = this.header.measure(UiSize.of(width, availableSpace.height())).height();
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

        var side = this.workflowSide;
        this.buy.update(this.book.buy(), columns, 0, rowHeight, viewportHeight, columnHeaderHeight,
            !single, level -> priceTooltip(level, side), this.actions);
        this.sell.update(this.book.sell(), columns, 0, rowHeight, viewportHeight, columnHeaderHeight,
            !single, level -> priceTooltip(level, side), this.actions);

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

    private static OrderBookSideSection createSide(OrderSide side) {
        return new OrderBookSideSection(
            side,
            INSET,
            SCROLLBAR_THICKNESS,
            UiTokens.colors().scrollbar(),
            true,
            false);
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

    static boolean showsEmbeddedSide(
        OrderBookPriceWidgetConfig options,
        OrderBookWidgetData.Snapshot book,
        OrderSide side
    ) {
        return options.sideDisplay == OrderBookPriceWidgetConfig.EmbeddedSideDisplay.Both
            || book.appropriateSide().isEmpty()
            || book.appropriateSide().filter(side::equals).isPresent();
    }

    static int embeddedContentWidth(
        OrderBookPriceWidgetConfig options,
        OrderBookWidgetData.Snapshot book
    ) {
        return Math.max(1, options.contentWidth);
    }

    static int embeddedVisibleSideCount(
        OrderBookPriceWidgetConfig options,
        OrderBookWidgetData.Snapshot book
    ) {
        int visibleSides = 0;
        if (showsEmbeddedSide(options, book, OrderSide.Buy)) {
            visibleSides++;
        }
        if (showsEmbeddedSide(options, book, OrderSide.Sell)) {
            visibleSides++;
        }
        return visibleSides;
    }
}
