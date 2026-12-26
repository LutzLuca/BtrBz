package com.github.lutzluca.btrbz.core.widgets.presets;

import com.github.lutzluca.btrbz.core.config.Config;
import com.github.lutzluca.btrbz.core.config.ProfileConfig;
import com.github.lutzluca.btrbz.core.config.ProfileConfig.Domain;
import com.github.lutzluca.btrbz.core.config.ProfileConfig.Scope;
import com.github.lutzluca.btrbz.core.ui.kit.UiDivider;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitButton;
import com.github.lutzluca.btrbz.core.ui.kit.UiLabel;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.kit.UiWrappedLabel;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetConfigHandle;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetSettingsPanel;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetTooltips;
import com.github.lutzluca.btrbz.utils.GameUtils;
import com.github.lutzluca.btrbz.utils.Utils;
import java.math.RoundingMode;
import java.util.OptionalInt;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;

public final class OrderPresetsWidgetSettings {
    private OrderPresetsWidgetSettings() {}

    public static UiNode create(
        WidgetConfigHandle<OrderPresetsWidgetConfig> binding,
        ProfileConfig liveProfileConfig,
        Consumer<Boolean> openPresetGroupsScreen
    ) {
        var profileConfig = binding.isIsolated() ? ProfileConfig.isolated(new Config()) : liveProfileConfig;
        var panel = WidgetSettingsPanel.panel();
        var colors = UiTokens.colors();

        WidgetSettingsPanel.integer(panel, "Widget width", binding, c -> c.contentWidth,
            (c, v) -> c.contentWidth = v, 40, 100,
            "Controls the width of the preset buttons without changing their scale.");

        WidgetSettingsPanel.integer(panel, "Visible presets", binding, c -> c.visibleRows,
            (c, v) -> c.visibleRows = v, 3, 7,
            "Maximum presets shown before the list scrolls.");

        WidgetSettingsPanel.bool(panel, "Clipboard preset", binding, c -> c.clipboard, (c, v) -> c.clipboard = v,
            "Add a preset for the number in your clipboard, if it is a positive whole number.");

        WidgetSettingsPanel.bool(panel, "Show disabled presets", binding, c -> c.showDisabled,
            (c, v) -> c.showDisabled = v,
            "Show presets you cannot currently use. Hover one to see why it is unavailable.");

        var data = profileConfig.effectiveOrderPresets();
        int defaultCount = OrderPresetsComponent.normalizeConfiguredVolumes(data.volumes()).size();
        int customGroupCount = data.safeSets().size();
        int assignedItems = data.totalAssignedItems();
        var scope = profileConfig.scope();
        boolean overridden = scope instanceof Scope.Verified verified
            && profileConfig.isOverridden(verified.profileId(), Domain.OrderPresets);

        panel.child(new UiDivider());
        panel.child(new UiLabel(Component.literal("Quantity Presets"), colors.textSecondary()));
        panel.child(new UiLabel(Component.literal(scopeText(profileConfig, scope, overridden)), colors.textMuted()));
        panel.child(new UiWrappedLabel(
            Component.literal(summaryText(defaultCount, customGroupCount, assignedItems)),
            colors.textMuted()));

        var manageButton = UiKitButton.primary(
            "Manage Preset Groups",
            () -> openPresetGroupsScreen.accept(binding.isIsolated()));
        manageButton.sizing(UiSizing.fill(100), UiSizing.fixed(22));
        manageButton.tooltip(WidgetTooltips.wrapped(
            "Edit default quantities, create named preset groups, and search items by name to assign them. "
                + "You can also run /btrbz preset."));
        panel.child(manageButton);

        return panel;
    }

    private static String summaryText(int defaultCount, int customGroupCount, int assignedItems) {
        String defaults = defaultCount + (defaultCount == 1 ? " default amount" : " default amounts");
        if (customGroupCount == 0) {
            return defaults + ", no custom groups yet.";
        }
        String groups = customGroupCount + (customGroupCount == 1 ? " custom group" : " custom groups");
        String items = assignedItems + (assignedItems == 1 ? " assigned item" : " assigned items");
        return defaults + ", " + groups + ", " + items + ".";
    }

    private static String scopeText(ProfileConfig profileConfig, Scope scope, boolean overridden) {
        return switch (scope) {
            case Scope.OutsideSkyBlock _ -> "Shared defaults";
            case Scope.Unverified _ -> "Profile unverified (run /profileid)";
            case Scope.Verified verified -> profileConfig.displayLabel(verified.profileId())
                + (overridden ? " (Custom)" : " (Shared defaults)");
        };
    }

    static OptionalInt parsePresetVolume(String text) {
        if (text == null) {
            return OptionalInt.empty();
        }
        String token = text.trim();
        if (token.isEmpty()) {
            return OptionalInt.empty();
        }
        char last = token.charAt(token.length() - 1);
        int exponent = switch (last) {
            case 'k', 'K' -> 3;
            case 'm', 'M' -> 6;
            default -> 0;
        };
        String number = exponent == 0 ? token : token.substring(0, token.length() - 1).trim();
        if (number.isEmpty()) {
            return OptionalInt.empty();
        }
        var parsed = Utils.parseUsFormattedNumber(number);
        if (parsed.isEmpty()) {
            return OptionalInt.empty();
        }
        try {
            var scaled = parsed.get().movePointRight(exponent);
            if (scaled.stripTrailingZeros().scale() > 0) {
                return OptionalInt.empty();
            }
            int value = scaled.setScale(0, RoundingMode.UNNECESSARY).intValueExact();
            if (value < 1 || value > GameUtils.GLOBAL_MAX_ORDER_VOLUME) {
                return OptionalInt.empty();
            }
            return OptionalInt.of(value);
        } catch (ArithmeticException _) {
            return OptionalInt.empty();
        }
    }

    static boolean isAllowedInput(String text) {
        for (int index = 0; index < text.length(); index++) {
            char ch = text.charAt(index);
            boolean allowed = (ch >= '0' && ch <= '9')
                || ch == ','
                || ch == '.'
                || ch == 'k'
                || ch == 'K'
                || ch == 'm'
                || ch == 'M';
            if (!allowed) {
                return false;
            }
        }
        return true;
    }
}
