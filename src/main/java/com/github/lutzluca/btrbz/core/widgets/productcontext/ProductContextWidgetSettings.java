package com.github.lutzluca.btrbz.core.widgets.productcontext;

import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetConfigBinding;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetSettingsPanel;

public final class ProductContextWidgetSettings {
    private ProductContextWidgetSettings() {}

    public static UiNode create(WidgetConfigBinding<ProductContextWidgetConfig> binding) {
        var panel = WidgetSettingsPanel.panel();
        var detailedOptions = WidgetSettingsPanel.panel();

        WidgetSettingsPanel.enumeration(panel, "Display", binding, c -> c.mode, (c, v) -> c.mode = v,
            "Compact shows buy and sell prices and their difference. Detailed adds market totals and activity. "
                + "The difference is the lowest sell offer minus the highest buy order, before fees.",
            () -> populateDetailed(detailedOptions, binding));

        WidgetSettingsPanel.integer(panel, "Widget width", binding, c -> c.contentWidth,
            (c, v) -> c.contentWidth = v, 180, 420,
            "Set the preferred width. The widget may grow wider to fit prices, labels and numbers. "
                + "Product names stay on one line.");

        WidgetSettingsPanel.enumeration(panel, "Large numbers", binding, c -> c.numberFormat,
            (c, v) -> c.numberFormat = v,
            "Short uses k, M and B for totals and activity. Full writes the numbers out with separators. "
                + "Prices and the per-item difference always show one decimal. This changes display only.");

        WidgetSettingsPanel.bool(panel, "Inventory difference", binding, c -> c.showInventoryTotal,
            (c, v) -> c.showInventoryTotal = v,
            "Multiply your sellable inventory count by the per-item price difference, before fees. "
                + "Shown when the count is known and above zero. Ignores prices at other levels.");

        populateDetailed(detailedOptions, binding);
        panel.child(detailedOptions);
        return panel;
    }

    private static void populateDetailed(
        UiFlow detailedOptions,
        WidgetConfigBinding<ProductContextWidgetConfig> binding
    ) {
        detailedOptions.clearChildren();
        boolean detailed = binding.current().mode == ProductContextWidgetConfig.Mode.Detailed;
        detailedOptions.visible(detailed);
        if (!detailed) {
            return;
        }

        WidgetSettingsPanel.bool(detailedOptions, "Whole-side totals", binding, c -> c.showBookTotals,
            (c, v) -> c.showBookTotals = v,
            "Show all active orders and listed items on each side of the market, "
                + "including prices outside the visible rows.");

        WidgetSettingsPanel.bool(detailedOptions, "Weekly activity", binding, c -> c.showWeeklyActivity,
            (c, v) -> c.showWeeklyActivity = v,
            "Estimate hourly activity by dividing Hypixel's weekly movement by 168. Weekly movement includes "
                + "seven days of trades plus current orders. This does not measure trades in the last hour.");
    }
}
