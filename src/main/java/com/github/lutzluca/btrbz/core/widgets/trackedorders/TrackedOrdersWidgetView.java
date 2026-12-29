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
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetChrome;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetLayoutTokens;
import com.github.lutzluca.btrbz.data.OrderModels.TrackedOrderId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

public final class TrackedOrdersWidgetView implements
    WidgetView<BazaarWidgetViewData.OrdersData, TrackedOrdersWidgetConfig, Action>,
    ScrollOffsetView {
    private static final int ROW_GAP = 1;

    private final UiFlow root = UiFlow.vertical(UiSizing.fixed(1), UiSizing.content());
    private final UiFlow expandedHeader = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
        .verticalAlignment(UiAlign.Vertical.CENTER)
        .gap(WidgetChrome.COLLAPSE_TOGGLE_GAP);
    private final UiLabel expandedTitle = new UiLabel(
        Component.literal("Tracked Orders").withStyle(UiStyles.heading()),
        UiTokens.colors().textPrimary());
    private final UiLabel status = new UiLabel(Component.empty(), UiTokens.colors().textMuted());

    private final UiFlow collapsedHeader = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
        .verticalAlignment(UiAlign.Vertical.CENTER)
        .gap(WidgetChrome.COLLAPSE_TOGGLE_GAP);
    private final UiLabel collapsedTitle = new UiLabel(
        Component.literal("Tracked Orders").withStyle(UiStyles.heading()),
        UiTokens.colors().textPrimary());
    private final UiLabel collapsedStatus = new UiLabel(Component.empty(), UiTokens.colors().textMuted());
    private final UiLabel overflowCue = new UiLabel(Component.empty(), UiTokens.colors().textMuted());

    private final UiKeyedList<TrackedOrderId, BazaarWidgetViewData.Order, BazaarTrackedOrderRowComponent> list;
    private boolean hasOverflow;
    private Runnable onToggleCollapse = () -> {};

    TrackedOrdersWidgetView() {
        this.list = new UiKeyedList<>(
            BazaarTrackedOrderRowComponent.STANDARD_HEIGHT, ROW_GAP, true);
        this.root.gap(WidgetLayoutTokens.SECTION_GAP);

        this.expandedHeader.child(WidgetChrome.collapseToggle("Tracked Orders", () -> this.onToggleCollapse.run()));
        this.expandedHeader.child(this.expandedTitle);
        this.expandedHeader.child(BazaarUi.spacer());
        this.expandedHeader.child(this.status);

        this.collapsedHeader.child(WidgetChrome.expandToggle("Tracked Orders", () -> this.onToggleCollapse.run()));
        this.collapsedHeader.child(this.collapsedTitle);
        this.collapsedHeader.child(BazaarUi.spacer());
        this.collapsedHeader.child(this.collapsedStatus);

        this.root.setChildren(List.of(this.expandedHeader, this.list));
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
        int visibleCount = Math.min(sorted.size(), Math.max(1, config.visibleRows));
        int viewportHeight = listHeight(rowHeight, visibleCount);
        int totalHeight = listHeight(rowHeight, sorted.size());
        boolean reserveScrollbarSpace = totalHeight > viewportHeight;
        boolean manual = config.sort == TrackedOrdersWidgetConfig.TrackedSort.Manual;

        var titleComponent = headerTitleComponent("Tracked Orders", sorted.size());
        var statusComponent = headerStatusComponent(data);
        int statusWidth = statusComponent.getString().isEmpty()
            ? 0
            : Minecraft.getInstance().font.width(statusComponent) + 6;
        int maxTitleWidth = Math.max(
            16,
            config.contentWidth - WidgetChrome.COLLAPSE_TOGGLE_RESERVATION - statusWidth);

        this.root.horizontalSizing(UiSizing.fixed(config.contentWidth));
        this.expandedTitle.text(titleComponent).maxWidth(maxTitleWidth);
        this.collapsedTitle.text(titleComponent).maxWidth(maxTitleWidth);
        this.status.text(statusComponent);
        this.collapsedStatus.text(statusComponent);

        int hiddenCount = Math.max(0, sorted.size() - visibleCount);
        this.hasOverflow = hiddenCount > 0;
        if (this.hasOverflow) {
            this.overflowCue.text(Component.literal("+" + hiddenCount + " more (scroll)")
                .withStyle(UiStyles.muted()));
            this.overflowCue.maxWidth(config.contentWidth);
        }

        this.list.reorderable(manual, manual
            ? (key, index) -> actions.accept(new Action.Reorder(key, index))
            : null);
        this.list.reconcile(
            sorted,
            BazaarWidgetViewData.Order::id,
            (order, _) -> new BazaarTrackedOrderRowComponent(
                this.list, order, config, tooltipFor(order), true, reserveScrollbarSpace),
            (row, order, _) -> row.update(
                order, config, tooltipFor(order), true, reserveScrollbarSpace),
            viewportHeight,
            true);
    }

    @Override
    public void updateCollapsed(boolean collapsed, Runnable onToggleCollapse) {
        this.onToggleCollapse = onToggleCollapse;
        if (collapsed) {
            this.root.setChildren(List.of(this.collapsedHeader));
        } else if (this.hasOverflow) {
            this.root.setChildren(List.of(this.expandedHeader, this.list, this.overflowCue));
        } else {
            this.root.setChildren(List.of(this.expandedHeader, this.list));
        }
    }

    private static List<Component> tooltipFor(BazaarWidgetViewData.Order order) {
        return OrderTooltipFormatter.format(
            order.tooltip(),
            UiStyles.productName(order.nativeName(), false),
            order.side());
    }

    private static int listHeight(int rowHeight, int rows) {
        int safeRows = Math.max(0, rows);
        return Math.max(1, Math.max(1, rowHeight) * safeRows + ROW_GAP * Math.max(0, safeRows - 1));
    }

    public static Component headerTitleComponent(String title, int activeOrderCount) {
        return Component.literal(title).withStyle(UiStyles.heading())
            .append(Component.literal(" (" + activeOrderCount + ")").withStyle(UiStyles.muted()));
    }

    public static Component headerStatusComponent(BazaarWidgetViewData.OrdersData data) {
        if (data.filledOrderCount() <= 0) {
            return Component.empty();
        }
        return Component.literal(data.filledOrderCount() + " filled")
            .withStyle(UiStyles.color(UiStyles.palette().filled()));
    }

    static String headerStatus(BazaarWidgetViewData.OrdersData data, int activeOrderCount) {
        String title = headerTitleComponent("Tracked Orders", activeOrderCount).getString();
        String filled = headerStatusComponent(data).getString();
        return filled.isEmpty() ? title : title + " " + filled;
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
