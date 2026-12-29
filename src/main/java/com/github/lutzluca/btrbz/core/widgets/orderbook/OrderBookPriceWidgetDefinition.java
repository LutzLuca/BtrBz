package com.github.lutzluca.btrbz.core.widgets.orderbook;

import com.github.lutzluca.btrbz.core.orderbook.OrderBookHintConfig;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.widgets.WidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.WidgetId;
import com.github.lutzluca.btrbz.core.widgets.WidgetPreview;
import com.github.lutzluca.btrbz.core.widgets.cache.WidgetDataSource;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetConfigHandle;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetPreviewSessions;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetLayoutTokens;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetSettingsPanel;
import java.util.function.Supplier;
import net.minecraft.resources.Identifier;

public final class OrderBookPriceWidgetDefinition {
    public static final WidgetId ID = WidgetId.of(Identifier.fromNamespaceAndPath("btrbz", "order_book_price"));

    private OrderBookPriceWidgetDefinition() {}

    public static WidgetDefinition<OrderBookWidgetData.Snapshot, OrderBookPriceWidgetConfig, OrderBookAction> create(
        WidgetDataSource<OrderBookWidgetData.Snapshot> provider,
        OrderBookPriceComponent embeddedWorkflow,
        Supplier<OrderBookPriceWidgetConfig> configSupplier,
        Supplier<OrderBookHintConfig> hintConfig
    ) {
        var config = new WidgetConfigHandle<>(ID,
            configSupplier, OrderBookPriceWidgetConfig::new,
            value -> value.frame, OrderBookPriceWidgetConfig::resetPreferences);

        return WidgetDefinition.<OrderBookWidgetData.Snapshot, OrderBookPriceWidgetConfig, OrderBookAction>builder(ID,
            "Order Book Price")
            .description("Shows the current order book while entering a price and lets you select a price.")
            .config(config)
            .supports(OrderBookPriceWidgetDefinition::supportsSession)
            .data(provider)
            .cachePrepared()
            .preview(() -> {
                var data = OrderBookWidgetData.preview();
                return new WidgetPreview<>(data, WidgetPreviewSessions.sign(data), "default");
            })
            .viewFactory(() -> new EmbeddedOrderBookWidgetView(hintConfig))
            .actionHandler((action, current) -> {
                if (!current.inSign()) {
                    return;
                }
                switch (action) {
                    case OrderBookAction.SelectPrice select ->
                        embeddedWorkflow.selectPrice(select.price(), select.copyOnly());
                }
            })
            .settingsPanel(OrderBookPriceWidgetDefinition::settingsPanel)
            .minSize(WidgetLayoutTokens.panelWidth(118), 48)
            .collapsible()
            .build();
    }

    public static boolean supportsSession(WidgetSession session) {
        return session.inSign() && session.product().isPresent() && session.side().isPresent();
    }

    private static UiNode settingsPanel(WidgetConfigHandle<OrderBookPriceWidgetConfig> binding) {
        var panel = WidgetSettingsPanel.panel();
        WidgetSettingsPanel.integer(panel, "Widget width", binding, c -> c.contentWidth,
            (c, v) -> c.contentWidth = v, 140, 440,
            "Controls the total preferred width of the order book widget.");
        WidgetSettingsPanel.integer(panel, "Levels per side", binding, c -> c.visibleRows,
            (c, v) -> c.visibleRows = v, 1, 10,
            "Number of selectable price levels visible for each displayed side.");
        WidgetSettingsPanel.bool(panel, "Show order count", binding, c -> c.showOrderCount,
            (c, v) -> c.showOrderCount = v,
            "Adds the number of Bazaar orders contributing to each price level.");
        WidgetSettingsPanel.enumeration(panel, "Sides", binding, c -> c.sideDisplay,
            (c, v) -> c.sideDisplay = v,
            "Relevant follows the current buy or sell workflow. Both keeps both sides visible.");
        return panel;
    }
}
