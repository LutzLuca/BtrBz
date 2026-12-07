package com.github.lutzluca.btrbz.core.iteminfo;

import com.github.lutzluca.btrbz.core.config.ConfigImages;
import com.github.lutzluca.btrbz.core.config.ConfigUi;
import com.github.lutzluca.btrbz.core.widgets.orderbook.OrderBookDepthTable;
import dev.isxander.yacl3.api.Option;
import dev.isxander.yacl3.api.OptionGroup;
import dev.isxander.yacl3.api.controller.EnumControllerBuilder;
import dev.isxander.yacl3.config.v2.api.SerialEntry;
import java.util.List;
import net.minecraft.network.chat.Component;

/** Persisted preferences for the unified Item Info screen. */
public final class ItemInfoConfig {
    @SerialEntry
    public boolean enabled = true;
    @SerialEntry
    public HistoryRange range = HistoryRange.Week;
    @SerialEntry
    public boolean showBuyOrders = true;
    @SerialEntry
    public boolean showSellOffers = true;
    @SerialEntry
    public boolean showVolume = false;
    @SerialEntry
    public VolumeMetric volumeMetric = VolumeMetric.MovingWeek;
    @SerialEntry
    public OrderBookDepthTable.DepthMode depth = OrderBookDepthTable.DepthMode.Cumulative;
    @SerialEntry
    public boolean showOrders = true;

    public OptionGroup createGroup() {
        var enabledOption = Option.<Boolean>createBuilder()
            .name(Component.literal("Enable Item Info"))
            .description(ConfigImages.ItemInfo.description(Component.literal(
                "Inspect live order books and Coflnet price history via the hover keybind, "
                    + "Bazaar slot button, Alerts, or /btrbz info.")))
            .binding(true, () -> this.enabled, value -> this.enabled = value)
            .controller(ConfigUi::createBooleanController)
            .build();

        var rangeOption = Option.<HistoryRange>createBuilder()
            .name(Component.literal("Default History Range"))
            .description(ConfigImages.ItemInfo.description(Component.literal(
                "Preset time window selected when opening Item Info history.")))
            .binding(HistoryRange.Week, () -> this.range, value -> this.range = value)
            .controller(option -> EnumControllerBuilder.create(option)
                .enumClass(HistoryRange.class)
                .formatValue(range -> Component.literal(range.label())))
            .build();

        return OptionGroup.createBuilder()
            .name(Component.literal("Item Info"))
            .options(List.of(enabledOption, rangeOption))
            .collapsed(true)
            .build();
    }
}
