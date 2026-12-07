package com.github.lutzluca.btrbz.core.iteminfo;

import com.github.lutzluca.btrbz.core.appearance.UiPalette;
import com.github.lutzluca.btrbz.core.iteminfo.charts.ChartScale;
import com.github.lutzluca.btrbz.core.ui.UiComponents;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.UiSurfaces;
import com.github.lutzluca.btrbz.data.LiveProductSnapshot;
import io.wispforest.owo.ui.component.LabelComponent;
import io.wispforest.owo.ui.container.FlowLayout;
import io.wispforest.owo.ui.container.UIContainers;
import io.wispforest.owo.ui.core.Insets;
import io.wispforest.owo.ui.core.Sizing;
import io.wispforest.owo.ui.core.VerticalAlignment;
import java.util.Locale;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Compact single-band live quote strip aligned with BtrBz's order-side color semantics.
 *
 * <p>Buy orders (instant sell) use {@code palette.buy()} and sell offers (instant buy) use
 * {@code palette.sell()}, matching both the Order Book table and the History price chart.
 */
final class LiveQuoteStrip extends FlowLayout {
    private final LabelComponent buyHeader = UiComponents.label("Buy orders (instant sell)",
        UiStyles.palette().textMuted());
    private final LabelComponent sellHeader = UiComponents.label("Sell offers (instant buy)",
        UiStyles.palette().textMuted());
    private final LabelComponent buyOrders = UiComponents.boldLabel("", UiStyles.palette().buy());
    private final LabelComponent sellOffers = UiComponents.boldLabel("", UiStyles.palette().sell());
    private final LabelComponent spread = UiComponents.boldLabel("", UiStyles.palette().textPrimary());

    LiveQuoteStrip() {
        super(Sizing.fill(100), Sizing.content(), Algorithm.HORIZONTAL);
        this.padding(Insets.of(4, 4, 10, 10));
        this.gap(10);
        this.verticalAlignment(VerticalAlignment.CENTER);
        this.surface((graphics, component) -> {
            var palette = UiStyles.palette();
            int bg = UiPalette.blend(palette.surface(), palette.surfaceRaised(), 0.72);
            UiSurfaces.drawRoundedPanel(graphics, component.x(), component.y(),
                component.width(), component.height(), bg, 4);
        });

        this.child(column(this.buyHeader, this.buyOrders,
            "Highest open buy order (instant sell price)."));
        this.child(divider());
        this.child(column(this.sellHeader, this.sellOffers,
            "Lowest open sell offer (instant buy price)."));
        this.child(divider());
        this.child(column(UiComponents.label("Spread", UiStyles.palette().textMuted()), this.spread,
            "Lowest sell offer minus highest buy order."));
    }

    void update(@Nullable LiveProductSnapshot live, boolean compact) {
        var palette = UiStyles.palette();
        this.buyHeader.text(Component.literal(compact ? "Buy orders" : "Buy orders (instant sell)")
            .withStyle(UiStyles.color(palette.textMuted())));
        this.sellHeader.text(Component.literal(compact ? "Sell offers" : "Sell offers (instant buy)")
            .withStyle(UiStyles.color(palette.textMuted())));

        Double buyOrderPrice = live == null ? null : live.highestBuyOrderPrice().orElse(null);
        Double sellOfferPrice = live == null ? null : live.lowestSellOfferPrice().orElse(null);
        Double spreadValue = live == null ? null : live.spread().orElse(null);

        this.buyOrders.text(priceComponent(buyOrderPrice, palette.buy(), "", palette.textSecondary()));
        this.sellOffers.text(priceComponent(sellOfferPrice, palette.sell(), "", palette.textSecondary()));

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

    private static FlowLayout column(LabelComponent title, LabelComponent value, String description) {
        var col = UIContainers.verticalFlow(Sizing.expand(33), Sizing.content());
        col.gap(2);
        value.horizontalSizing(Sizing.fill(100));
        col.child(title);
        col.child(value);
        col.tooltip(Component.literal(description));
        return col;
    }

    private static FlowLayout divider() {
        var line = UIContainers.verticalFlow(Sizing.fixed(1), Sizing.fixed(20));
        line.surface((graphics, component) -> graphics.fill(
            component.x(), component.y(), component.x() + 1, component.y() + component.height(),
            UiPalette.alpha(UiStyles.palette().outline(), 0.45)));
        return line;
    }
}
