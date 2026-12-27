package com.github.lutzluca.btrbz.core.widgets.presets;

import com.github.lutzluca.btrbz.core.config.Config;
import com.github.lutzluca.btrbz.core.config.ProfileConfig;
import com.github.lutzluca.btrbz.core.config.ProfileConfig.Domain;
import com.github.lutzluca.btrbz.core.config.ProfileConfig.Scope;
import com.github.lutzluca.btrbz.core.ui.kit.UiAlign;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitButton;
import com.github.lutzluca.btrbz.core.ui.kit.UiLabel;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.kit.UiTextBox;
import com.github.lutzluca.btrbz.core.ui.style.UiIcons;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetConfigHandle;
import com.github.lutzluca.btrbz.core.widgets.data.BazaarWidgetViewData;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetSettingsPanel;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetTooltips;
import com.github.lutzluca.btrbz.utils.GameUtils;
import com.github.lutzluca.btrbz.utils.Utils;
import java.math.RoundingMode;
import java.util.OptionalInt;
import net.minecraft.network.chat.Component;

public final class OrderPresetsWidgetSettings {
    private OrderPresetsWidgetSettings() {}

    public static UiNode create(
        WidgetConfigHandle<OrderPresetsWidgetConfig> binding,
        ProfileConfig liveProfileConfig
    ) {
        var profileConfig = binding.isIsolated() ? ProfileConfig.isolated(new Config()) : liveProfileConfig;
        var capturedScope = profileConfig.scope();
        var panel = WidgetSettingsPanel.panel();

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

        var scopeLabel = new UiLabel(Component.empty(), UiTokens.colors().textMuted());
        panel.child(new UiLabel(Component.literal("Custom presets"), UiTokens.colors().textSecondary()));
        panel.child(scopeLabel);

        var list = UiFlow.vertical(UiSizing.fill(100), UiSizing.content()).gap(3);
        var input = new UiTextBox("Add preset (e.g. 64, 1k)")
            .maxLength(12)
            .insertionFilter(OrderPresetsWidgetSettings::isAllowedInput);
        input.horizontalSizing(UiSizing.expand(100));
        input.tooltip(WidgetTooltips.wrapped(
            "Enter a quantity between 1 and " + BazaarWidgetViewData.formatInt(GameUtils.GLOBAL_MAX_ORDER_VOLUME)
                + ". Supports commas and k shorthand."));

        var refreshRef = new Runnable[1];
        var useShared = UiKitButton.text("Use shared default", () -> {
            if (capturedScope instanceof Scope.Verified verified
                && profileConfig.scope().equals(capturedScope)
                && profileConfig.inherit(verified.profileId(), Domain.OrderPresets)) {
                binding.invalidate("order presets reset to shared default");
            }
            if (refreshRef[0] != null) {
                refreshRef[0].run();
            }
        });
        useShared.sizing(UiSizing.fill(100), UiSizing.fixed(20));

        var addButtonRef = new UiKitButton[1];

        Runnable refreshList = new Runnable() {
            @Override
            public void run() {
                boolean writable = profileConfig.scope().equals(capturedScope) && profileConfig.canWriteActiveScope();
                boolean overridden = capturedScope instanceof Scope.Verified verified
                    && profileConfig.isOverridden(verified.profileId(), Domain.OrderPresets);
                scopeLabel.text(Component.literal(scopeText(profileConfig, capturedScope, overridden)));
                input.editable(writable);
                if (addButtonRef[0] != null) {
                    addButtonRef[0].active(writable);
                }
                useShared.visible(overridden && writable);
                useShared.active(overridden && writable);

                list.clearChildren();
                var volumes = OrderPresetsComponent.normalizeConfiguredVolumes(
                    profileConfig.effectiveOrderPresets().volumes());
                if (volumes.isEmpty()) {
                    list.child(new UiLabel(Component.literal("No custom presets"), UiTokens.colors().textMuted()));
                    return;
                }
                for (int amount : volumes) {
                    String formatted = BazaarWidgetViewData.formatInt(amount);
                    var remove = UiKitButton.subtleIcon(
                        UiIcons.CLOSE,
                        8,
                        Component.literal("Remove preset " + formatted),
                        () -> {
                            var result = profileConfig.mutateOrderPresetsFor(
                                capturedScope,
                                data -> OrderPresetsComponent.removeVolume(data.volumes(), amount));
                            if (result.applied()) {
                                binding.invalidate("preset volume removed");
                            }
                            this.run();
                        });
                    remove.active(writable);
                    var row = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
                        .verticalAlignment(UiAlign.Vertical.CENTER)
                        .gap(4)
                        .child(new UiLabel(Component.literal(formatted), UiTokens.colors().textPrimary()))
                        .child(UiFlow.spacer())
                        .child(remove);
                    list.child(row);
                }
            }
        };
        refreshRef[0] = refreshList;

        Runnable submit = () -> {
            String raw = input.value();
            if (raw.isBlank()) {
                input.invalid(false);
                return;
            }
            var parsed = parsePresetVolume(raw);
            if (parsed.isEmpty()) {
                input.invalid(true);
                return;
            }
            int volume = parsed.getAsInt();
            var result = profileConfig.mutateOrderPresetsFor(
                capturedScope,
                data -> OrderPresetsComponent.addVolume(data.volumes(), volume));
            if (result.applied()) {
                binding.invalidate("preset volume added");
            }
            input.invalid(false);
            input.value("");
            refreshList.run();
        };

        input.onChanged(text -> input.invalid(!text.isBlank() && parsePresetVolume(text).isEmpty()));
        input.onSubmit(submit);

        var addButton = UiKitButton.primary("Add", submit);
        addButton.verticalSizing(UiSizing.fixed(22));
        addButtonRef[0] = addButton;
        panel.child(UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
            .verticalAlignment(UiAlign.Vertical.CENTER)
            .gap(4)
            .child(input)
            .child(addButton));

        refreshList.run();
        panel.child(list);
        panel.child(useShared);

        return panel;
    }

    private static String scopeText(ProfileConfig profileConfig, Scope capturedScope, boolean overridden) {
        if (!profileConfig.scope().equals(capturedScope)) {
            return "Profile changed (reopen settings to edit)";
        }
        return switch (capturedScope) {
            case Scope.OutsideSkyBlock _ -> "Editing shared defaults";
            case Scope.Unverified _ -> "Verifying profile (editing disabled)";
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

    private static boolean isAllowedInput(String text) {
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
