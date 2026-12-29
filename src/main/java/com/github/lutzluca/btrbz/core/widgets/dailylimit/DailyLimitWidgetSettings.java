package com.github.lutzluca.btrbz.core.widgets.dailylimit;

import com.github.lutzluca.btrbz.core.config.Config;
import com.github.lutzluca.btrbz.core.config.ProfileConfig;
import com.github.lutzluca.btrbz.core.config.ProfileConfig.Domain;
import com.github.lutzluca.btrbz.core.config.ProfileConfig.Scope;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitButton;
import com.github.lutzluca.btrbz.core.ui.kit.UiLabel;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.kit.UiTextBox;
import com.github.lutzluca.btrbz.core.ui.kit.UiWrappedLabel;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetConfigHandle;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetSettingsPanel;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetTooltips;
import com.github.lutzluca.btrbz.utils.Utils;
import java.math.RoundingMode;
import java.util.OptionalLong;
import net.minecraft.network.chat.Component;

public final class DailyLimitWidgetSettings {
    private DailyLimitWidgetSettings() {}

    public static UiNode create(
        WidgetConfigHandle<DailyLimitWidgetConfig> binding,
        ProfileConfig liveProfileConfig
    ) {
        var profileConfig = binding.isIsolated() ? ProfileConfig.isolated(new Config()) : liveProfileConfig;
        var capturedScope = profileConfig.scope();
        var panel = WidgetSettingsPanel.panel();

        WidgetSettingsPanel.enumeration(panel, "Number format", binding, c -> c.numberStyle,
            (c, v) -> c.numberStyle = v,
            "Compact abbreviates large values. Exact keeps the full comma-separated coin amounts.");

        WidgetSettingsPanel.bool(panel, "Show progress bar", binding, c -> c.showProgressBar,
            (c, v) -> c.showProgressBar = v,
            "Draws a bar below the coin amounts that fills as you approach your daily limit.");

        var scopeLabel = new UiLabel(Component.empty(), UiTokens.colors().textMuted());
        panel.child(new UiLabel(Component.literal("Daily coin limit"), UiTokens.colors().textSecondary()));
        panel.child(scopeLabel);

        var limit = new UiTextBox("15,000,000,000 or 15b")
            .maxLength(24)
            .insertionFilter(DailyLimitWidgetSettings::isAllowedInput)
            .value(formatLimit(profileConfig.effectiveDailyLimit()));
        limit.tooltip(WidgetTooltips.wrapped(
            "Personal Bazaar coin cap (default 15b, resets at 00:00 UTC). Supports commas and k/m/b shorthand. "
                + "Hypixel does not expose your daily limit or remaining balance in-game or via keyless API, "
                + "and Community Shop upgrades do not increase it."));

        var feedback = new UiWrappedLabel(Component.empty(), UiTokens.colors().error());
        feedback.visible(false);

        var refreshRef = new Runnable[1];
        var revert = UiKitButton.subtle("Revert invalid limit", () -> {
            limit.invalid(false);
            feedback.visible(false);
            if (refreshRef[0] != null) {
                refreshRef[0].run();
            }
        });
        revert.sizing(UiSizing.fill(100), UiSizing.fixed(18));
        revert.visible(false);

        var useShared = UiKitButton.text("Use shared default", () -> {
            if (capturedScope instanceof Scope.Verified verified
                && profileConfig.scope().equals(capturedScope)
                && profileConfig.inherit(verified.profileId(), Domain.DailyLimit)) {
                binding.invalidate("daily coin limit reset to shared default");
            }
            if (refreshRef[0] != null) {
                refreshRef[0].run();
            }
        });
        useShared.sizing(UiSizing.fill(100), UiSizing.fixed(20));

        Runnable refreshScopeUi = () -> {
            boolean writable = profileConfig.scope().equals(capturedScope) && profileConfig.canWriteActiveScope();
            boolean overridden = capturedScope instanceof Scope.Verified verified
                && profileConfig.isOverridden(verified.profileId(), Domain.DailyLimit);
            scopeLabel.text(Component.literal(scopeText(profileConfig, capturedScope, overridden)));
            limit.editable(writable);
            limit.invalid(false);
            limit.value(formatLimit(profileConfig.effectiveDailyLimit()));
            feedback.visible(false);
            revert.visible(false);
            useShared.visible(overridden && writable);
            useShared.active(overridden && writable);
        };
        refreshRef[0] = refreshScopeUi;

        Runnable commit = () -> {
            String raw = limit.value();
            if (raw.isBlank()) {
                limit.invalid(true);
                feedback.text(Component.literal("Enter a positive coin amount (e.g. 15b, 500m, or 15,000,000,000)."));
                feedback.visible(true);
                revert.visible(true);
                return;
            }
            var parsed = parseLimit(raw);
            if (parsed.isEmpty()) {
                limit.invalid(true);
                feedback
                    .text(Component.literal("Invalid limit. Use a positive number with optional k, m, or b suffix."));
                feedback.visible(true);
                revert.visible(true);
                return;
            }
            var result = profileConfig.setDailyLimitFor(capturedScope, parsed.getAsLong());
            if (result.applied()) {
                binding.invalidate("daily coin limit changed");
            }
            refreshScopeUi.run();
        };

        limit.onChanged(text -> {
            boolean invalid = !text.isBlank() && parseLimit(text).isEmpty();
            limit.invalid(invalid);
            if (invalid) {
                feedback
                    .text(Component.literal("Invalid limit. Use a positive number with optional k, m, or b suffix."));
                feedback.visible(true);
                revert.visible(true);
            } else {
                feedback.visible(false);
                revert.visible(false);
            }
        });
        limit.onBlur(commit);
        limit.onSubmit(commit);

        refreshScopeUi.run();
        panel.child(limit);
        panel.child(feedback);
        panel.child(revert);
        panel.child(useShared);

        return panel;
    }

    private static String scopeText(ProfileConfig profileConfig, Scope capturedScope, boolean overridden) {
        if (!profileConfig.scope().equals(capturedScope)) {
            return "Profile changed (reopen settings to edit)";
        }
        return switch (capturedScope) {
            case Scope.OutsideSkyBlock _ -> "Editing shared default";
            case Scope.Unverified _ -> "Verifying profile (editing disabled)";
            case Scope.Verified verified -> profileConfig.displayLabel(verified.profileId())
                + (overridden ? " (Custom)" : " (Shared default)");
        };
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
        if (parsed.isEmpty()) {
            return OptionalLong.empty();
        }
        try {
            long value = parsed.get().movePointRight(exponent).setScale(0, RoundingMode.DOWN).longValueExact();
            return value > 0 ? OptionalLong.of(value) : OptionalLong.empty();
        } catch (ArithmeticException _) {
            return OptionalLong.empty();
        }
    }

    static String formatLimit(long value) {
        return Utils.formatDecimal((double) Math.max(1L, value), 0, true);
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
