package com.github.lutzluca.btrbz.core.runtime;

import com.github.lutzluca.btrbz.core.config.ProfileConfig;
import com.github.lutzluca.btrbz.utils.Utils;
import java.util.List;
import java.util.OptionalDouble;
import lombok.extern.slf4j.Slf4j;

/**
 * Detects a verified SkyBlock profile's Bazaar Flipper tax tier from the {@code Sell Instantly}
 * button lore when a Bazaar item menu loads.
 */
@Slf4j
public final class BazaarTaxDetector {

    public static final int SELL_INSTANTLY_SLOT = 11;
    private static final String SELL_INSTANTLY_TITLE = "Sell Instantly";
    private static final String TAX_PREFIX = "Current tax:";

    private BazaarTaxDetector() {}

    public static boolean observe(String itemName, List<String> lore, ProfileConfig profileConfig) {
        if (!(profileConfig.scope() instanceof ProfileConfig.Scope.Verified)) {
            return false;
        }
        if (!SELL_INSTANTLY_TITLE.equals(Utils.cleanDisplayName(itemName))) {
            return false;
        }
        var detected = parseSellInstantlyTax(lore);
        if (detected.isEmpty()) {
            return false;
        }
        double rate = detected.getAsDouble();
        var result = profileConfig.setTax(rate);
        if (result == ProfileConfig.WriteResult.Changed) {
            log.info(
                "Auto-detected Bazaar tax rate {}% for {}",
                rate,
                profileConfig.scopeDescription());
            return true;
        }
        return false;
    }

    /**
     * Parses the {@code Current tax: <rate>%} line from Hypixel's Sell Instantly lore.
     *
     * <p>Hypixel truncates the displayed rate to one decimal place ({@code 1.25%} displays as
     * {@code 1.2%}, {@code 1.125%} as {@code 1.1%}, and {@code 1.0%} as {@code 1%}). Only the
     * permanent Bazaar Flipper tiers are mapped so temporary mayor modifiers (such as Derpy's 4x
     * tax) do not overwrite the saved profile setting.
     */
    public static OptionalDouble parseSellInstantlyTax(List<String> lore) {
        if (lore == null || lore.isEmpty()) {
            return OptionalDouble.empty();
        }
        for (var line : lore) {
            if (line == null) {
                continue;
            }
            var cleaned = Utils.cleanDisplayName(line);
            if (!cleaned.startsWith(TAX_PREFIX)) {
                continue;
            }
            var rawValue = cleaned.substring(TAX_PREFIX.length()).trim();
            if (!rawValue.endsWith("%")) {
                return OptionalDouble.empty();
            }
            var number = rawValue.substring(0, rawValue.length() - 1).trim();
            return switch (number) {
                case "1", "1.0" -> OptionalDouble.of(1.0);
                case "1.1", "1.125" -> OptionalDouble.of(1.125);
                case "1.2", "1.25" -> OptionalDouble.of(1.25);
                default -> OptionalDouble.empty();
            };
        }
        return OptionalDouble.empty();
    }
}
