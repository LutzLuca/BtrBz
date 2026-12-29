package com.github.lutzluca.btrbz.core.widgets.productcontext;

import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.kit.UiAlign;
import com.github.lutzluca.btrbz.core.ui.kit.UiDivider;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiInsets;
import com.github.lutzluca.btrbz.core.ui.kit.UiItem;
import com.github.lutzluca.btrbz.core.ui.kit.UiLabel;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.WidgetView;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import com.github.lutzluca.btrbz.core.widgets.ui.BazaarUi;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetChrome;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetTooltips;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.utils.Utils;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.ToDoubleFunction;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

final class ProductContextWidgetView
    implements WidgetView<ProductContextWidgetData.Snapshot, ProductContextWidgetConfig, Void> {
    private static final int COLUMN_GAP = 14;
    private static final int TABLE_COL_GAP = 10;
    private final UiFlow root = UiFlow.vertical(UiSizing.fixed(1), UiSizing.content()).gap(2);
    private List<UiNode> expandedChildren = List.of();
    private @Nullable UiFlow collapsedHeader;
    private Runnable onToggleCollapse = () -> {};

    @Override
    public UiNode root() {
        return this.root;
    }

    @Override
    public void update(
        ProductContextWidgetData.Snapshot data,
        ProductContextWidgetConfig config,
        WidgetSession session,
        Consumer<Void> actions
    ) {
        if (data.product().isEmpty()) {
            this.expandedChildren = List.of();
            this.collapsedHeader = null;
            this.root.clearChildren();
            return;
        }

        var metrics = metrics(data, config);
        boolean detailedTable = metrics.size() > 1;
        var spreadPerItem = signed(data.perItem(), false, config);
        int quantity = data.quantity().orElse(0);
        boolean showInventory = config.showInventoryTotal && quantity > 0;
        var inventorySpread = signed(data.total(), true, config);
        var spreadLabel = Component.literal("Spread / item").withStyle(UiStyles.primary());
        var inventoryLabel = Component.literal("Inventory spread").withStyle(UiStyles.label());
        int spreadWidth = lineWidth(spreadLabel, spreadPerItem);
        int inventoryWidth = showInventory ? lineWidth(inventoryLabel, inventorySpread) : 0;

        int width = Math.max(180, config.contentWidth);
        int labelColWidth = 0;
        int buyColWidth = textWidth("Buy order");
        int sellColWidth = textWidth("Sell offer");

        if (detailedTable) {
            for (var metric : metrics) {
                labelColWidth = Math.max(labelColWidth, textWidth(metric.title()));
                buyColWidth = Math.max(buyColWidth, textWidth(metric.buy()));
                sellColWidth = Math.max(sellColWidth, textWidth(metric.sell()));
            }
            width = Math.max(width, labelColWidth + buyColWidth + sellColWidth + TABLE_COL_GAP * 2 + 8);
        } else {
            var quote = metrics.getFirst();
            int parallelWidth = Math.max(
                textWidth("Buy order") + textWidth(quote.buy()),
                textWidth("Sell offer") + textWidth(quote.sell())) + 14;
            width = Math.max(width, parallelWidth * 2 + COLUMN_GAP);
        }
        int singleFooterMin = Math.max(spreadWidth, inventoryWidth);
        boolean pairedFooter = showInventory && !detailedTable
            && spreadWidth + inventoryWidth + COLUMN_GAP <= width;
        width = Math.max(width, singleFooterMin);
        this.root.horizontalSizing(UiSizing.fixed(width));

        var children = new ArrayList<UiNode>();
        children.add(this.buildProductHeader(data, width));

        boolean noMarket = data.prices().highestBuyOrderPrice().isEmpty()
            && data.prices().lowestSellOfferPrice().isEmpty()
            && data.activity().isEmpty();
        if (noMarket) {
            children.add(label(Component.literal("Market unavailable").withStyle(UiStyles.muted())));
        } else if (detailedTable) {
            int remaining = Math.max(0, width - labelColWidth - TABLE_COL_GAP * 2);
            int rightCol = Math.max(sellColWidth, Math.min(remaining - buyColWidth, remaining / 2));
            int midCol = Math.max(buyColWidth, remaining - rightCol);
            children.add(tableRow(
                Component.empty(),
                Component.literal("Buy order").withStyle(UiStyles.color(UiTokens.colors().buyOrder())),
                Component.literal("Sell offer").withStyle(UiStyles.color(UiTokens.colors().sellOffer())),
                labelColWidth, midCol, rightCol));
            for (var metric : metrics) {
                children.add(tableRow(
                    Component.literal(metric.title()).withStyle(UiStyles.label()),
                    metric.buy(),
                    metric.sell(),
                    labelColWidth, midCol, rightCol));
            }
        } else {
            var quote = metrics.getFirst();
            var buyTitle = Component.literal("Buy order").withStyle(UiStyles.color(UiTokens.colors().buyOrder()));
            var sellTitle = Component.literal("Sell offer").withStyle(UiStyles.color(UiTokens.colors().sellOffer()));
            children.add(pairedRow(buyTitle, quote.buy(), sellTitle, quote.sell(), width));
        }

        var divider = new UiDivider();
        divider.margins(UiInsets.both(0, 2));
        children.add(divider);

        String spreadTooltip = "Raw difference between lowest sell offer and highest buy order. "
            + "Excludes Bazaar taxes and order-book depth.";
        if (showInventory && pairedFooter) {
            var spreadRow = pairedRow(
                spreadLabel, spreadPerItem, spreadWidth,
                inventoryLabel, inventorySpread, inventoryWidth, width);
            String formattedCount = Utils.formatDecimal(quantity, 0, true);
            spreadRow.tooltip(WidgetTooltips.wrapped(List.of(
                Component.literal(spreadTooltip).withStyle(UiStyles.label()),
                Component.literal("Inventory spread multiplies per-item spread by " + formattedCount
                    + (quantity == 1 ? " item." : " items.")).withStyle(UiStyles.muted()))));
            children.add(spreadRow);
        } else if (showInventory) {
            String formattedCount = Utils.formatDecimal(quantity, 0, true);
            var spreadRow = valueLine(spreadLabel, spreadPerItem);
            spreadRow.tooltip(WidgetTooltips.wrapped(spreadTooltip));
            var invRow = valueLine(inventoryLabel, inventorySpread);
            invRow.tooltip(WidgetTooltips.wrapped(List.of(
                Component.literal("Inventory spread multiplies per-item spread by " + formattedCount
                    + (quantity == 1 ? " item." : " items.")).withStyle(UiStyles.label()),
                Component.literal(spreadTooltip).withStyle(UiStyles.muted()))));
            children.add(spreadRow);
            children.add(invRow);
        } else {
            var spreadRow = valueLine(spreadLabel, spreadPerItem);
            spreadRow.tooltip(WidgetTooltips.wrapped(spreadTooltip));
            children.add(spreadRow);
        }

        this.expandedChildren = List.copyOf(children);
        this.collapsedHeader = this.buildCollapsedHeader(data, spreadPerItem, width);
    }

    @Override
    public void updateCollapsed(boolean collapsed, Runnable onToggleCollapse) {
        this.onToggleCollapse = onToggleCollapse;
        if (this.collapsedHeader == null) {
            this.root.clearChildren();
            return;
        }
        this.root.setChildren(collapsed ? List.of(this.collapsedHeader) : this.expandedChildren);
    }

    private UiFlow buildProductHeader(ProductContextWidgetData.Snapshot data, int width) {
        var product = data.product().orElseThrow();
        var header = UiFlow.horizontal(UiSizing.fill(100), UiSizing.fixed(16))
            .verticalAlignment(UiAlign.Vertical.CENTER)
            .gap(4);
        header.child(WidgetChrome.collapseToggle("Product Context", () -> this.onToggleCollapse.run()));
        var stack = product.itemStack();
        stack.ifPresent(item -> header.child(new UiItem(item, 16)));
        var text = UiStyles.productName(product.displayName(), false);
        int nameWidth = Math.max(1, width - (WidgetChrome.COLLAPSE_TOGGLE_WIDTH + 4) - (stack.isPresent() ? 20 : 0));
        var name = label(text).maxWidth(nameWidth);
        name.tooltip(WidgetTooltips.wrapped(List.of(text)));
        header.child(name);
        return header;
    }

    private UiFlow buildCollapsedHeader(
        ProductContextWidgetData.Snapshot data,
        Component spreadPerItem,
        int width
    ) {
        var product = data.product().orElseThrow();
        var header = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
            .verticalAlignment(UiAlign.Vertical.CENTER)
            .gap(WidgetChrome.COLLAPSE_TOGGLE_GAP);
        header.child(WidgetChrome.expandToggle("Product Context", () -> this.onToggleCollapse.run()));
        var text = UiStyles.productName(product.displayName(), false);
        int spreadReserve = data.perItem().isPresent() ? textWidth(spreadPerItem) + 8 : 0;
        int nameWidth = Math.max(16, width - WidgetChrome.COLLAPSE_TOGGLE_RESERVATION - spreadReserve);
        header.child(label(text).maxWidth(nameWidth));
        if (data.perItem().isPresent()) {
            header.child(BazaarUi.spacer());
            header.child(label(spreadPerItem));
        }
        return header;
    }

    private static List<Metric> metrics(ProductContextWidgetData.Snapshot data, ProductContextWidgetConfig config) {
        var metrics = new ArrayList<Metric>();
        metrics.add(new Metric("Price",
            price(data.prices().highestBuyOrderPrice(), UiTokens.colors().buyOrder()),
            price(data.prices().lowestSellOfferPrice(), UiTokens.colors().sellOffer())));
        if (config.mode == ProductContextWidgetConfig.Mode.Detailed && config.showBookTotals) {
            metrics.add(new Metric("Orders", activity(data, config, BazaarData.SideActivity::orders, true),
                activity(data, config, BazaarData.SideActivity::orders, false)));
            metrics.add(new Metric("Listed", activity(data, config, BazaarData.SideActivity::listedItems, true),
                activity(data, config, BazaarData.SideActivity::listedItems, false)));
        }
        if (config.mode == ProductContextWidgetConfig.Mode.Detailed && config.showWeeklyActivity) {
            metrics.add(new Metric("7d avg/h",
                activity(data, config, BazaarData.SideActivity::weeklyAverageHourlyMovement, true),
                activity(data, config, BazaarData.SideActivity::weeklyAverageHourlyMovement, false)));
        }
        return metrics;
    }

    private static UiFlow tableRow(
        Component metricTitle,
        Component buyValue,
        Component sellValue,
        int labelWidth,
        int buyWidth,
        int sellWidth
    ) {
        var row = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
            .verticalAlignment(UiAlign.Vertical.CENTER)
            .gap(TABLE_COL_GAP);
        var titleCell = UiFlow.horizontal(UiSizing.fixed(labelWidth), UiSizing.content());
        titleCell.child(label(metricTitle));

        var buyCell = UiFlow.horizontal(UiSizing.fixed(buyWidth), UiSizing.content());
        buyCell.child(BazaarUi.spacer());
        buyCell.child(label(buyValue));

        var sellCell = UiFlow.horizontal(UiSizing.fixed(sellWidth), UiSizing.content());
        sellCell.child(BazaarUi.spacer());
        sellCell.child(label(sellValue));

        row.child(titleCell).child(buyCell).child(sellCell);
        return row;
    }

    private static UiFlow pairedRow(
        Component firstTitle,
        Component first,
        Component secondTitle,
        Component second,
        int width
    ) {
        int half = (width - COLUMN_GAP) / 2;
        return pairedRow(firstTitle, first, half, secondTitle, second, width - COLUMN_GAP - half, width);
    }

    private static UiFlow pairedRow(
        Component firstTitle,
        Component first,
        int firstMin,
        Component secondTitle,
        Component second,
        int secondMin,
        int width
    ) {
        var row = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content()).gap(COLUMN_GAP);
        int available = Math.max(2, width - COLUMN_GAP);
        int slack = Math.max(0, available - firstMin - secondMin);
        int leftW = Math.min(available - 1, firstMin + slack / 2);
        int rightW = Math.max(1, available - leftW);
        var left = valueLine(firstTitle, first);
        left.horizontalSizing(UiSizing.fixed(leftW));
        var right = valueLine(secondTitle, second);
        right.horizontalSizing(UiSizing.fixed(rightW));
        row.child(left);
        row.child(right);
        return row;
    }

    private static UiFlow valueLine(Component title, Component text) {
        var row = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content()).gap(8);
        row.child(label(title));
        row.child(BazaarUi.spacer());
        row.child(label(text));
        return row;
    }

    private static Component activity(
        ProductContextWidgetData.Snapshot data,
        ProductContextWidgetConfig config,
        ToDoubleFunction<BazaarData.SideActivity> value,
        boolean buy
    ) {
        return data.activity().map(activity -> value.applyAsDouble(buy ? activity.buyOrders() : activity.sellOffers()))
            .<Component>map(number -> Component.literal(aggregate(number, config, 0)).withStyle(UiStyles.quantity()))
            .orElseGet(ProductContextWidgetView::unavailable);
    }

    private static Component price(Optional<Double> value, int sideColor) {
        return value
            .<Component>map(
                number -> Component.literal(Utils.formatDecimal(number, 1, true))
                    .withStyle(UiStyles.color(sideColor)))
            .orElseGet(ProductContextWidgetView::unavailable);
    }

    private static Component signed(Optional<Double> value, boolean aggregate, ProductContextWidgetConfig config) {
        return value.<Component>map(number -> Component.literal((number > 0 ? "+" : "")
            + (aggregate ? aggregate(number, config, 1) : Utils.formatDecimal(number, 1, true)))
            .withStyle(UiStyles.money())).orElseGet(ProductContextWidgetView::unavailable);
    }

    private static String aggregate(double value, ProductContextWidgetConfig config, int decimals) {
        return config.numberFormat == ProductContextWidgetConfig.NumberFormat.Short
            ? Utils.formatCompact(value) : Utils.formatDecimal(value, decimals, true);
    }

    private static Component unavailable() {
        return Component.literal("N/A").withStyle(UiStyles.muted());
    }

    private static UiLabel label(Component text) {
        return new UiLabel(text, UiTokens.colors().textPrimary());
    }

    private static int lineWidth(Component title, Component value) {
        return textWidth(title) + textWidth(value) + 16;
    }

    private static int textWidth(Component text) {
        return Minecraft.getInstance().font.width(text);
    }

    private static int textWidth(String text) {
        return Minecraft.getInstance().font.width(text);
    }

    private record Metric(String title, Component buy, Component sell) {}
}
