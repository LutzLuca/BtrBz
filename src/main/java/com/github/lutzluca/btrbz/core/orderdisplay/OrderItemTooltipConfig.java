package com.github.lutzluca.btrbz.core.orderdisplay;

import com.github.lutzluca.btrbz.core.config.ConfigImages;
import com.github.lutzluca.btrbz.core.config.ConfigUi;
import com.github.lutzluca.btrbz.core.config.OptionGrouping;
import dev.isxander.yacl3.api.Option;
import dev.isxander.yacl3.api.OptionGroup;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;

public class OrderItemTooltipConfig {
    public boolean enabled = true;
    public boolean showStatus = true;
    public boolean showQueue = true;
    public boolean showPrices = false;
    public boolean showOnlyWhenUndercut = true;
    public boolean showEstimatedTime = false;

    static Option.Builder<Boolean> statusOption(
        Supplier<Boolean> getter,
        Consumer<Boolean> setter,
        Runnable invalidateCache
    ) {
        return ConfigUi.booleanOption(
            "Show Status",
            true,
            getter,
            val -> {
                setter.accept(val);
                invalidateCache.run();
            },
            "Show whether the order is top, matched at the best price, undercut, or currently unknown.");
    }

    static Option.Builder<Boolean> queueOption(
        Supplier<Boolean> getter,
        Consumer<Boolean> setter,
        Runnable invalidateCache
    ) {
        return ConfigUi.booleanOption(
            "Show Order Queue Estimate",
            true,
            getter,
            val -> {
                setter.accept(val);
                invalidateCache.run();
            },
            ConfigUi.createDescription(() -> ConfigUi.paragraphs(
                ConfigUi.text(
                    "When an order is undercut, show estimated competing orders and items ahead of it."),
                ConfigUi.note("This is an order-book estimate, not an exact queue position."))));
    }

    static Option.Builder<Boolean> pricesOption(
        boolean defaultValue,
        Supplier<Boolean> getter,
        Consumer<Boolean> setter,
        Runnable invalidateCache
    ) {
        return ConfigUi.booleanOption(
            "Show Current Prices",
            defaultValue,
            getter,
            val -> {
                setter.accept(val);
                invalidateCache.run();
            },
            "Show the best current buy-order and sell-offer prices for the product.");
    }

    static Option.Builder<Boolean> onlyWhenUndercutOption(
        boolean defaultValue,
        Supplier<Boolean> getter,
        Consumer<Boolean> setter,
        Runnable invalidateCache
    ) {
        return ConfigUi.booleanOption(
            "Only When Undercut",
            defaultValue,
            getter,
            val -> {
                setter.accept(val);
                invalidateCache.run();
            },
            ConfigUi.createDescription(() -> ConfigUi.paragraphs(
                ConfigUi.text("Hide current market prices unless the order is undercut."),
                ConfigUi.requires("Show Current Prices"))));
    }

    public OptionGroup createGroup(Runnable invalidateCache) {
        var enabledOption = ConfigUi.booleanOption(
            "Enable Order Item Tooltips",
            true,
            () -> this.enabled,
            val -> {
                this.enabled = val;
                invalidateCache.run();
            },
            "Add order status and market details to item tooltips on the Bazaar Orders page.");

        var estimatedTimeOption = ConfigUi.booleanOption(
            "Show Estimated Fill Time",
            false,
            () -> this.showEstimatedTime,
            val -> {
                this.showEstimatedTime = val;
                invalidateCache.run();
            },
            ConfigUi.createDescription(() -> ConfigUi.paragraphs(
                ConfigUi.text(
                    "Estimate how long a top-position order will take to fill, based on its unfilled items "
                        + "and the product's weekly trading volume."),
                ConfigUi.note(
                    "Prices and trading activity can change before the order fills. The estimate is a rough guide."))));

        var pricesGroup = new OptionGrouping(
            pricesOption(false, () -> this.showPrices, val -> this.showPrices = val, invalidateCache))
                .addOptions(onlyWhenUndercutOption(
                    true, () -> this.showOnlyWhenUndercut, val -> this.showOnlyWhenUndercut = val, invalidateCache));

        var root = new OptionGrouping(enabledOption)
            .addOptions(
                statusOption(() -> this.showStatus, val -> this.showStatus = val, invalidateCache),
                queueOption(() -> this.showQueue, val -> this.showQueue = val, invalidateCache),
                estimatedTimeOption)
            .addSubgroups(pricesGroup);

        return OptionGroup.createBuilder()
            .name(Component.literal("Order Item Tooltips"))
            .description(ConfigUi.createDescription(
                "Choose which status, estimated queue, market, and fill-time details appear when hovering an "
                    + "order item on the Bazaar Orders page.",
                ConfigImages.OrderTooltip))
            .options(root.build())
            .collapsed(true)
            .build();
    }
}
