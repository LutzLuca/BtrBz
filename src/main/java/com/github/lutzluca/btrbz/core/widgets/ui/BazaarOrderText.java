package com.github.lutzluca.btrbz.core.widgets.ui;

import com.github.lutzluca.btrbz.compat.mc.TextCompat;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.UiText;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.data.BazaarWidgetViewData;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;

/** Shared order identity, market-position grammar, and 1/2-line order row text layout. */
public final class BazaarOrderText {
    private BazaarOrderText() {}

    public static Component headerTitleComponent(String title, int activeOrderCount) {
        return Component.literal(title).withStyle(UiStyles.heading())
            .append(Component.literal(" (" + activeOrderCount + ")").withStyle(UiStyles.muted()));
    }

    public static Component headerStatusComponent(BazaarWidgetViewData.OrdersData data) {
        if (data.filledOrderCount() <= 0) {
            return Component.empty();
        }
        return Component.literal(data.filledOrderCount() + " filled")
            .withStyle(UiStyles.color(UiStyles.palette().filled()));
    }

    public static Component orderIdentity(BazaarWidgetViewData.Order order) {
        return Component.literal(order.amountText()).withStyle(UiStyles.quantity())
            .append(Component.literal("x @ ").withStyle(UiStyles.label()))
            .append(Component.literal(order.unitPriceText()).withStyle(UiStyles.money()));
    }

    public static List<Component> marketPositionCandidates(
        BazaarWidgetViewData.Order order,
        boolean showQueue,
        boolean showUndercutGap
    ) {
        if (order.marketInfo().isEmpty()) {
            return List.of();
        }

        var market = order.marketInfo().orElseThrow();

        return switch (order.status()) {
            case Top, Unknown -> List.of();
            case Matched -> queueCandidates(market, showQueue);
            case Undercut -> undercutCandidates(market, showQueue, showUndercutGap);
        };
    }

    public static RowLayout computeRowLayout(
        Font font,
        int textLeft,
        int right,
        Component productName,
        BazaarWidgetViewData.OrderSide orderSide,
        BazaarWidgetViewData.OrderStatus orderStatus,
        @Nullable Component identity,
        List<Component> marketCandidates
    ) {
        var side = Component.literal(orderSide.label());
        var status = orderStatus == BazaarWidgetViewData.OrderStatus.Undercut
            ? Component.literal(orderStatus.label()).withStyle(ChatFormatting.BOLD)
            : Component.literal(orderStatus.label());
        int sideX = right - font.width(side);
        int statusX = sideX - WidgetLayoutTokens.ORDER_TEXT_GAP - font.width(status);

        int maxNameWidth = Math.max(0, statusX - WidgetLayoutTokens.ORDER_TEXT_GAP - textLeft);
        var displayName = productName;
        if (font.width(displayName) > maxNameWidth && displayName.getString().startsWith("Enchanted ")) {
            displayName = UiStyles.productName(displayName, true);
        }
        var productText = UiText.ellipsize(displayName, maxNameWidth);

        FormattedCharSequence identityText = null;
        FormattedCharSequence marketText = null;
        int marketX = right;
        if (identity != null) {
            var market = UiText.firstFittingText(
                marketCandidates,
                Math.max(0, right - textLeft - font.width(identity) - WidgetLayoutTokens.ORDER_TEXT_GAP));
            boolean hasMarket = !market.getString().isBlank();
            marketX = hasMarket ? right - font.width(market) : right;
            if (!identity.getString().isBlank()) {
                identityText = UiText.ellipsize(
                    identity,
                    Math.max(0, marketX - WidgetLayoutTokens.ORDER_TEXT_GAP - textLeft));
            }
            if (hasMarket) {
                marketText = market.getVisualOrderText();
            }
        }

        return new RowLayout(
            productText, textLeft,
            status.getVisualOrderText(), statusX,
            side.getVisualOrderText(), sideX,
            identityText,
            marketText, marketX);
    }

    public record RowLayout(
        FormattedCharSequence productName, int productX,
        FormattedCharSequence status, int statusX,
        FormattedCharSequence side, int sideX,
        @Nullable FormattedCharSequence identity,
        @Nullable FormattedCharSequence market, int marketX
    ) {
        public void draw(
            TextCompat.RetainedRow retainedText,
            GuiGraphicsExtractor graphics,
            Font font,
            int rowX,
            int firstY,
            int secondY,
            BazaarWidgetViewData.OrderSide orderSide,
            BazaarWidgetViewData.OrderStatus orderStatus
        ) {
            retainedText.begin();
            retainedText.draw(graphics, font, this.productName,
                rowX + this.productX, firstY, UiTokens.colors().textPrimary(), false);
            retainedText.draw(graphics, font, this.status,
                rowX + this.statusX, firstY, UiStyles.argb(orderStatus.role()), false);
            retainedText.draw(graphics, font, this.side,
                rowX + this.sideX, firstY, UiStyles.argb(orderSide.role()), false);

            if (this.identity != null) {
                retainedText.draw(graphics, font, this.identity,
                    rowX + this.productX, secondY, UiTokens.colors().textSecondary(), false);
            }
            if (this.market != null) {
                retainedText.draw(graphics, font, this.market,
                    rowX + this.marketX, secondY, UiTokens.colors().textSecondary(), false);
            }
        }
    }

    private static List<Component> undercutCandidates(
        BazaarWidgetViewData.MarketInfo market,
        boolean showQueue,
        boolean showGap
    ) {
        var queue = queueCandidates(market, showQueue);

        if (!showGap || market.priceDifference().isEmpty()) {
            return queue;
        }

        var gap = Component.literal("gap ").withStyle(UiStyles.label())
            .append(Component.literal(BazaarWidgetViewData.formatCompact(market.priceDifference().getAsDouble()))
                .withStyle(UiStyles.money()));
        var candidates = new ArrayList<Component>();

        for (var queueText : queue) {
            candidates.add(gap.copy().append(Component.literal("  ").withStyle(UiStyles.label())).append(queueText));
        }

        candidates.addAll(queue);
        candidates.add(gap);

        return List.copyOf(candidates);
    }

    private static List<Component> queueCandidates(
        BazaarWidgetViewData.MarketInfo market,
        boolean showQueue
    ) {
        if (!showQueue || market.itemsAhead().isEmpty()) {
            return List.of();
        }

        String items = BazaarWidgetViewData.formatCompact((double) market.itemsAhead().getAsLong());
        var candidates = new ArrayList<Component>();

        if (market.ordersAhead().isPresent()) {
            candidates.add(Component.literal("[").withStyle(UiStyles.label())
                .append(Component.literal(BazaarWidgetViewData.formatCompact(market.ordersAhead().getAsInt()))
                    .withStyle(UiStyles.quantity()))
                .append(Component.literal("/").withStyle(UiStyles.label()))
                .append(Component.literal(items).withStyle(UiStyles.quantity()))
                .append(Component.literal("]").withStyle(UiStyles.label())));
        }

        candidates.add(Component.literal("[").withStyle(UiStyles.label())
            .append(Component.literal(items).withStyle(UiStyles.quantity()))
            .append(Component.literal("]").withStyle(UiStyles.label())));

        return List.copyOf(candidates);
    }
}
