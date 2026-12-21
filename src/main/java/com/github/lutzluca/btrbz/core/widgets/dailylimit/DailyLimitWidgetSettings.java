package com.github.lutzluca.btrbz.core.widgets.dailylimit;

import com.github.lutzluca.btrbz.core.ui.kit.UiLabel;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiTextBox;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetConfigBinding;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetSettingsPanel;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetTooltips;
import com.github.lutzluca.btrbz.utils.Utils;
import java.math.RoundingMode;
import java.util.OptionalLong;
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

        var limit = new UiTextBox("15,000,000,000 or 15b")
            .maxLength(24)
            .insertionFilter(DailyLimitWidgetSettings::isAllowedInput)
            .value(formatLimit(binding.current().dailyLimit));
        Runnable normalize = () -> {
            limit.invalid(false);
            limit.value(formatLimit(binding.current().dailyLimit));
        };
        limit.onChanged(text -> {
            if (text.isBlank()) {
                limit.invalid(false);
                return;
            }
            var parsed = parseLimit(text);
            if (parsed.isPresent()) {
                limit.invalid(false);
                binding.mutate(config -> config.dailyLimit = parsed.getAsLong());
            } else {
                limit.invalid(true);
            }
        });
        limit.onBlur(normalize);
        limit.onSubmit(normalize);
        limit.tooltip(WidgetTooltips.wrapped(
            "Your personal Bazaar coin limit. Supports commas and k/m/b shorthand (e.g. 15b). "
                + "The used value is estimated from transactions observed by the mod."));

        panel.child(limit);

        return panel;
    }

    static OptionalLong parseLimit(String text) {
        if (text == null) {
            return OptionalLong.empty();
        }
        String token = text.trim();
        if (token.isEmpty()) {
            return OptionalLong.empty();
        }
        char last = token.charAt(token.length() - 1);
        int exponent = switch (last) {
            case 'k', 'K' -> 3;
            case 'm', 'M' -> 6;
            case 'b', 'B' -> 9;
            default -> 0;
        };
        String number = exponent == 0 ? token : token.substring(0, token.length() - 1).trim();
        if (number.isEmpty()) {
            return OptionalLong.empty();
        }
        var parsed = Utils.parseUsFormattedNumber(number);
        if (parsed.isFailure()) {
            return OptionalLong.empty();
        }
        try {
            long value = parsed.get().movePointRight(exponent).setScale(0, RoundingMode.DOWN).longValueExact();
            return value > 0 ? OptionalLong.of(value) : OptionalLong.empty();
        } catch (ArithmeticException _) {
            return OptionalLong.empty();
        }
    }

    static String formatLimit(double value) {
        return Utils.formatDecimal(Math.max(1L, Math.round(value)), 0, true);
    }

    private static boolean isAllowedInput(String text) {
        for (int index = 0; index < text.length(); index++) {
            char ch = text.charAt(index);
            boolean allowed = (ch >= '0' && ch <= '9')
                || ch == ','
                || ch == '.'
                || ch == 'k'
                || ch == 'K'
                || ch == 'm'
                || ch == 'M'
                || ch == 'b'
                || ch == 'B';
            if (!allowed) {
                return false;
            }
        }
        return true;
    }
}
