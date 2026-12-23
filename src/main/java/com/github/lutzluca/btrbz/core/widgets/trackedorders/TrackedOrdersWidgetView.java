package com.github.lutzluca.btrbz.core.widgets.trackedorders;

import com.github.lutzluca.btrbz.core.orderdisplay.OrderTooltipFormatter;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.kit.UiAlign;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiKeyedList;
import com.github.lutzluca.btrbz.core.ui.kit.UiLabel;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.ScrollOffsetView;
import com.github.lutzluca.btrbz.core.widgets.WidgetView;
import com.github.lutzluca.btrbz.core.widgets.data.BazaarWidgetViewData;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import com.github.lutzluca.btrbz.core.widgets.trackedorders.TrackedOrdersWidgetDefinition.Action;
import com.github.lutzluca.btrbz.core.widgets.ui.BazaarUi;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetLayoutTokens;
import com.github.lutzluca.btrbz.data.OrderModels.TrackedOrderId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;

public final class TrackedOrdersWidgetView implements
    WidgetView<BazaarWidgetViewData.OrdersData, TrackedOrdersWidgetConfig, Action>,
    ScrollOffsetView {
    private final UiFlow root = UiFlow.vertical(UiSizing.fixed(1), UiSizing.content());
    private final UiLabel status = new UiLabel(Component.empty(), UiTokens.colors().textMuted());
    private final UiKeyedList<TrackedOrderId, BazaarWidgetViewData.Order, BazaarTrackedOrderRowComponent> list;

    TrackedOrdersWidgetView() {
        this.list = new UiKeyedList<>(
            BazaarTrackedOrderRowComponent.STANDARD_HEIGHT, WidgetLayoutTokens.LIST_GAP, true);
        this.root.gap(WidgetLayoutTokens.SECTION_GAP);

        var header = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
            .verticalAlignment(UiAlign.Vertical.CENTER);

        header.child(new UiLabel(
            Component.literal("Tracked Orders").withStyle(UiStyles.heading()),
            UiTokens.colors().textPrimary()));
        header.child(BazaarUi.spacer());
        header.child(this.status);

        this.root.child(header);
        this.root.child(this.list);
    }

    @Override
    public UiNode root() {
        return this.root;
    }

    @Override
    public double scrollOffset() {
        return this.list.scrollOffset();
    }

    @Override
    public void scrollOffset(double offset) {
        this.list.restoreScrollOffset(offset);
    }

    @Override
    public void update(
        BazaarWidgetViewData.OrdersData data,
        TrackedOrdersWidgetConfig config,
        WidgetSession session,
        Consumer<Action> actions
    ) {
        var sorted = sortedOrders(data.orders(), config.sort);
        int rowHeight = config.layout == TrackedOrdersWidgetConfig.TrackedLayout.Compact
            ? BazaarTrackedOrderRowComponent.COMPACT_HEIGHT
            : BazaarTrackedOrderRowComponent.STANDARD_HEIGHT;
        int viewportHeight = WidgetLayoutTokens.configuredListViewportHeight(
            rowHeight, sorted.size(), config.visibleRows, true);
        boolean reserveScrollbarSpace = WidgetLayoutTokens.requiresScrollbar(
            rowHeight, sorted.size(), viewportHeight);
        boolean manual = config.sort == TrackedOrdersWidgetConfig.TrackedSort.Manual;

        this.root.horizontalSizing(UiSizing.fixed(config.contentWidth));
        this.status.text(Component.literal(headerStatus(data, sorted.size())));

        this.list.reorderable(manual, manual
            ? (key, index) -> actions.accept(new Action.Reorder(key, index))
            : null);
        this.list.reconcile(
            sorted,
            BazaarWidgetViewData.Order::id,
            (order, _) -> new BazaarTrackedOrderRowComponent(
                this.list, order, config, OrderTooltipFormatter.format(order.tooltip()), true, reserveScrollbarSpace),
            (row, order, _) -> row.update(
                order, config, OrderTooltipFormatter.format(order.tooltip()), true, reserveScrollbarSpace),
            viewportHeight,
            true);
    }

    static String headerStatus(BazaarWidgetViewData.OrdersData data, int activeOrderCount) {
        return activeOrderCount + " active, " + data.filledOrderCount() + " filled";
    }

    public static List<BazaarWidgetViewData.Order> sortedOrders(
        List<BazaarWidgetViewData.Order> orders,
        TrackedOrdersWidgetConfig.TrackedSort sort
    ) {
        var sorted = new ArrayList<>(orders);
        switch (sort) {
            case Newest ->
                sorted.sort(Comparator.comparingLong(BazaarWidgetViewData.Order::creationSequence).reversed());
            case Status -> sorted.sort(Comparator.comparing(order -> order.status().ordinal()));
            case Manual -> {
            }
        }
        return List.copyOf(sorted);
    }
}
