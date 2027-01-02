package com.github.lutzluca.btrbz.core.config;

import com.github.lutzluca.btrbz.core.productinfo.ProductInfoConfig;
import dev.isxander.yacl3.api.Option;
import dev.isxander.yacl3.api.OptionGroup;
import dev.isxander.yacl3.api.controller.DoubleFieldControllerBuilder;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class ConfigPresetsTest {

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

        // Simulate user editing an unrelated option before applying Hide BtrBz Price Tooltips.
        thresholdOption.requestSet(25_000_000.0);
        ConfigPresets.applyHidePriceTooltipsPresetPending(tooltipOptions);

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
        Assertions.assertFalse(config.productInfo.priceTooltipEnabled);
        Assertions.assertFalse(config.productInfo.npcPriceTooltipEnabled);
        Assertions.assertFalse(config.productInfo.essenceCostEnabled);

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
