package com.github.lutzluca.btrbz.core.orderbook;

import com.github.lutzluca.btrbz.core.config.ConfigImages;
import com.github.lutzluca.btrbz.core.config.ConfigUi;
import dev.isxander.yacl3.api.Option;
import java.util.List;
import dev.isxander.yacl3.api.OptionGroup;
import dev.isxander.yacl3.api.controller.EnumControllerBuilder;
import dev.isxander.yacl3.config.v2.api.SerialEntry;
import net.minecraft.network.chat.Component;

public final class OrderBookHintConfig {
    @SerialEntry
    public Mode mode = Mode.Detailed;
    @SerialEntry
    public boolean showRemainingInNativeBook;
    @SerialEntry
    public boolean showRemainingInWidgetTooltips;

    public OptionGroup createGroup(Runnable hintsChanged) {
        var modeText = ConfigUi.paragraphs(
            ConfigUi
                .text("Mark prices where you have tracked orders in Order Book Price, Item Info, and Bazaar tooltips. "
                    + "Off hides these markers. Market prices and quantities stay visible."),
            ConfigUi.text("Highlight adds a vertical marker on matching prices in Order Book Price and Item Info. "
                + "Detailed also adds your order count. For example, 9 (2) means 9 orders at that price, "
                + "including 2 of yours."));
        var off = ConfigImages.OrderBookHintEmbeddedOff.description(modeText);
        var highlight = ConfigImages.OrderBookHintEmbeddedHighlight.description(modeText);
        var detailed = ConfigImages.OrderBookHintEmbeddedDetailed.description(modeText);
        var modeOption = Option.<Mode>createBuilder()
            .name(Component.literal("Hint Style"))
            .description(ConfigUi.createPreviewDescription(value -> switch (value) {
                case Off -> off;
                case Highlight -> highlight;
                case Detailed -> detailed;
            }))
            .binding(Mode.Detailed, () -> this.mode, value -> {
                this.mode = value;
                hintsChanged.run();
            })
            .controller(option -> EnumControllerBuilder.create(option).enumClass(Mode.class))
            .build();

        var nativeText = ConfigUi.paragraphs(
            ConfigUi
                .text("Show your order count and unfilled items below matching prices in Bazaar order-book tooltips. "
                    + "When off, show only your order count in parentheses. Hint Style must be Highlight or Detailed."),
            ConfigUi.note(
                "Unfilled item counts come from the last time BtrBz read your Orders menu. They may be out of date."));
        var compact = ConfigImages.OrderBookHintNativeCompact.description(nativeText);
        var remaining = ConfigImages.OrderBookHintNativeRemaining.description(nativeText);
        var nativeOption = Option.<Boolean>createBuilder()
            .name(Component.literal("Show Remaining Items in Native Order Book"))
            .description(ConfigUi.createPreviewDescription(value -> value ? remaining : compact))
            .binding(false, () -> this.showRemainingInNativeBook, value -> this.showRemainingInNativeBook = value)
            .controller(ConfigUi::createBooleanController)
            .build();

        var tooltipText = ConfigUi.paragraphs(
            ConfigUi.text("Show your estimated unfilled items when you hover a price containing your orders in "
                + "Order Book Price or Item Info. Requires Detailed hint style."),
            ConfigUi.note(
                "Unfilled item counts come from the last time BtrBz read your Orders menu. They may be out of date."));
        var countTooltip = ConfigImages.OrderBookHintTooltipCompact.description(tooltipText);
        var remainingTooltip = ConfigImages.OrderBookHintTooltipRemaining.description(tooltipText);
        var tooltipOption = Option.<Boolean>createBuilder()
            .name(Component.literal("Show Remaining Items in Widget Tooltips"))
            .description(ConfigUi.createPreviewDescription(value -> value ? remainingTooltip : countTooltip))
            .binding(false, () -> this.showRemainingInWidgetTooltips, value -> {
                this.showRemainingInWidgetTooltips = value;
                hintsChanged.run();
            })
            .controller(ConfigUi::createBooleanController)
            .build();

        return OptionGroup.createBuilder().name(Component.literal("Order Book Hints"))
            .options(List.of(modeOption, nativeOption, tooltipOption)).collapsed(true).build();
    }

    public enum Mode {
        Off,
        Highlight,
        Detailed
    }
}
