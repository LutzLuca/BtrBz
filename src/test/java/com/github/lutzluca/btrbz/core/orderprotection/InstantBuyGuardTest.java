package com.github.lutzluca.btrbz.core.orderprotection;

import com.github.lutzluca.btrbz.screen.ScreenTracker.BazaarMenuType;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class InstantBuyGuardTest {

    @Test
    void blocksInstantBuySlotsAtOrAboveThresholdAndAllowsBelowThreshold() {
        var cfg = new OrderProtectionConfig();
        cfg.instantBuyWarningThreshold = 10_000_000.0;

        var blocked = InstantBuyGuard.evaluate(
            BazaarMenuType.InstaBuy,
            14,
            false,
            "§aFill my inventory!",
            List.of("§8Bazaar", "", "§7Amount: §a2,240x", "§7Price: §610,000,000.0 coins", "", "§eClick to buy!"),
            cfg);
        Assertions.assertTrue(blocked.isPresent());
        Assertions.assertEquals(10_000_000.0, blocked.get().totalCoins());
        Assertions.assertEquals(
            "Instant buy total of 10,000,000 coins meets or exceeds your 10,000,000 coins limit.",
            blocked.get().reasonLines().getFirst().getString());

        var below = InstantBuyGuard.evaluate(
            BazaarMenuType.InstaBuy,
            12,
            false,
            "§aBuy a stack!",
            List.of("§7Amount: §a64x", "§7Price: §69,999,999.9 coins"),
            cfg);
        Assertions.assertTrue(below.isEmpty());
    }

    @Test
    void guardsConfirmInstantBuySlot13AndPrefersTotalPriceOverUnitPrice() {
        var cfg = new OrderProtectionConfig();
        cfg.instantBuyWarningThreshold = 5_000_000.0;

        var blocked = InstantBuyGuard.evaluate(
            BazaarMenuType.InstaBuyConfirmation,
            13,
            false,
            "§aConfirm Instant Buy",
            List.of(
                "§7Price per unit: §650,000,000 coins",
                "§7Total price: §66,250,000.5 coins",
                "§eClick to confirm!"),
            cfg);
        Assertions.assertTrue(blocked.isPresent());
        Assertions.assertEquals(6_250_000.5, blocked.get().totalCoins());
        Assertions.assertEquals(
            "Instant buy total of 6,250,000.5 coins meets or exceeds your 5,000,000 coins limit.",
            blocked.get().reasonLines().getFirst().getString());

        // Unit price alone without total/price line must fail open.
        var onlyUnitPrice = InstantBuyGuard.evaluate(
            BazaarMenuType.InstaBuyConfirmation,
            13,
            false,
            "§aConfirm Instant Buy",
            List.of("§7Price per unit: §650,000,000 coins"),
            cfg);
        Assertions.assertTrue(onlyUnitPrice.isEmpty());

        // Live Hypixel "Confirm Instant Buy" slot 13 is titled "Custom Amount" for custom-quantity instant buys.
        var customConfirm = InstantBuyGuard.evaluate(
            BazaarMenuType.InstaBuyConfirmation,
            13,
            false,
            "§aCustom Amount",
            List.of(
                "§8Recombobulator 3000",
                "",
                "§7Amount: §a12x",
                "",
                "§7Per unit: §610,121,796 coins",
                "§7Price: §6126,320,020 coins",
                "",
                "§eClick to buy now!"),
            cfg);
        Assertions.assertTrue(customConfirm.isPresent());
        Assertions.assertEquals(126_320_020.0, customConfirm.get().totalCoins());
    }

    @Test
    void excludesNonPurchaseButtonsOtherMenusPlayerSlotsAndUnparseableQuotes() {
        var cfg = new OrderProtectionConfig();
        cfg.instantBuyWarningThreshold = 1_000.0;
        var expensiveLore = List.of("§7Price: §625,000,000 coins");

        Assertions.assertTrue(InstantBuyGuard.evaluate(
            BazaarMenuType.InstaBuy, 16, false, "Custom Amount", expensiveLore, cfg).isEmpty());
        Assertions.assertTrue(InstantBuyGuard.evaluate(
            BazaarMenuType.InstaBuy, 12, false, "Custom Amount", expensiveLore, cfg).isEmpty());
        Assertions.assertTrue(InstantBuyGuard.evaluate(
            BazaarMenuType.InstaBuy, 12, false, "Go Back", expensiveLore, cfg).isEmpty());
        Assertions.assertTrue(InstantBuyGuard.evaluate(
            BazaarMenuType.InstaBuy, 12, true, "Buy a stack!", expensiveLore, cfg).isEmpty());
        Assertions.assertTrue(InstantBuyGuard.evaluate(
            BazaarMenuType.InstaSellConfirmation, 13, false, "Confirm Instant Sell", expensiveLore, cfg).isEmpty());
        Assertions.assertTrue(InstantBuyGuard.evaluate(
            BazaarMenuType.InventorySellConfirmation, 13, false, "Are you sure?", expensiveLore, cfg).isEmpty());
        Assertions.assertTrue(InstantBuyGuard.evaluate(
            BazaarMenuType.InstaBuy, 12, false, "Buy a stack!", List.of("§7Price: §cLoading..."), cfg).isEmpty());
    }

    @Test
    void parsesCompactCoinTotalsWhenPresent() {
        var total = InstantBuyGuard.parseServerTotal("Fill my inventory!", List.of("§7Price: §612.5M coins"));
        Assertions.assertEquals(12_500_000.0, total.orElseThrow());
    }

    @Test
    void rejectsAmbiguousUnitPriceSuffixesUnparseableTotalPriceAndZeroLimit() {
        var cfg = new OrderProtectionConfig();
        cfg.instantBuyWarningThreshold = 1_000.0;

        // Unit-price suffix on a Price: line must not be treated as a total cost.
        Assertions.assertTrue(InstantBuyGuard.parseServerTotal(
            "Buy a stack!", List.of("§7Price: §612,000,000 coins per unit")).isEmpty());

        // A unit-price Price: line before a valid Total price: must NOT bypass protection.
        Assertions.assertEquals(
            20_000_000.0,
            InstantBuyGuard.parseServerTotal(
                "Confirm Instant Buy",
                List.of("§7Price: §610 coins per unit", "§7Total price: §620,000,000 coins")).orElseThrow());

        // Conflicting Total price: lines must fail open regardless of order.
        Assertions.assertTrue(InstantBuyGuard.parseServerTotal(
            "Confirm Instant Buy",
            List.of("§7Total price: §620,000,000 coins", "§7Total price: §65,000,000 coins")).isEmpty());

        // Unparseable explicit Total price: must fail open even when a generic Price: precedes it.
        Assertions.assertTrue(InstantBuyGuard.parseServerTotal(
            "Confirm Instant Buy",
            List.of("§7Price: §620,000,000 coins", "§7Total price: §cLoading...")).isEmpty());

        // Conflicting Price: lines must fail open.
        Assertions.assertTrue(InstantBuyGuard.parseServerTotal(
            "Buy a stack!",
            List.of("§7Price: §65,000,000 coins", "§7Price: §612,000,000 coins")).isEmpty());

        // Non-positive threshold fails open.
        cfg.instantBuyWarningThreshold = 0.0;
        Assertions.assertTrue(InstantBuyGuard.evaluate(
            BazaarMenuType.InstaBuy, 12, false, "Buy a stack!",
            List.of("§7Price: §625,000,000 coins"), cfg).isEmpty());
    }
}
