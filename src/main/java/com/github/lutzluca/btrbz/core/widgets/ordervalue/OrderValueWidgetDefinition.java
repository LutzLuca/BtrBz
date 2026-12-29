package com.github.lutzluca.btrbz.core.widgets.ordervalue;

import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.widgets.WidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.WidgetId;
import com.github.lutzluca.btrbz.core.widgets.WidgetPreview;
import com.github.lutzluca.btrbz.core.widgets.cache.MemoizedWidgetDataSource;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetConfigHandle;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetPreviewSessions;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetLayoutTokens;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetSettingsPanel;
import com.github.lutzluca.btrbz.screen.ScreenTracker.BazaarMenuType;
import java.util.function.Supplier;
import net.minecraft.resources.Identifier;

public final class OrderValueWidgetDefinition {
    public static final WidgetId ID = WidgetId.of(Identifier.fromNamespaceAndPath("btrbz", "order_value"));

    private OrderValueWidgetDefinition() {}

    public static WidgetDefinition<OrderValueWidgetData.Snapshot, OrderValueWidgetConfig, Void> create(
        OrderValueComponent component,
        Supplier<OrderValueWidgetConfig> configSupplier
    ) {
        var config = new WidgetConfigHandle<>(ID,
            configSupplier, OrderValueWidgetConfig::new,
            value -> value.frame, OrderValueWidgetConfig::resetPreferences);
        var data = new MemoizedWidgetDataSource<>(new OrderValueWidgetData(component));

        return WidgetDefinition.<OrderValueWidgetData.Snapshot, OrderValueWidgetConfig, Void>builder(ID,
            "Bazaar Overview")
            .description("Estimate the value of your Bazaar orders, including locked coins, unclaimed items and coins, "
                + "and pending sell offers. Items use the order's displayed unit price. Claimable coins use the "
                + "amount shown in the menu. Compact claim amounts are approximate. "
                + "Expired orders count only their unclaimed fills.")
            .config(config)
            .supports(OrderValueWidgetDefinition::supportsSession)
            .visibility((snapshot, _, _) -> snapshot.hasOrders())
            .data(data)
            .cachePrepared()
            .preview(() -> new WidgetPreview<>(OrderValueWidgetData.preview(),
                WidgetPreviewSessions.container(BazaarMenuType.Orders), "default"))
            .viewFactory(OrderValueWidgetView::new)
            .settingsPanel(OrderValueWidgetDefinition::settingsPanel)
            .minSize(WidgetLayoutTokens.panelWidth(90), 32)
            .collapsible()
            .build();
    }

    public static boolean supportsSession(WidgetSession session) {
        return session.inBazaarMenu(BazaarMenuType.Orders);
    }

    private static UiNode settingsPanel(WidgetConfigHandle<OrderValueWidgetConfig> binding) {
        var panel = WidgetSettingsPanel.panel();
        WidgetSettingsPanel.integer(panel, "Widget width", binding, c -> c.contentWidth,
            (c, v) -> c.contentWidth = v, 170, 280,
            "Controls horizontal space without changing text scale.");
        WidgetSettingsPanel.enumeration(panel, "Display", binding, c -> c.display, (c, v) -> c.display = v,
            "Detailed shows each non-zero value category. Summary shows only total worth.");
        return panel;
    }
}
