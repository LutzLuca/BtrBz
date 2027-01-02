package com.github.lutzluca.btrbz.core.widgets.trackedorders;

import com.github.lutzluca.btrbz.core.trackedorders.TrackedOrderManager;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.widgets.WidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.WidgetId;
import com.github.lutzluca.btrbz.core.widgets.WidgetPreview;
import com.github.lutzluca.btrbz.core.widgets.cache.WidgetDataSource;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetConfigHandle;
import com.github.lutzluca.btrbz.core.widgets.data.BazaarWidgetViewData.OrdersData;
import com.github.lutzluca.btrbz.core.widgets.data.OrdersWidgetData;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetPreviewSessions;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetLayoutTokens;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetSettingsPanel;
import com.github.lutzluca.btrbz.data.OrderModels.TrackedOrderId;
import com.github.lutzluca.btrbz.screen.ScreenTracker.BazaarMenuType;
import java.util.function.Supplier;
import net.minecraft.resources.Identifier;

public final class TrackedOrdersWidgetDefinition {
    public static final WidgetId ID = WidgetId.of(Identifier.fromNamespaceAndPath("btrbz", "tracked_orders_list"));

    private TrackedOrdersWidgetDefinition() {}

    public static WidgetDefinition<OrdersData, TrackedOrdersWidgetConfig, Action> create(
        WidgetDataSource<OrdersData> provider,
        TrackedOrderManager trackedOrders,
        Supplier<TrackedOrdersWidgetConfig> configSupplier
    ) {
        var config = new WidgetConfigHandle<>(ID,
            configSupplier, TrackedOrdersWidgetConfig::new,
            value -> value.frame, TrackedOrdersWidgetConfig::resetPreferences);

        return WidgetDefinition.<OrdersData, TrackedOrdersWidgetConfig, Action>builder(ID, "Tracked Orders")
            .description("Shows tracked orders inside Bazaar screens with status, fill progress, and queue details. "
                + "The fill-progress bar is a snapshot and may not reflect the current live state.")
            .config(config)
            .supports(TrackedOrdersWidgetDefinition::supportsSession)
            .visibility((data, _, _) -> !data.orders().isEmpty())
            .data(provider)
            .cachePrepared()
            .preview(() -> new WidgetPreview<>(OrdersWidgetData.preview(),
                WidgetPreviewSessions.container(BazaarMenuType.Item), "default"))
            .viewFactory(TrackedOrdersWidgetView::new)
            .actionHandler((action, _) -> handleAction(trackedOrders, config, action))
            .settingsPanel(TrackedOrdersWidgetDefinition::settingsPanel)
            .minSize(WidgetLayoutTokens.panelWidth(180), 16)
            .collapsible()
            .build();
    }

    public static boolean supportsSession(WidgetSession session) {
        return session.showBazaarWidgets();
    }

    private static void handleAction(
        TrackedOrderManager trackedOrders,
        WidgetConfigHandle<TrackedOrdersWidgetConfig> config,
        Action action
    ) {
        if (config.current().sort != TrackedOrdersWidgetConfig.TrackedSort.Manual) {
            return;
        }
        switch (action) {
            case Action.Reorder reorder -> {
                if (trackedOrders.currentOrders().stream().noneMatch(order -> order.id().equals(reorder.id()))) {
                    return;
                }
                trackedOrders.reorder(reorder.id(), reorder.insertionIndex());
            }
        }
    }

    private static UiNode settingsPanel(WidgetConfigHandle<TrackedOrdersWidgetConfig> binding) {
        var panel = WidgetSettingsPanel.panel();
        WidgetSettingsPanel.integer(panel, "Widget width", binding, c -> c.contentWidth,
            (c, v) -> c.contentWidth = v, 180, 300,
            "Controls horizontal space without changing text or icon scale.");
        WidgetSettingsPanel.integer(panel, "Visible rows", binding, c -> c.visibleRows,
            (c, v) -> c.visibleRows = v, 1, 10,
            "Maximum rows shown before the order list scrolls.");
        WidgetSettingsPanel.enumeration(panel, "Density", binding, c -> c.layout, (c, v) -> c.layout = v,
            "Standard shows the product, amount, price and market position. Compact uses smaller icons "
                + "and one line per order.");
        WidgetSettingsPanel.bool(panel, "Abbreviate Enchanted", binding, c -> c.abbreviateEnchanted,
            (c, v) -> c.abbreviateEnchanted = v,
            "Shortens Enchanted to Ench. Long names also fall back automatically when space is tight.");
        WidgetSettingsPanel.enumeration(panel, "Sort order", binding, c -> c.sort, (c, v) -> c.sort = v,
            "Manual supports drag reordering. Newest and Status arrange orders automatically.");
        return panel;
    }

    public sealed interface Action permits Action.Reorder {
        record Reorder(TrackedOrderId id, int insertionIndex) implements Action {}
    }
}
