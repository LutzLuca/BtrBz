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
import net.minecraft.network.chat.Style;
import org.jetbrains.annotations.Nullable;

final class ProductContextWidgetView
    implements WidgetView<ProductContextWidgetData.Snapshot, ProductContextWidgetConfig, Void> {
    private static final int COLUMN_GAP = 18;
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
        var difference = signed(data.perItem(), false, config);
        int quantity = data.quantity().orElse(0);
        boolean showInventory = config.showInventoryTotal && quantity > 0;
        String inventoryLabel = Utils.formatDecimal(quantity, 0, true) + " items";
        var inventory = signed(data.total(), true, config);
        var differenceLabel = Component.literal("Difference").withStyle(UiStyles.primary());
        var inventoryTitle = Component.literal(inventoryLabel).withStyle(UiStyles.label());
        int resultWidth = lineWidth(differenceLabel, difference);
        if (showInventory) {
            resultWidth = Math.max(resultWidth, lineWidth(inventoryTitle, inventory));
        }

        int parallelWidth = 0;
        for (var metric : metrics) {
            String buyTitle = metric.quote() ? "Buy order" : metric.title();
            String sellTitle = metric.quote() ? "Sell offer" : metric.title();
            parallelWidth = Math.max(parallelWidth,
                Math.max(textWidth(buyTitle) + textWidth(metric.buy()), textWidth(sellTitle) + textWidth(metric.sell()))
                    + 16);
        }

        int width = Math.max(Math.max(180, config.contentWidth), parallelWidth * 2 + COLUMN_GAP);
        width = Math.max(width, showInventory ? resultWidth * 2 + COLUMN_GAP : resultWidth);
        this.root.horizontalSizing(UiSizing.fixed(width));

        var children = new ArrayList<UiNode>();
        children.add(this.buildProductHeader(data, width));

        boolean noMarket = data.prices().highestBuyOrderPrice().isEmpty()
            && data.prices().lowestSellOfferPrice().isEmpty()
            && data.activity().isEmpty();
        if (noMarket) {
            children.add(label(Component.literal("Market unavailable").withStyle(UiStyles.muted())));
        } else {
            for (var metric : metrics) {
                var buyTitle = Component.literal(metric.quote() ? "Buy order" : metric.title())
                    .withStyle(metric.quote() ? UiStyles.color(UiTokens.colors().buyOrder()) : UiStyles.label());
                var sellTitle = Component.literal(metric.quote() ? "Sell offer" : metric.title())
                    .withStyle(metric.quote() ? UiStyles.color(UiTokens.colors().sellOffer()) : UiStyles.label());
                children.add(pairedRow(buyTitle, metric.buy(), sellTitle, metric.sell(), width));
            }
        }

        var divider = new UiDivider();
        divider.margins(UiInsets.both(0, 2));
        children.add(divider);

        if (showInventory) {
            children.add(pairedRow(differenceLabel, difference, inventoryTitle, inventory, width));
        } else {
            children.add(valueLine(differenceLabel, difference));
        }

        this.expandedChildren = List.copyOf(children);
        this.collapsedHeader = buildCollapsedHeader(data, width);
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
        var name = label(fitText(text, nameWidth));
        name.tooltip(WidgetTooltips.wrapped(List.of(text)));
        header.child(name);
        return header;
    }

    private static UiFlow buildCollapsedHeader(ProductContextWidgetData.Snapshot data, int width) {
        var product = data.product().orElseThrow();
        var header = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
            .verticalAlignment(UiAlign.Vertical.CENTER)
            .gap(WidgetChrome.COLLAPSE_TOGGLE_GAP);
        header.child(WidgetChrome.expandIcon());
        var text = UiStyles.productName(product.displayName(), false);
        int nameWidth = Math.max(1, width - WidgetChrome.COLLAPSE_TOGGLE_RESERVATION);
        header.child(label(fitText(text, nameWidth)));
        return header;
    }

    private static Component fitText(Component text, int maxWidth) {
        var font = Minecraft.getInstance().font;
        if (font.width(text) <= maxWidth) {
            return text.copy();
        }
        var fitted = Component.empty();
        font.substrByWidth(text, Math.max(0, maxWidth - font.width("\u2026"))).visit((style, part) -> {
            fitted.append(Component.literal(part).withStyle(style));
            return Optional.empty();
        }, Style.EMPTY);
        fitted.append(Component.literal("\u2026").withStyle(UiStyles.label()));
        return fitted;
    }

    private static List<Metric> metrics(ProductContextWidgetData.Snapshot data, ProductContextWidgetConfig config) {
        var metrics = new ArrayList<Metric>();
        metrics.add(new Metric("Price", price(data.prices().highestBuyOrderPrice()),
            price(data.prices().lowestSellOfferPrice()), true));
        if (config.mode == ProductContextWidgetConfig.Mode.Detailed && config.showBookTotals) {
            metrics.add(new Metric("Orders", activity(data, config, BazaarData.SideActivity::orders, true),
                activity(data, config, BazaarData.SideActivity::orders, false), false));
            metrics.add(new Metric("Listed", activity(data, config, BazaarData.SideActivity::listedItems, true),
                activity(data, config, BazaarData.SideActivity::listedItems, false), false));
        }
        if (config.mode == ProductContextWidgetConfig.Mode.Detailed && config.showWeeklyActivity) {
            metrics.add(new Metric("7d avg/h",
                activity(data, config, BazaarData.SideActivity::weeklyAverageHourlyMovement, true),
                activity(data, config, BazaarData.SideActivity::weeklyAverageHourlyMovement, false), false));
        }
        return metrics;
    }

    private static UiFlow pairedRow(
        Component firstTitle,
        Component first,
        Component secondTitle,
        Component second,
        int width
    ) {
        var row = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content()).gap(COLUMN_GAP);
        int half = (width - COLUMN_GAP) / 2;
        var left = valueLine(firstTitle, first);
        left.horizontalSizing(UiSizing.fixed(half));
        var right = valueLine(secondTitle, second);
        right.horizontalSizing(UiSizing.fixed(width - COLUMN_GAP - half));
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

    private static Component price(Optional<Double> value) {
        return value
            .<Component>map(
                number -> Component.literal(Utils.formatDecimal(number, 1, true)).withStyle(UiStyles.money()))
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

    private record Metric(String title, Component buy, Component sell, boolean quote) {}
}
