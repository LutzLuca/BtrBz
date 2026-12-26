package com.github.lutzluca.btrbz.core.config;

import com.github.lutzluca.btrbz.core.productinfo.ProductInfoConfig;
import com.github.lutzluca.btrbz.core.runtime.ProfileMode;
import dev.isxander.yacl3.api.Option;
import dev.isxander.yacl3.api.OptionGroup;
import dev.isxander.yacl3.api.controller.DoubleFieldControllerBuilder;
import java.nio.file.Path;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ConfigPresetsTest {

    @TempDir
    Path tempDir;

    @Test
    void companionAndFullPresetsToggleDuplicatePriceLinesWithoutTouchingOtherFeaturesAndPersist() {
        var path = this.tempDir.resolve("presets.json");
        var store = new ConfigStore(path);
        var config = store.config();

        config.alert.enabled = false;
        config.orderProtection.warnInstantBuySpend = true;
        config.orderProtection.instantBuyWarningThreshold = 25_000_000.0;
        config.profileDefaults.profileMode = ProfileMode.Preference.Ironman;

        ConfigPresets.applyCompanionPreset(config);
        Assertions.assertTrue(ConfigPresets.isCompanionPresetActive(config));
        Assertions.assertFalse(config.productInfo.priceTooltipEnabled);
        Assertions.assertFalse(config.productInfo.npcPriceTooltipEnabled);
        Assertions.assertFalse(config.productInfo.essenceCostEnabled);
        // Untouched features keep their user settings.
        Assertions.assertTrue(config.productInfo.enabled);
        Assertions.assertTrue(config.itemInfo.enabled);
        Assertions.assertFalse(config.alert.enabled);

        store.save();
        var reloaded = new ConfigStore(path);
        Assertions.assertTrue(reloaded.load());
        Assertions.assertTrue(ConfigPresets.isCompanionPresetActive(reloaded.config()));
        Assertions.assertEquals(ProfileMode.Preference.Ironman, reloaded.config().profileDefaults.profileMode);
        Assertions.assertEquals(25_000_000.0, reloaded.config().orderProtection.instantBuyWarningThreshold);

        ConfigPresets.applyFullPreset(reloaded.config());
        Assertions.assertFalse(ConfigPresets.isCompanionPresetActive(reloaded.config()));
        Assertions.assertTrue(reloaded.config().productInfo.priceTooltipEnabled);
        Assertions.assertTrue(reloaded.config().productInfo.npcPriceTooltipEnabled);
        Assertions.assertTrue(reloaded.config().productInfo.essenceCostEnabled);
    }

    @Test
    void pendingPresetApplicationPreservesUnrelatedYaclOptionEdits() {
        var config = new Config();
        var priceTooltip = Option.<Boolean>createBuilder()
            .name(Component.literal("Price Tooltip"))
            .binding(true, () -> config.productInfo.priceTooltipEnabled,
                val -> config.productInfo.priceTooltipEnabled = val)
            .controller(ConfigUi::createBooleanController)
            .build();
        var npcPriceTooltip = Option.<Boolean>createBuilder()
            .name(Component.literal("NPC Sell Tooltip"))
            .binding(true, () -> config.productInfo.npcPriceTooltipEnabled,
                val -> config.productInfo.npcPriceTooltipEnabled = val)
            .controller(ConfigUi::createBooleanController)
            .build();
        var essenceCost = Option.<Boolean>createBuilder()
            .name(Component.literal("Essence Cost"))
            .binding(true, () -> config.productInfo.essenceCostEnabled,
                val -> config.productInfo.essenceCostEnabled = val)
            .controller(ConfigUi::createBooleanController)
            .build();
        var built = new OptionGrouping(Option.<Boolean>createBuilder()
            .name(Component.literal("Product Info Enabled"))
            .binding(true, () -> config.productInfo.enabled, val -> config.productInfo.enabled = val)
            .controller(ConfigUi::createBooleanController))
                .addOption(priceTooltip)
                .addOption(npcPriceTooltip)
                .addOption(essenceCost)
                .build();
        @SuppressWarnings("unchecked")
        var enabled = (Option<Boolean>) built.getFirst();
        var tooltipOptions = new ProductInfoConfig.GroupWithPresetOptions(
            OptionGroup.createBuilder().name(Component.literal("Test")).options(built).build(),
            enabled, priceTooltip, npcPriceTooltip, essenceCost);
        var thresholdOption = Option.<Double>createBuilder()
            .name(Component.literal("Threshold"))
            .binding(10_000_000.0, () -> config.orderProtection.instantBuyWarningThreshold,
                val -> config.orderProtection.instantBuyWarningThreshold = val)
            .controller(opt -> DoubleFieldControllerBuilder.create(opt).min(1.0))
            .build();

        // Simulate user editing an unrelated option before clicking Companion Mode.
        thresholdOption.requestSet(25_000_000.0);
        ConfigPresets.applyCompanionPresetPending(tooltipOptions);

        Assertions.assertEquals(25_000_000.0, thresholdOption.pendingValue());
        Assertions.assertFalse(tooltipOptions.priceTooltip().pendingValue());
        Assertions.assertFalse(tooltipOptions.npcPriceTooltip().pendingValue());
        Assertions.assertFalse(tooltipOptions.essenceCost().pendingValue());
        // Backing config stays untouched until YACL applies pending values.
        Assertions.assertTrue(config.productInfo.priceTooltipEnabled);

        thresholdOption.applyValue();
        tooltipOptions.priceTooltip().applyValue();
        tooltipOptions.npcPriceTooltip().applyValue();
        tooltipOptions.essenceCost().applyValue();
        Assertions.assertEquals(25_000_000.0, config.orderProtection.instantBuyWarningThreshold);
        Assertions.assertTrue(ConfigPresets.isCompanionPresetActive(config));

        // Disabling master toggle and applying Full Preset re-enables master + all tooltip toggles.
        enabled.requestSet(false);
        Assertions.assertFalse(priceTooltip.available());
        ConfigPresets.applyFullPresetPending(tooltipOptions);
        Assertions.assertTrue(tooltipOptions.enabled().pendingValue());
        Assertions.assertTrue(tooltipOptions.priceTooltip().available());
        Assertions.assertTrue(tooltipOptions.priceTooltip().pendingValue());
        Assertions.assertTrue(tooltipOptions.npcPriceTooltip().pendingValue());
        Assertions.assertTrue(tooltipOptions.essenceCost().pendingValue());
    }
}
