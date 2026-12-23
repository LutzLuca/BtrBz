package com.github.lutzluca.btrbz.core.orderdisplay;

import com.github.lutzluca.btrbz.core.config.ConfigImages;
import com.github.lutzluca.btrbz.core.config.ConfigUi;
import com.github.lutzluca.btrbz.core.config.OptionGrouping;
import dev.isxander.yacl3.api.OptionGroup;
import net.minecraft.network.chat.Component;

public class OrderListTooltipConfig {
    public boolean enabled = true;
    public boolean showStatus = true;
    public boolean showQueue = true;
    public boolean showPrices = true;
    public boolean showOnlyWhenUndercut = false;

    public OptionGroup createGroup(Runnable invalidateCache) {
        var enabledOption = ConfigUi.booleanOption(
            "Enable Tracked Orders Tooltips",
            true,
            () -> this.enabled,
            val -> {
                this.enabled = val;
                invalidateCache.run();
            },
            "Show order status and market details when you hover a row in the Tracked Orders widget.");

        var pricesGroup = new OptionGrouping(
            OrderItemTooltipConfig.pricesOption(
                true, () -> this.showPrices, val -> this.showPrices = val, invalidateCache))
                    .addOptions(OrderItemTooltipConfig.onlyWhenUndercutOption(
                        false, () -> this.showOnlyWhenUndercut, val -> this.showOnlyWhenUndercut = val,
                        invalidateCache));

        var root = new OptionGrouping(enabledOption)
            .addOptions(
                OrderItemTooltipConfig.statusOption(() -> this.showStatus, val -> this.showStatus = val,
                    invalidateCache),
                OrderItemTooltipConfig.queueOption(() -> this.showQueue, val -> this.showQueue = val, invalidateCache))
            .addSubgroups(pricesGroup);

        return OptionGroup.createBuilder()
            .name(Component.literal("Tracked Orders Tooltips"))
            .description(ConfigUi.createDescription(
                "Choose which status, estimated queue, and market details appear when hovering entries in the "
                    + "Tracked Orders widget.",
                ConfigImages.TrackedOrderTooltips))
            .options(root.build())
            .collapsed(true)
            .build();
    }
}
