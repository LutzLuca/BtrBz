package com.github.lutzluca.btrbz.core.widgets.orderbook;

import com.github.lutzluca.btrbz.compat.mc.InputCompat;
import com.github.lutzluca.btrbz.compat.mc.TextCompat;
import com.github.lutzluca.btrbz.core.ui.TextRenderRevision;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiScrollView;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.data.BazaarWidgetViewData;
import com.github.lutzluca.btrbz.core.widgets.data.BazaarWidgetViewData.OrderSide;
import com.github.lutzluca.btrbz.core.widgets.orderbook.OrderBookDepth.Level;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetTooltips;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ARGB;
import net.minecraft.util.FormattedCharSequence;

/** Retained price, quantity, optional order count and depth for one exact level. */
final class OrderBookRow extends UiNode {
    static final int MARKER_WIDTH = 0;
    static final int MARKER_GAP = 0;

    private final TextCompat.RetainedRow text = new TextCompat.RetainedRow();
    private final UiScrollView viewport;
    private final boolean wholeRowClickable;
    private Level level;
    private OrderBookColumns columns = new OrderBookColumns(1, 1, 1, 0, 0, false, 0, 0);
    private Consumer<OrderBookAction> actions = _ -> {};
    private FormattedCharSequence price = FormattedCharSequence.EMPTY;
    private FormattedCharSequence quantity = FormattedCharSequence.EMPTY;
    private FormattedCharSequence orders = FormattedCharSequence.EMPTY;
    private FormattedCharSequence depth = FormattedCharSequence.EMPTY;
    private int priceWidth;
    private int quantityWidth;
    private int ordersWidth;
    private int depthWidth;
    private long cachedWidthRevision = -1;
    private long maximum;
    private boolean hoverSuppressed;
    private boolean bestLevel;

    OrderBookRow(Level level, UiScrollView viewport, boolean wholeRowClickable) {
        this.level = level;
        this.viewport = viewport;
        this.wholeRowClickable = wholeRowClickable;
        if (wholeRowClickable) {
            this.cursor(CursorTypes.POINTING_HAND);
        }
    }

    void update(
        Level level,
        OrderBookColumns columns,
        long maximum,
        int height,
        List<Component> tooltip,
        Consumer<OrderBookAction> actions,
        boolean bestLevel
    ) {
        this.level = level;
        this.columns = columns;
        this.maximum = maximum;
        this.actions = actions;
        this.bestLevel = bestLevel;

        var side = level.entry().side();
        int priceColor = this.priceColor(side);
        this.price = Component.literal(level.entry().priceText())
            .withStyle(UiStyles.color(priceColor)).getVisualOrderText();
        this.quantity = Component.literal(level.entry().quantityText()).getVisualOrderText();

        var orderText = Component.literal(level.orderCountText()).withStyle(UiStyles.muted());
        var hint = level.hint().filter(OrderBookDepth.Hint::detailed);
        if (hint.isPresent()) {
            int count = hint.orElseThrow().orders().count();
            orderText.append(Component.literal(" (" + count + ")")
                .withStyle(UiStyles.color(UiTokens.colors().matched())));
        }
        this.orders = orderText.getVisualOrderText();

        this.depth = Component.literal(level.depthText()).getVisualOrderText();
        this.cachedWidthRevision = -1;
        this.tooltip(WidgetTooltips.wrapped(tooltip));
        this.sizing(UiSizing.fill(100), UiSizing.fixed(height));
    }

    static List<Component> priceTooltip(Level level, boolean showTotal) {
        var entry = level.entry();
        var tooltip = new ArrayList<Component>();
        tooltip.add(Component.literal(entry.quantityText()).withStyle(UiStyles.quantity())
            .append(Component.literal(entry.quantity() == 1 ? " item at " : " items at ").withStyle(UiStyles.label()))
            .append(Component.literal(entry.priceText()).withStyle(UiStyles.money()))
            .append(Component.literal(" coins").withStyle(UiStyles.label())));
        tooltip.add(Component.literal(level.ordersText()).withStyle(UiStyles.muted()));
        if (showTotal) {
            tooltip.add(Component.literal("Total: ").withStyle(UiStyles.label())
                .append(Component.literal(level.boundText(OrderBookDepthTable.DepthMode.Cumulative))
                    .withStyle(UiStyles.quantity())));
        }

        var hint = level.hint().filter(OrderBookDepth.Hint::detailed);
        if (hint.isEmpty()) {
            return tooltip;
        }

        var details = hint.orElseThrow();
        tooltip.add(Component.empty());
        tooltip.add(Component.literal("Your orders: ").withStyle(UiStyles.heading())
            .append(Component.literal(String.valueOf(details.orders().count())).withStyle(UiStyles.primary())));
        if (details.showRemaining()) {
            var remaining = details.orders().remaining();
            String amount = remaining.isPresent()
                ? "~" + BazaarWidgetViewData.formatInt(remaining.getAsLong())
                    + (remaining.getAsLong() == 1 ? " item" : " items")
                : "Unknown";
            tooltip.add(Component.literal("Unfilled: ").withStyle(UiStyles.label())
                .append(Component.literal(amount).withStyle(UiStyles.primary())));
        }
        return tooltip;
    }

    Level level() {
        return this.level;
    }

    void suppressHover(boolean suppressed) {
        this.hoverSuppressed = suppressed;
    }

    private boolean overPrice(double localX) {
        int start = this.columns.priceX(this.level.entry().side());
        return localX >= start && localX < start + this.columns.priceWidth();
    }

    private static int barFillColor(OrderSide side) {
        return UiTokens.withAlpha(UiStyles.argb(side.role()), 0.30);
    }

    @Override
    public boolean canFocus() {
        return false;
    }

    @Override
    public boolean onMouseDown(MouseButtonEvent click, boolean doubled) {
        if (!InputCompat.isPrimaryClick(click) || this.viewport.thumbCaptured()) {
            return false;
        }
        double localX = click.x() - this.x;
        double localY = click.y() - this.y;
        if (localY >= 0 && localY < this.height && (this.wholeRowClickable || this.overPrice(localX))) {
            this.actions.accept(new OrderBookAction.SelectPrice(this.level.entry().price(), click.hasControlDown()));
            return true;
        }
        return false;
    }

    @Override
    public boolean shouldDrawTooltip(double mouseX, double mouseY) {
        return !this.hoverSuppressed && this.isInBoundingBox(mouseX, mouseY);
    }

    @Override
    public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
        if (!this.visible) {
            return;
        }
        var colors = UiTokens.colors();
        var side = this.level.entry().side();
        boolean rightEdgePrice = this.columns.isRightEdgePrice(side);
        boolean hovered = !this.hoverSuppressed && this.isInBoundingBox(mouseX, mouseY);
        if (hovered) {
            graphics.fill(this.x, this.y, this.x + this.width, this.y + this.height, colors.rowHover());
        }
        super.draw(graphics, mouseX, mouseY, partialTick, delta);

        int sideColor = side == OrderSide.Buy ? colors.buyOrder() : colors.sellOffer();
        if (this.columns.hasDepth()) {
            int laneWidth = this.columns.barWidth();
            int laneX = this.x + this.columns.barX(side);
            int barY = this.y + 1;
            int barBottom = this.y + this.height - 1;
            graphics.fill(laneX, barY, laneX + laneWidth, barBottom,
                UiTokens.withAlpha(colors.border(), 0.14));
            int fill = (int) Math.round(laneWidth * this.level.fillFraction(this.maximum));
            if (fill > 0) {
                int fillX = side == OrderSide.Buy ? laneX + laneWidth - fill : laneX;
                graphics.fill(fillX, barY, fillX + fill, barBottom, barFillColor(side));
                int edgeX = side == OrderSide.Buy ? fillX : fillX + fill - 1;
                graphics.fill(edgeX, barY, edgeX + 1, barBottom, UiTokens.withAlpha(sideColor, 0.55));
            }
        } else if (this.maximum > 0) {
            int fill = (int) Math.round(this.width * this.level.fillFraction(this.maximum));
            if (fill > 0) {
                int fillX = rightEdgePrice ? this.x : this.x + this.width - fill;
                graphics.fill(
                    fillX, this.y, fillX + fill, this.y + this.height,
                    UiTokens.withAlpha(sideColor, this.bestLevel ? 0.16 : 0.10));
            }
        }

        if (this.level.hint().isPresent()) {
            graphics.fill(
                this.x, this.y, this.x + this.width, this.y + this.height,
                UiTokens.withAlpha(colors.matched(), 0.14));
            int railX = rightEdgePrice ? this.x + this.width - 2 : this.x;
            graphics.fill(railX, this.y + 1, railX + 2, this.y + this.height - 1, colors.matched());
        }

        var font = Minecraft.getInstance().font;
        long revision = TextRenderRevision.current();
        if (this.cachedWidthRevision != revision) {
            this.cachedWidthRevision = revision;
            this.priceWidth = font.width(this.price);
            this.quantityWidth = font.width(this.quantity);
            this.ordersWidth = font.width(this.orders);
            this.depthWidth = font.width(this.depth);
        }
        int priceX = this.columns.priceTextX(side, this.priceWidth);
        int quantityX = this.columns.quantityTextX(side, this.quantityWidth);
        int ordersX = this.columns.ordersTextX(side, this.ordersWidth);
        int depthX = this.columns.totalTextX(side, this.depthWidth);
        int middleY = this.y + (this.height - font.lineHeight) / 2;
        int priceColor = this.priceColor(side);
        this.text.begin();
        this.text.draw(graphics, font, this.price, this.x + priceX, middleY, priceColor, false);
        if (hovered && this.overPrice(mouseX - this.x)) {
            graphics.fill(this.x + priceX, middleY + font.lineHeight,
                this.x + priceX + this.priceWidth, middleY + font.lineHeight + 1,
                priceColor);
        }
        this.text.draw(graphics, font, this.quantity, this.x + quantityX, middleY,
            colors.textPrimary(), this.columns.quantityBar());
        if (this.columns.hasOrders()) {
            this.text.draw(graphics, font, this.orders, this.x + ordersX, middleY,
                colors.textMuted(), false);
        }
        if (this.columns.hasTotal()) {
            this.text.draw(graphics, font, this.depth, this.x + depthX, middleY, colors.textPrimary(),
                true);
        }
    }

    private int priceColor(OrderSide side) {
        var colors = UiTokens.colors();
        int sideColor = side == OrderSide.Buy ? colors.buyOrder() : colors.sellOffer();
        if (this.bestLevel) {
            return sideColor;
        }
        return ARGB.srgbLerp(0.74F, ARGB.opaque(colors.textPrimary()), ARGB.opaque(sideColor));
    }
}
