package com.github.lutzluca.btrbz.core.widgets.dailylimit;

import com.github.lutzluca.btrbz.core.widgets.config.WidgetFrameConfig;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetPlacement;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetDisplayOptions.NumberStyle;

public final class DailyLimitWidgetConfig {
    public WidgetFrameConfig frame = new WidgetFrameConfig(WidgetPlacement.topLeft(0.468, 0.075));
    public NumberStyle numberStyle = NumberStyle.Compact;
    public boolean showProgressBar = false;

    public DailyLimitWidgetConfig() {
        this.frame.enabled = true;
    }

    public static void resetPreferences(DailyLimitWidgetConfig current, DailyLimitWidgetConfig defaults) {
        current.numberStyle = defaults.numberStyle;
        current.showProgressBar = defaults.showProgressBar;
    }
}
