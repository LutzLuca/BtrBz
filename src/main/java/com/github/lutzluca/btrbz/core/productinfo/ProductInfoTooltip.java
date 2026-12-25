package com.github.lutzluca.btrbz.core.productinfo;

import com.github.lutzluca.btrbz.core.ui.PreviewProduct;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.data.npc.NpcItemCatalog;
import com.github.lutzluca.btrbz.utils.Utils;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.OptionalInt;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

public final class ProductInfoTooltip {

    private ProductInfoTooltip() {}

    /** Keeps the native item heading beside the exact price lines shown in Minecraft tooltips. */
    public static List<Component> preview() {
        var lines = new ArrayList<Component>();
        lines.add(PreviewProduct.EnchantedDiamond.nativeName());
        append(lines, new Prices(1_234.0, 1_200.0),
            new ProductInfoQuantity(ProductInfoQuantity.Source.ORDER, OptionalInt.of(640)), false);
        return List.copyOf(lines);
    }

    static void append(List<Component> lines, Prices prices, ProductInfoQuantity quantity, boolean shiftHeld) {
        if (!prices.showBuy() && !prices.showSell() && prices.npcSell() == null) {
            return;
        }
        lines.add(Component.empty());
        var hint = quantityHint(quantity, shiftHeld);
        if (hint != null) {
            lines.add(hint);
        }
        var count = quantity.count().orElse(1);
        var showTotal = shiftHeld && count > 1;
        var multiplier = showTotal ? count : 1;
        var detail = !showTotal
            ? PriceDetail.NONE
            : quantity.source() == ProductInfoQuantity.Source.ESSENCE_BALANCE
                ? PriceDetail.UNIT_PRICE
                : PriceDetail.QUANTITY;
        if (prices.showBuy()) {
            lines.add(priceText("Buy Price: ", prices.lowestSellOffer(), multiplier, detail));
        }
        if (prices.showSell()) {
            lines.add(priceText("Sell Price: ", prices.highestBuyOrder(), multiplier, detail));
        }
        if (prices.npcSell() != null) {
            lines.add(priceText("NPC Sell: ", prices.npcSell(), multiplier, detail));
        }
    }

    static void appendEssenceCost(List<Component> lines, Prices prices, int count) {
        lines.add(Component.empty());
        lines.add(Component.literal("Essence cost estimate").withStyle(UiStyles.label()));
        lines.add(priceText("Instant buy: ", prices.lowestSellOffer(), count, PriceDetail.UNIT_PRICE));
        lines.add(priceText("Buy order: ", prices.highestBuyOrder(), count, PriceDetail.UNIT_PRICE));
    }

    static void appendMuseumArmorSet(
        List<Component> lines,
        NpcItemCatalog.MuseumArmorSetValuation armorSet,
        boolean standaloneSection
    ) {
        if (armorSet.pricedPieces() <= 0) {
            return;
        }
        if (standaloneSection) {
            lines.add(Component.empty());
        }
        String pieceLabel = armorSet.hasAllPrices()
            ? armorSet.totalPieces() + " pcs"
            : armorSet.pricedPieces() + "/" + armorSet.totalPieces() + " pcs priced";
        var line = Component.literal("NPC Sell (Set, " + pieceLabel + "): ").withStyle(UiStyles.label())
            .append(UiStyles.coins(armorSet.totalNpcSellPrice()));
        lines.add(line);
    }

    private static @Nullable Component quantityHint(ProductInfoQuantity quantity, boolean shiftHeld) {
        var source = quantity.source();
        if (quantity.count().isEmpty()) {
            return Component.literal(source.unavailableLabel()).withStyle(UiStyles.muted());
        }
        var count = quantity.count().getAsInt();
        if (count <= 1) {
            return null;
        }
        var formattedCount = Utils.formatDecimal(count, 0, true);
        if (shiftHeld) {
            var detail = source == ProductInfoQuantity.Source.ORDER ? ", full order" : "";
            return Component.literal(source.totalLabel() + " (").withStyle(UiStyles.label())
                .append(Component.literal(formattedCount).withStyle(UiStyles.quantity()))
                .append(Component.literal(" " + source.unit() + detail + ")").withStyle(UiStyles.label()));
        }
        return Component.literal("Hold ").withStyle(UiStyles.muted())
            .append(Component.literal("SHIFT").withStyle(UiStyles.key()))
            .append(Component.literal(" for " + source.totalLabel().toLowerCase(Locale.ROOT) + " (")
                .withStyle(UiStyles.muted()))
            .append(Component.literal(formattedCount).withStyle(UiStyles.quantity()))
            .append(Component.literal(" " + source.unit() + ")").withStyle(UiStyles.muted()));
    }

    private static Component priceText(
        String label,
        @Nullable Double price,
        int count,
        PriceDetail detail
    ) {
        var text = Component.literal(label).withStyle(UiStyles.label());
        if (price == null) {
            return text.append(Component.literal("Not Available").withStyle(UiStyles.label()));
        }
        text.append(UiStyles.coins(price * count));
        if (detail == PriceDetail.QUANTITY) {
            text.append(Component.literal(" (").withStyle(UiStyles.muted()))
                .append(Component.literal(Utils.formatDecimal(count, 0, true)).withStyle(UiStyles.quantity()))
                .append(Component.literal("x)").withStyle(UiStyles.muted()));
        } else if (detail == PriceDetail.UNIT_PRICE) {
            text.append(Component.literal(" (" + Utils.formatDecimal(price, 1, true) + " each)")
                .withStyle(UiStyles.muted()));
        }
        return text;
    }

    record Prices(
        boolean showBuy,
        boolean showSell,
        @Nullable Double lowestSellOffer,
        @Nullable Double highestBuyOrder,
        @Nullable Double npcSell
    ) {
        Prices(@Nullable Double lowestSellOffer, @Nullable Double highestBuyOrder) {
            this(true, true, lowestSellOffer, highestBuyOrder, null);
        }

        static Prices npcOnly(double npcSell) {
            return new Prices(false, false, null, null, npcSell);
        }

        Prices withDisplay(boolean showBuyLine, boolean showSellLine, @Nullable Double npcSellPrice) {
            return new Prices(showBuyLine, showSellLine, this.lowestSellOffer, this.highestBuyOrder, npcSellPrice);
        }
    }

    private enum PriceDetail {
        NONE,
        QUANTITY,
        UNIT_PRICE
    }
}
