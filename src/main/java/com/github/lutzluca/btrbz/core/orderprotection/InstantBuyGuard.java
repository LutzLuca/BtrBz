package com.github.lutzluca.btrbz.core.orderprotection;

import com.github.lutzluca.btrbz.screen.ScreenTracker.BazaarMenuType;
import com.github.lutzluca.btrbz.utils.Utils;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.jetbrains.annotations.Nullable;

/**
 * Pure slot-scope and live server-quote guard for single-product Bazaar instant buys.
 * Fails open whenever a slot's menu, position, or server-quoted total cannot be verified.
 */
final class InstantBuyGuard {

    static final int INSTA_BUY_ROW_START = 10;
    static final int INSTA_BUY_ROW_END = 15;
    static final int CONFIRMATION_SLOT = 13;

    private InstantBuyGuard() {}

    static boolean isEligibleSlot(@Nullable BazaarMenuType menu, int slotIdx, boolean playerInventorySlot) {
        if (playerInventorySlot || menu == null) {
            return false;
        }
        return switch (menu) {
            case InstaBuy -> slotIdx >= INSTA_BUY_ROW_START && slotIdx <= INSTA_BUY_ROW_END;
            case InstaBuyConfirmation -> slotIdx == CONFIRMATION_SLOT;
            default -> false;
        };
    }

    static Optional<OrderProtectionManager.InstantBuySpendExceeded> evaluate(
        @Nullable BazaarMenuType menu,
        int slotIdx,
        boolean playerInventorySlot,
        @Nullable String rawTitle,
        List<String> lore,
        OrderProtectionConfig cfg
    ) {
        if (!cfg.enabled || !cfg.warnInstantBuySpend
            || !Double.isFinite(cfg.instantBuyWarningThreshold)
            || cfg.instantBuyWarningThreshold <= 0.0) {
            return Optional.empty();
        }
        if (!isEligibleSlot(menu, slotIdx, playerInventorySlot)) {
            return Optional.empty();
        }
        var total = parseServerTotal(menu, rawTitle, lore);
        if (total.isEmpty() || total.get() < cfg.instantBuyWarningThreshold) {
            return Optional.empty();
        }
        String label = rawTitle == null ? "Instant Buy" : Utils.cleanDisplayName(rawTitle);
        return Optional.of(new OrderProtectionManager.InstantBuySpendExceeded(
            total.get(), cfg.instantBuyWarningThreshold, label));
    }

    static Optional<Double> parseServerTotal(@Nullable String rawTitle, @Nullable List<String> lore) {
        return parseServerTotal(null, rawTitle, lore);
    }

    static Optional<Double> parseServerTotal(
        @Nullable BazaarMenuType menu,
        @Nullable String rawTitle,
        @Nullable List<String> lore
    ) {
        if (rawTitle == null || lore == null || lore.isEmpty()) {
            return Optional.empty();
        }
        String title = Utils.cleanDisplayName(rawTitle);
        if (title.isEmpty() || isExcludedButtonTitle(menu, title)) {
            return Optional.empty();
        }

        // Scan all lines before resolving so lore order cannot mask an explicit Total price or hide conflicts.
        boolean sawExplicitTotal = false;
        boolean explicitTotalInvalid = false;
        Optional<Double> explicitTotal = Optional.empty();
        boolean fallbackPriceInvalid = false;
        Optional<Double> fallbackPrice = Optional.empty();
        for (String rawLine : lore) {
            if (rawLine == null) {
                continue;
            }
            String line = Utils.cleanDisplayName(rawLine);
            if (line.isEmpty()) {
                continue;
            }
            String lower = line.toLowerCase(Locale.ROOT);
            if (lower.startsWith("price per unit:") || lower.startsWith("per unit:")) {
                continue;
            }
            if (lower.startsWith("total price:")) {
                sawExplicitTotal = true;
                var parsed = parseCoinValue(line.substring("total price:".length()));
                if (parsed.isEmpty()) {
                    explicitTotalInvalid = true;
                } else if (explicitTotal.isPresent() && Double.compare(explicitTotal.get(), parsed.get()) != 0) {
                    explicitTotalInvalid = true;
                } else {
                    explicitTotal = parsed;
                }
            } else if (lower.startsWith("price:")) {
                var parsed = parseCoinValue(line.substring("price:".length()));
                if (parsed.isEmpty()) {
                    fallbackPriceInvalid = true;
                } else if (fallbackPrice.isPresent() && Double.compare(fallbackPrice.get(), parsed.get()) != 0) {
                    fallbackPriceInvalid = true;
                } else {
                    fallbackPrice = parsed;
                }
            }
        }
        if (sawExplicitTotal) {
            return explicitTotalInvalid ? Optional.empty() : explicitTotal;
        }
        return fallbackPriceInvalid ? Optional.empty() : fallbackPrice;
    }

    private static boolean isExcludedButtonTitle(@Nullable BazaarMenuType menu, String title) {
        if (title.equalsIgnoreCase("Go Back") || title.equalsIgnoreCase("Close")) {
            return true;
        }
        // In InstaBuy, "Custom Amount" opens the sign input; in InstaBuyConfirmation, slot 13 is the
        // live buy confirmation button titled "Custom Amount".
        return menu != BazaarMenuType.InstaBuyConfirmation && title.equalsIgnoreCase("Custom Amount");
    }

    private static Optional<Double> parseCoinValue(String remainder) {
        String trimmed = remainder.trim();
        if (trimmed.isEmpty()) {
            return Optional.empty();
        }
        int space = trimmed.indexOf(' ');
        if (space <= 0) {
            return Optional.empty();
        }
        String amountToken = trimmed.substring(0, space).trim();
        String suffix = trimmed.substring(space + 1).trim().toLowerCase(Locale.ROOT);
        if (!isExactCoinSuffix(suffix)) {
            return Optional.empty();
        }

        var exact = Utils.parseUsFormattedNumber(amountToken);
        if (exact.isPresent()) {
            double value = exact.get().doubleValue();
            return Double.isFinite(value) && value > 0.0 ? Optional.of(value) : Optional.empty();
        }
        var compact = Utils.parseCompactNumber(amountToken);
        if (compact.isPresent() && compact.getAsLong() > 0L) {
            return Optional.of((double) compact.getAsLong());
        }
        return Optional.empty();
    }

    private static boolean isExactCoinSuffix(String suffix) {
        return "coin".equals(suffix) || "coins".equals(suffix);
    }
}
