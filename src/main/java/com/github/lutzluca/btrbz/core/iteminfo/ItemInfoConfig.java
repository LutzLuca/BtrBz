package com.github.lutzluca.btrbz.core.iteminfo;

import com.github.lutzluca.btrbz.core.config.ConfigImages;
import com.github.lutzluca.btrbz.core.config.ConfigUi;
import com.github.lutzluca.btrbz.core.config.OptionGrouping;
import com.github.lutzluca.btrbz.core.widgets.orderbook.OrderBookDepthTable;
import dev.isxander.yacl3.api.Option;
import dev.isxander.yacl3.api.OptionGroup;
import dev.isxander.yacl3.api.controller.EnumControllerBuilder;
import dev.isxander.yacl3.config.v2.api.SerialEntry;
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
    public OrderBookDepthTable.DepthMode depth = OrderBookDepthTable.DepthMode.Hidden;
    @SerialEntry
    public boolean showOrders = true;
    @SerialEntry
    public boolean showDepthQuote = true;
    @SerialEntry
    public int quoteQuantity = 64;

    public OptionGroup createGroup() {
        var enabledBuilder = Option.<Boolean>createBuilder()
            .name(Component.literal("Enable Item Info"))
            .description(ConfigImages.ItemInfo.description(Component.literal(
                "Inspect live order books and Coflnet price history via the hover keybind, "
                    + "Bazaar slot button, Alerts, or /btrbz info.")))
            .binding(true, () -> this.enabled, value -> this.enabled = value)
            .controller(ConfigUi::createBooleanController);

        var depthQuoteBuilder = Option.<Boolean>createBuilder()
            .name(Component.literal("Show Quantity Quote"))
            .description(ConfigImages.ItemInfoQuote.description(Component.literal(
                "Estimate the cost to instantly buy or proceeds from selling a quantity across multiple price levels, "
                    + "including tax, depth shortfalls, and NPC sell value. "
                    + "You can also toggle Quote directly in Item Info.")))
            .binding(true, () -> this.showDepthQuote, value -> this.showDepthQuote = value)
            .controller(ConfigUi::createBooleanController);

        var rangeBuilder = Option.<HistoryRange>createBuilder()
            .name(Component.literal("Default History Range"))
            .description(ConfigImages.ItemInfo.description(Component.literal(
                "Preset time window selected when opening Item Info history.")))
            .binding(HistoryRange.Week, () -> this.range, value -> this.range = value)
            .controller(option -> EnumControllerBuilder.create(option)
                .enumClass(HistoryRange.class)
                .formatValue(range -> Component.literal(range.label())));

        var options = new OptionGrouping(enabledBuilder)
            .addOptions(depthQuoteBuilder, rangeBuilder)
            .build();

        return OptionGroup.createBuilder()
            .name(Component.literal("Item Info"))
            .description(ConfigImages.ItemInfo.description(Component.literal(
                "Inspect live Bazaar prices, estimate trades for a quantity, and explore Coflnet price history. "
                    + "Open Item Info with the hover keybind or /btrbz info.")))
            .options(options)
            .collapsed(true)
            .build();
    }
}
