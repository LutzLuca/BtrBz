package com.github.lutzluca.btrbz.core.widgets.ordervalue;

import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetConfigBinding;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetSettingsPanel;

public final class OrderValueWidgetSettings {
    private OrderValueWidgetSettings() {}

    public static UiNode create(WidgetConfigBinding<OrderValueWidgetConfig> binding) {
        var panel = WidgetSettingsPanel.panel();

        WidgetSettingsPanel.integer(panel, "Widget width", binding, c -> c.contentWidth,
            (c, v) -> c.contentWidth = v, 170, 280,
            "Controls horizontal space without changing text scale.");

        WidgetSettingsPanel.enumeration(panel, "Display", binding, c -> c.display, (c, v) -> c.display = v,
            "Detailed shows each non-zero value category. Summary shows only total worth.");

        return panel;
    }
}
