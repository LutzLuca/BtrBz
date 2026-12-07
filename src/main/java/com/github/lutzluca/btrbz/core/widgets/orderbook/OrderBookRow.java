package com.github.lutzluca.btrbz.core.widgets.orderbook;

import com.github.lutzluca.btrbz.core.ui.RetainedTextRow;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.widgets.data.BazaarWidgetViewData.OrderSide;
import com.github.lutzluca.btrbz.core.widgets.data.BazaarWidgetViewData;
import com.github.lutzluca.btrbz.core.widgets.orderbook.OrderBookDepth.Level;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetTooltips;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetScrollListComponent;
import com.mojang.blaze3d.platform.InputConstants;
import io.wispforest.owo.ui.base.BaseUIComponent;
import io.wispforest.owo.ui.core.OwoUIGraphics;
import io.wispforest.owo.ui.core.Sizing;
import java.util.List;
import java.util.ArrayList;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ARGB;
import net.minecraft.util.FormattedCharSequence;

/** Retained price, quantity, optional order count and depth for one exact level. */
final class OrderBookRow extends BaseUIComponent {
    static final String MARKER = "►";
    static final int MARKER_GAP = 2;

    private final RetainedTextRow text = new RetainedTextRow();
    private final WidgetScrollListComponent viewport;
    private final boolean wholeRowClickable;
    private Level level;
    private OrderBookColumns columns = new OrderBookColumns(1, 1, 1, 0, 0, false, 0, 0);
    private Consumer<OrderBookAction> actions = _ -> {};
    private FormattedCharSequence marker = FormattedCharSequence.EMPTY;
    private FormattedCharSequence price = FormattedCharSequence.EMPTY;
    private FormattedCharSequence quantity = FormattedCharSequence.EMPTY;
    private FormattedCharSequence orders = FormattedCharSequence.EMPTY;
    private FormattedCharSequence depth = FormattedCharSequence.EMPTY;
    private long maximum;
    private boolean hoverSuppressed;
    private boolean bestLevel;

    OrderBookRow(Level level, WidgetScrollListComponent viewport, boolean wholeRowClickable) {
        this.level = level;
        this.viewport = viewport;
        this.wholeRowClickable = wholeRowClickable;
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
        this.marker = Component.literal(MARKER).withStyle(UiStyles.primary()).getVisualOrderText();
        this.price = Component.literal(level.entry().priceText())
            .withStyle(UiStyles.color(priceColor)).getVisualOrderText();
        this.quantity = Component.literal(level.entry().quantityText()).getVisualOrderText();

        var orderText = Component.literal(level.orderCountText()).withStyle(UiStyles.muted());
        var hint = level.hint().filter(OrderBookDepth.Hint::detailed);
        if (hint.isPresent()) {
            int count = hint.orElseThrow().orders().count();
            orderText.append(Component.literal(" (" + count + ")").withStyle(UiStyles.primary()));
        }
        this.orders = orderText.getVisualOrderText();

        this.depth = Component.literal(level.depthText()).getVisualOrderText();
        this.tooltip(WidgetTooltips.wrapped(tooltip));
        this.sizing(Sizing.fill(100), Sizing.fixed(height));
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

    void suppressHover(boolean suppressed) {
        this.hoverSuppressed = suppressed;
    }

    private boolean overPrice(double x) {
        int start = this.columns.priceX(this.level.entry().side());
        return x >= start && x < start + this.columns.priceWidth();
    }

    private static int barFillColor(OrderSide side) {
        return ARGB.srgbLerp(0.3F, ARGB.opaque(UiStyles.palette().panelBackground()), UiStyles.argb(side.role()));
    }

    @Override
    public boolean canFocus(FocusSource source) {
        return source == FocusSource.MOUSE_CLICK;
    }

    @Override
    public boolean onMouseDown(MouseButtonEvent click, boolean doubled) {
        if (click.button() == InputConstants.MOUSE_BUTTON_LEFT
            && this.viewport.isPointerInsideViewport(this.x + click.x(), this.y + click.y())
            && !this.viewport.scrollbarOwnsMouseCapture()
            && click.y() >= 0
            && click.y() < this.height
            && (this.wholeRowClickable || this.overPrice(click.x()))) {
            this.actions.accept(new OrderBookAction.SelectPrice(this.level.entry().price(), click.hasControlDown()));
            return true;
        }
        return super.onMouseDown(click, doubled);
    }

    @Override
    public boolean shouldDrawTooltip(double mouseX, double mouseY) {
        return !this.hoverSuppressed && this.isInBoundingBox(mouseX, mouseY);
    }

    @Override
    public void draw(OwoUIGraphics graphics, int mouseX, int mouseY, float partialTicks, float delta) {
        if (this.wholeRowClickable && !this.hoverSuppressed && this.isInBoundingBox(mouseX, mouseY)) {
            graphics.fill(this.x, this.y, this.x + this.width, this.y + this.height, UiStyles.palette().rowHover());
        }
        var side = this.level.entry().side();
        int laneWidth = this.columns.barWidth();
        if (this.columns.hasDepth()) {
            int laneX = this.x + this.columns.barX(side);
            int barY = this.y + 4;
            int barBottom = this.y + this.height - 4;
            graphics.fill(laneX, barY, laneX + laneWidth, barBottom, UiStyles.palette().progressTrack());
            int fill = (int) Math.round(laneWidth * this.level.fillFraction(this.maximum));
            int fillX = side == OrderSide.Buy ? laneX + laneWidth - fill : laneX;
            graphics.fill(fillX, barY, fillX + fill, barBottom, barFillColor(side));
        }

        var font = Minecraft.getInstance().font;
        int priceX = this.columns.priceTextX(side, font.width(this.price));
        int quantityX = this.columns.quantityTextX(side, font.width(this.quantity));
        int ordersX = this.columns.ordersTextX(side, font.width(this.orders));
        int depthX = this.columns.totalTextX(side, font.width(this.depth));
        int middleY = this.y + (this.height - font.lineHeight) / 2;
        int priceColor = this.priceColor(side);
        this.text.begin();
        if (this.level.hint().isPresent()) {
            this.text.draw(graphics, font, this.marker, this.x + priceX - font.width(this.marker) - MARKER_GAP,
                middleY, UiStyles.palette().textPrimary(), false);
        }
        this.text.draw(graphics, font, this.price, this.x + priceX, middleY, priceColor, false);
        if (!this.hoverSuppressed && this.isInBoundingBox(mouseX, mouseY) && this.overPrice(mouseX - this.x)) {
            graphics.fill(this.x + priceX, middleY + font.lineHeight,
                this.x + priceX + font.width(this.price), middleY + font.lineHeight + 1,
                priceColor);
        }
        this.text.draw(graphics, font, this.quantity, this.x + quantityX, middleY,
            UiStyles.palette().textPrimary(), this.columns.quantityBar());
        if (this.columns.hasOrders()) {
            this.text.draw(graphics, font, this.orders, this.x + ordersX, middleY,
                UiStyles.palette().textMuted(), false);
        }
        if (this.columns.hasTotal()) {
            this.text.draw(graphics, font, this.depth, this.x + depthX, middleY, UiStyles.palette().textPrimary(),
                true);
        }
    }

    private int priceColor(OrderSide side) {
        var palette = UiStyles.palette();
        int sideColor = side == OrderSide.Buy ? palette.buy() : palette.sell();
        if (this.bestLevel) {
            return sideColor;
        }
        return ARGB.srgbLerp(0.45F, ARGB.opaque(palette.textPrimary()), ARGB.opaque(sideColor));
    }
}
