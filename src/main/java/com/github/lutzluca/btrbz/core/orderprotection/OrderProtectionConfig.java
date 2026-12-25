package com.github.lutzluca.btrbz.core.orderprotection;

import com.github.lutzluca.btrbz.core.config.ConfigUi;
import com.github.lutzluca.btrbz.core.config.ConfigImages;
import com.github.lutzluca.btrbz.core.config.OptionGrouping;
import dev.isxander.yacl3.api.Option;
import dev.isxander.yacl3.api.OptionDescription;
import dev.isxander.yacl3.api.OptionGroup;
import dev.isxander.yacl3.api.controller.DoubleFieldControllerBuilder;
import dev.isxander.yacl3.api.controller.DoubleSliderControllerBuilder;
import net.minecraft.network.chat.Component;

public class OrderProtectionConfig {

    public static final double DEFAULT_INSTANT_BUY_WARNING_THRESHOLD = 10_000_000.0;

    public boolean enabled = true;
    public boolean showChatMessage = true;
    public boolean soundOnBlocked = true;

    public boolean blockUndercutPercentage = true;
    public double maxBuyOrderUndercut = 15.0;
    public double maxSellOfferUndercut = 15.0;

    public boolean blockUndercutOfOpposing = true;

    public boolean warnInstantBuySpend = true;
    public double instantBuyWarningThreshold = DEFAULT_INSTANT_BUY_WARNING_THRESHOLD;

    public Option.Builder<Boolean> createEnabledOption() {
        return Option
            .<Boolean>createBuilder()
            .name(Component.literal("Enable Order Protection"))
            .description(ConfigUi.createDescription(() -> ConfigUi.paragraphs(
                ConfigUi.text(
                    "Block new orders that break one of the pricing rules below."),
                ConfigUi.note("Hold Ctrl while confirming to override a block."))))
            .binding(true, () -> this.enabled, val -> this.enabled = val)
            .controller(ConfigUi::createBooleanController);
    }

    public Option.Builder<Boolean> createShowChatMessageOption() {
        return Option
            .<Boolean>createBuilder()
            .name(Component.literal("Show Chat Messages"))
            .description(OptionDescription.of(Component.literal(
                "Explain in chat which safety rule blocked an order and which price caused the warning.")))
            .binding(true, () -> this.showChatMessage, val -> this.showChatMessage = val)
            .controller(ConfigUi::createBooleanController);
    }

    public Option.Builder<Boolean> createSoundOnBlockedOption() {
        return Option
            .<Boolean>createBuilder()
            .name(Component.literal("Play Blocked-Order Sound"))
            .description(OptionDescription.of(Component.literal(
                "Play a warning sound whenever Order Protection stops a submission.")))
            .binding(true, () -> this.soundOnBlocked, val -> this.soundOnBlocked = val)
            .controller(ConfigUi::createBooleanController);
    }

    public Option.Builder<Boolean> createBlockUndercutPercentageOption() {
        return Option
            .<Boolean>createBuilder()
            .name(Component.literal("Limit Price Undercutting"))
            .description(ConfigUi.createDescription(() -> ConfigUi.paragraphs(
                ConfigUi.text(
                    "Block buy orders that raise the best buy price too far, and sell offers that lower the best "
                        + "sell price too far. Set the percentage limits below."),
                ConfigUi.example(
                    "At a best price of 15M, a 100K change is about 0.67%. With a 15% limit, "
                        + "the blocked difference begins at 2.25M."),
                ConfigUi.note(
                    "A price improvement of 0.1 coins passes this percentage check. "
                        + "The instant-trade price rule still applies."))))
            .binding(
                true,
                () -> this.blockUndercutPercentage,
                val -> this.blockUndercutPercentage = val)
            .controller(ConfigUi::createBooleanController);
    }

    public Option.Builder<Double> createMaxBuyOrderUndercutOption() {
        return Option
            .<Double>createBuilder()
            .name(Component.literal("Maximum Buy-Order Increase (%)"))
            .description(ConfigUi.createDescription(() -> ConfigUi.paragraphs(
                ConfigUi.text(
                    "Block a buy order when it is this percentage or more above the best current buy-order price. "
                        + "A 0.1-coin increase passes this check."),
                ConfigUi.example(
                    "With a best price of 15M and a 5% limit, 15.75M or more is blocked."))))
            .binding(
                this.maxBuyOrderUndercut,
                () -> this.maxBuyOrderUndercut,
                val -> this.maxBuyOrderUndercut = val)
            .controller(opt -> DoubleSliderControllerBuilder
                .create(opt)
                .range(0.0, 100.0)
                .step(0.5));
    }

    public Option.Builder<Double> createMaxSellOfferUndercutOption() {
        return Option
            .<Double>createBuilder()
            .name(Component.literal("Maximum Sell-Offer Reduction (%)"))
            .description(ConfigUi.createDescription(() -> ConfigUi.paragraphs(
                ConfigUi.text(
                    "Block a sell offer when it is this percentage or more below the best current "
                        + "sell-offer price. A 0.1-coin reduction passes this check."),
                ConfigUi.example(
                    "With a best price of 15M and a 5% limit, 14.25M or less is blocked."))))
            .binding(
                this.maxSellOfferUndercut,
                () -> this.maxSellOfferUndercut,
                val -> this.maxSellOfferUndercut = val)
            .controller(opt -> DoubleSliderControllerBuilder
                .create(opt)
                .range(0.0, 100.0)
                .step(0.5));
    }

    public Option.Builder<Boolean> createBlockUndercutOfOpposingOption() {
        return Option
            .<Boolean>createBuilder()
            .name(Component.literal("Block Orders at Instant-Trade Prices"))
            .description(ConfigUi.createDescription(() -> ConfigUi.paragraphs(
                ConfigUi.text(
                    "Block buy orders priced at or above the best sell offer, and sell offers priced at or below "
                        + "the best buy order. Use an instant trade instead."),
                ConfigUi.example(
                    "If the best buy order is 100 and the best sell offer is 105, a sell offer of 100 or less "
                        + "and a buy order of 105 or more are blocked."))))
            .binding(
                true,
                () -> this.blockUndercutOfOpposing,
                val -> this.blockUndercutOfOpposing = val)
            .controller(ConfigUi::createBooleanController);
    }

    public Option.Builder<Boolean> createWarnInstantBuySpendOption() {
        return Option
            .<Boolean>createBuilder()
            .name(Component.literal("Guard Large Instant Buys"))
            .description(ConfigUi.createDescription(() -> ConfigUi.paragraphs(
                ConfigUi.text(
                    "Block single-product Bazaar instant buys whose live server-quoted total meets or exceeds "
                        + "your coin threshold."),
                ConfigUi.note("Hold Ctrl while clicking to override."))))
            .binding(true, () -> this.warnInstantBuySpend, val -> this.warnInstantBuySpend = val)
            .controller(ConfigUi::createBooleanController);
    }

    public Option.Builder<Double> createInstantBuyWarningThresholdOption() {
        return Option
            .<Double>createBuilder()
            .name(Component.literal("Instant-Buy Spend Limit (coins)"))
            .description(ConfigUi.createDescription(() -> ConfigUi.paragraphs(
                ConfigUi.text(
                    "Require holding Ctrl when an instant-buy slot's total cost is at or above this many coins."),
                ConfigUi.example("10000000 blocks instant buys of 10M coins or more until you hold Ctrl."))))
            .binding(
                DEFAULT_INSTANT_BUY_WARNING_THRESHOLD,
                () -> Math.max(1.0, this.instantBuyWarningThreshold),
                val -> this.instantBuyWarningThreshold = Math.max(1.0, val))
            .controller(opt -> DoubleFieldControllerBuilder.create(opt).min(1.0));
    }

    public OptionGroup createGroup() {
        var undercutGroup = new OptionGrouping(this.createBlockUndercutPercentageOption()).addOptions(
            this.createMaxSellOfferUndercutOption(),
            this.createMaxBuyOrderUndercutOption());

        var instantBuyGroup = new OptionGrouping(this.createWarnInstantBuySpendOption()).addOptions(
            this.createInstantBuyWarningThresholdOption());

        var rootGroup = new OptionGrouping(this.createEnabledOption())
            .addOptions(
                this.createShowChatMessageOption(),
                this.createSoundOnBlockedOption(),
                this.createBlockUndercutOfOpposingOption())
            .addSubgroups(undercutGroup, instantBuyGroup);

        return OptionGroup
            .createBuilder()
            .name(Component.literal("Order Protection"))
            .description(ConfigUi.createDescription(
                "Catch pricing mistakes before you submit an order to the Bazaar.",
                ConfigImages.OrderProtection))
            .options(rootGroup.build())
            .collapsed(true)
            .build();
    }
}
