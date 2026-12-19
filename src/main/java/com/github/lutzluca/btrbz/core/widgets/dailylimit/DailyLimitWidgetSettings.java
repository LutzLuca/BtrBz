package com.github.lutzluca.btrbz.core.widgets.dailylimit;

import com.github.lutzluca.btrbz.core.ui.kit.UiLabel;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiTextBox;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetConfigBinding;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetSettingsPanel;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetTooltips;
import net.minecraft.network.chat.Component;

public final class DailyLimitWidgetSettings {
    private DailyLimitWidgetSettings() {}

    public static UiNode create(WidgetConfigBinding<DailyLimitWidgetConfig> binding) {
        var panel = WidgetSettingsPanel.panel();

        WidgetSettingsPanel.enumeration(panel, "Number format", binding, c -> c.numberStyle,
            (c, v) -> c.numberStyle = v,
            "Compact abbreviates large values. Exact keeps the full comma-separated coin amounts.");

        WidgetSettingsPanel.bool(panel, "Show progress bar", binding, c -> c.showProgressBar,
            (c, v) -> c.showProgressBar = v,
            "Draws a bar below the coin amounts that fills as you approach your daily limit.");

        panel.child(new UiLabel(Component.literal("Daily coin limit"), UiTokens.colors().textSecondary()));

        var limit = new UiTextBox("15000000000")
            .maxLength(18)
            .insertionFilter(DailyLimitWidgetSettings::isDigitsOnly)
            .value(Long.toString(Math.round(binding.current().dailyLimit)))
            .onChanged(text -> {
                if (text.isBlank()) {
                    return;
                }
                try {
                    long parsed = Long.parseLong(text);
                    if (parsed > 0) {
                        binding.mutate(config -> config.dailyLimit = parsed);
                    }
                } catch (NumberFormatException _) {
                }
            });
        limit.tooltip(WidgetTooltips.wrapped(
            "Your personal Bazaar coin limit. The used value is estimated from transactions observed by the mod."));

        panel.child(limit);

        return panel;
    }

    private static boolean isDigitsOnly(String text) {
        for (int index = 0; index < text.length(); index++) {
            char ch = text.charAt(index);
            if (ch < '0' || ch > '9') {
                return false;
            }
        }
        return true;
    }
}
