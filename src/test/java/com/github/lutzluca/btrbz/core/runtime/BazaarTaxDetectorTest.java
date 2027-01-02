package com.github.lutzluca.btrbz.core.runtime;

import com.github.lutzluca.btrbz.core.config.Config;
import com.github.lutzluca.btrbz.core.config.ProfileConfig;
import com.github.lutzluca.btrbz.core.config.ProfileConfig.Scope;
import java.util.List;
import java.util.OptionalDouble;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class BazaarTaxDetectorTest {

    private static final UUID PROFILE_MANGO = UUID.fromString("57ae3cb0-fa01-4eb2-bc51-34529412d3bb");

    @Test
    void parsesTruncatedHypixelBazaarFlipperTiersAndIgnoresNonStandardRates() {
        Assertions.assertEquals(
            OptionalDouble.of(1.0),
            BazaarTaxDetector.parseSellInstantlyTax(List.of("Enchanted Diamond", "§8Current tax: 1%")));
        Assertions.assertEquals(
            OptionalDouble.of(1.0),
            BazaarTaxDetector.parseSellInstantlyTax(List.of("Current tax: 1.0%")));
        Assertions.assertEquals(
            OptionalDouble.of(1.125),
            BazaarTaxDetector.parseSellInstantlyTax(List.of("Total: Loading...", "§8Current tax: 1.1%", "")));
        Assertions.assertEquals(
            OptionalDouble.of(1.25),
            BazaarTaxDetector.parseSellInstantlyTax(List.of("§8Current tax: 1.2%")));

        // Temporary Derpy 4x tax or absent tax line (0 items owned) must not overwrite permanent tier.
        Assertions.assertEquals(
            OptionalDouble.empty(),
            BazaarTaxDetector.parseSellInstantlyTax(List.of("§8Current tax: 4.5%")));
        Assertions.assertEquals(
            OptionalDouble.empty(),
            BazaarTaxDetector.parseSellInstantlyTax(List.of("§8Current tax: 5%")));
        Assertions.assertEquals(
            OptionalDouble.empty(),
            BazaarTaxDetector.parseSellInstantlyTax(List.of("Inventory: None!", "None to sell in your inventory!")));
    }

    @Test
    void updatesOnlyVerifiedProfileWhenTaxDiffersAndAvoidsRedundantSaves() {
        var config = new Config();
        var saves = new AtomicInteger();
        var profileConfig = new ProfileConfig(() -> config, saves::incrementAndGet);
        var loreOnePercent = List.of("Enchanted Diamond", "Inventory: 1 item", "§8Current tax: 1%");
        var loreFlipper1 = List.of("Enchanted Diamond", "Inventory: 1 item", "§8Current tax: 1.1%");

        // Outside SkyBlock and unverified scopes must not modify shared defaults or save.
        Assertions.assertFalse(BazaarTaxDetector.observe("§6Sell Instantly", loreOnePercent, profileConfig));
        profileConfig.updateScope(Scope.Unverified.INSTANCE, null);
        Assertions.assertFalse(BazaarTaxDetector.observe("§6Sell Instantly", loreOnePercent, profileConfig));
        Assertions.assertEquals(0, saves.get());

        // Verified profile matching shared default (1.125%) does not write a redundant override.
        profileConfig.updateScope(new Scope.Verified(PROFILE_MANGO), "Mango");
        saves.set(0);
        Assertions.assertFalse(BazaarTaxDetector.observe("§6Sell Instantly", loreFlipper1, profileConfig));
        Assertions.assertEquals(0, saves.get());
        Assertions.assertFalse(profileConfig.isOverridden(PROFILE_MANGO, ProfileConfig.Domain.Tax));

        // Wrong slot title is ignored.
        Assertions.assertFalse(BazaarTaxDetector.observe("§aBuy Instantly", loreOnePercent, profileConfig));
        Assertions.assertEquals(0, saves.get());

        // Observed 1% updates verified profile once, then stays silent on repeat loads.
        Assertions.assertTrue(BazaarTaxDetector.observe("§6Sell Instantly", loreOnePercent, profileConfig));
        Assertions.assertEquals(1.0, profileConfig.effectiveTax());
        Assertions.assertEquals(1, saves.get());
        Assertions.assertFalse(BazaarTaxDetector.observe("§6Sell Instantly", loreOnePercent, profileConfig));
        Assertions.assertEquals(1, saves.get());

        // Shared default remains untouched at 1.125%.
        profileConfig.updateScope(Scope.OutsideSkyBlock.INSTANCE, null);
        Assertions.assertEquals(1.125, profileConfig.effectiveTax());
    }
}
