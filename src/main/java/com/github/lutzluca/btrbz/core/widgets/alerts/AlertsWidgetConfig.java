package com.github.lutzluca.btrbz.core.widgets.alerts;

import com.github.lutzluca.btrbz.core.widgets.config.WidgetFrameConfig;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetPlacement;

public final class AlertsWidgetConfig {
    public WidgetFrameConfig frame = new WidgetFrameConfig(WidgetPlacement.topLeft(0.02, 0.075));
    public int contentWidth = 140;

    public static void resetPreferences(AlertsWidgetConfig current, AlertsWidgetConfig defaults) {
        current.contentWidth = defaults.contentWidth;
    }
}
