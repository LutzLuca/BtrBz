package com.github.lutzluca.btrbz.core.iteminfo;

import com.github.lutzluca.btrbz.core.appearance.UiPalette;
import com.github.lutzluca.btrbz.core.iteminfo.charts.ChartScale;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.kit.UiAlign;
import com.github.lutzluca.btrbz.core.ui.kit.UiDivider;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiInsets;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitSurfaces;
import com.github.lutzluca.btrbz.core.ui.kit.UiLabel;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.data.LiveProductSnapshot;
import java.util.Locale;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Compact single-band live quote strip aligned with BtrBz's order-side color semantics.
 *
 * <p>Buy orders (instant sell) use {@code palette.buyOrder()} and sell offers (instant buy) use
 * {@code palette.sellOffer()}, matching both the Order Book table and the History price chart.
 */
final class LiveQuoteStrip extends UiFlow {
    private final UiLabel buyHeader = new UiLabel(Component.empty(), UiTokens.colors().textMuted());
    private final UiLabel sellHeader = new UiLabel(Component.empty(), UiTokens.colors().textMuted());
    private final UiLabel buyOrders = new UiLabel(Component.empty(), UiTokens.colors().buyOrder());
    private final UiLabel sellOffers = new UiLabel(Component.empty(), UiTokens.colors().sellOffer());
    private final UiLabel spread = new UiLabel(Component.empty(), UiTokens.colors().textPrimary());
    private final UiFlow buyColumn;
    private final UiNode buyDivider;
    private final UiNode spreadDivider;
    private final UiFlow spreadColumn;

    LiveQuoteStrip() {
        super(Axis.HORIZONTAL, UiSizing.fill(), UiSizing.content());
        this.padding(UiInsets.both(10, 4));
        this.gap(10);
        this.verticalAlignment(UiAlign.Vertical.CENTER);
        var colors = UiTokens.colors();
        int background = UiPalette.blend(colors.surface(), colors.surfaceRaised(), 0.72);
        this.surface(UiKitSurfaces.roundedPanel(background, 4));

        this.buyColumn = column(this.buyHeader, this.buyOrders,
            "Highest open buy order (instant sell price).");
        this.buyDivider = divider();
        this.spreadDivider = divider();
        this.spreadColumn = column(new UiLabel(Component.literal("Spread"), colors.textMuted()), this.spread,
            "Lowest sell offer minus highest buy order.");

        this.child(this.buyColumn);
        this.child(this.buyDivider);
        this.child(column(this.sellHeader, this.sellOffers,
            "Lowest open sell offer (instant buy price)."));
        this.child(this.spreadDivider);
        this.child(this.spreadColumn);
    }

    void update(@Nullable LiveProductSnapshot live, boolean allowSell, boolean compact) {
        var palette = UiTokens.colors();
        this.buyColumn.visible(allowSell);
        this.buyDivider.visible(allowSell);
        this.spreadDivider.visible(allowSell);
        this.spreadColumn.visible(allowSell);

        this.buyHeader.text(Component.literal(compact ? "Buy orders" : "Buy orders (instant sell)")
            .withStyle(UiStyles.color(palette.textMuted())));
        this.sellHeader.text(Component.literal(compact ? "Sell offers" : "Sell offers (instant buy)")
            .withStyle(UiStyles.color(palette.textMuted())));

        Double buyOrderPrice = live == null ? null : live.highestBuyOrderPrice().orElse(null);
        Double sellOfferPrice = live == null ? null : live.lowestSellOfferPrice().orElse(null);
        Double spreadValue = live == null ? null : live.spread().orElse(null);

        this.sellOffers.text(priceComponent(sellOfferPrice, palette.sellOffer(), "", palette.textSecondary()));
        if (!allowSell) {
            return;
        }
        this.buyOrders.text(priceComponent(buyOrderPrice, palette.buyOrder(), "", palette.textSecondary()));

        String pct = spreadValue == null || sellOfferPrice == null || sellOfferPrice <= 0
            ? ""
            : String.format(Locale.ROOT, "  %.1f%%", spreadValue / sellOfferPrice * 100.0);
        this.spread.text(priceComponent(spreadValue, palette.textPrimary(), compact ? "" : pct,
            palette.textSecondary()));
        this.spread.tooltip(Component.literal(pct.isEmpty()
            ? "Lowest sell offer minus highest buy order."
            : ChartScale.formatExactPrice(spreadValue) + " coins (" + pct.strip() + " of sell offer)"));
    }

    private static Component priceComponent(@Nullable Double value, int color, String detail, int detailColor) {
        var text = Component.literal(ChartScale.formatExactPrice(value))
            .withStyle(style -> style.withColor(color & 0xFFFFFF).withBold(true));
        if (!detail.isEmpty()) {
            text.append(Component.literal(detail).withStyle(UiStyles.color(detailColor)));
        }
        return text;
    }

    private static UiFlow column(UiLabel title, UiLabel value, String description) {
        var col = UiFlow.vertical(UiSizing.expand(), UiSizing.content());
        col.gap(2);
        value.horizontalSizing(UiSizing.fill());
        col.child(title);
        col.child(value);
        col.tooltip(Component.literal(description));
        return col;
    }

    private static UiNode divider() {
        return new UiDivider().sizing(UiSizing.fixed(1), UiSizing.fixed(20));
    }
}
