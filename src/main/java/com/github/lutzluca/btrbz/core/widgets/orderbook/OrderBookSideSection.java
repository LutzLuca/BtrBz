package com.github.lutzluca.btrbz.core.widgets.orderbook;

import com.github.lutzluca.btrbz.compat.mc.TextCompat;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.kit.RetainedRows;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiInsets;
import com.github.lutzluca.btrbz.core.ui.kit.UiLabel;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiScrollView;
import com.github.lutzluca.btrbz.core.ui.kit.UiSize;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.data.BazaarWidgetViewData.OrderSide;
import com.github.lutzluca.btrbz.core.widgets.orderbook.OrderBookDepth.Level;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetLayoutTokens;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetTooltips;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;

/** Shared buy/sell side panel (headers, retained rows, scroll viewport, and hover suppression). */
final class OrderBookSideSection extends UiNode {
    private final Headers headers;
    private final UiFlow rowFlow = UiFlow.vertical(UiSizing.fill(100), UiSizing.content())
        .gap(WidgetLayoutTokens.LIST_GAP);
    private final UiScrollView scroller;
    private final RetainedRows<Long, OrderBookRow> retainedRows = new RetainedRows<>();
    private final UiLabel empty;
    private final List<UiNode> children;
    private final boolean compactRows;

    private List<OrderBookRow> rows = List.of();
    private @Nullable Level hoveredLevel;

    OrderBookSideSection(
        OrderSide side,
        int inset,
        int scrollbarThickness,
        int scrollbarColor,
        boolean compactRows,
        boolean depthHeader
    ) {
        this.compactRows = compactRows;
        this.headers = new Headers(side, inset, depthHeader, compactRows);
        this.scroller = new UiScrollView(UiSizing.fill(100), UiSizing.fixed(1), this.rowFlow)
            .scrollbarThickness(scrollbarThickness)
            .scrollbarColor(scrollbarColor);
        this.empty = new UiLabel(
            Component.literal(side == OrderSide.Buy ? "No buy orders" : "No sell offers"),
            UiTokens.colors().textMuted());
        this.empty.margins(UiInsets.of(0, 0, inset, 0));
        this.children = List.of(this.headers, this.scroller);
        this.attachChild(this.headers);
        this.attachChild(this.scroller);
        this.sizing(UiSizing.fixed(1), UiSizing.fixed(1));
    }

    UiScrollView scroller() {
        return this.scroller;
    }

    @Nullable
    Level hoveredLevel() {
        return this.hoveredLevel;
    }

    void update(
        List<Level> levels,
        OrderBookColumns columns,
        long maximum,
        int rowHeight,
        int viewportHeight,
        int headerHeight,
        boolean showTitle,
        Function<Level, List<Component>> tooltipFactory,
        Consumer<OrderBookAction> actions
    ) {
        this.rows = this.retainedRows.reconcile(
            levels,
            level -> Double.doubleToLongBits(level.entry().price()),
            (level, _) -> new OrderBookRow(level, this.scroller, this.compactRows),
            (row, level, index) -> row.update(
                level, columns, maximum, rowHeight, tooltipFactory.apply(level), actions, index == 0));

        var listRows = new ArrayList<UiNode>(this.rows);
        if (levels.isEmpty()) {
            this.empty.verticalSizing(UiSizing.fixed(rowHeight));
            listRows.add(this.empty);
        }

        this.rowFlow.setChildren(listRows);
        this.scroller.verticalSizing(UiSizing.fixed(viewportHeight));
        this.headers.update(columns, headerHeight, showTitle);
        this.sizing(UiSizing.fixed(columns.width()), UiSizing.fixed(headerHeight + viewportHeight));
    }

    @Override
    public List<UiNode> children() {
        return this.children;
    }

    @Override
    protected void onLayout() {
        int headerH = this.headers.measure(UiSize.of(this.width, this.height)).height();
        this.headers.layout(this.x, this.y, this.width, headerH);
        this.scroller.layout(this.x, this.y + headerH, this.width, Math.max(0, this.height - headerH));
    }

    @Override
    public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
        if (!this.visible) {
            return;
        }
        boolean suppress = !this.scroller.isPointerInsideViewport(mouseX, mouseY)
            || this.scroller.thumbCaptured();
        this.hoveredLevel = null;
        double childY = suppress ? -10_000 : this.scroller.toChildY(mouseY);
        for (var row : this.rows) {
            row.suppressHover(suppress);
            if (!suppress && this.hoveredLevel == null && row.isInBoundingBox(mouseX, childY)) {
                this.hoveredLevel = row.level();
            }
        }
        super.draw(graphics, mouseX, mouseY, partialTick, delta);
        this.headers.draw(graphics, mouseX, mouseY, partialTick, delta);
        this.scroller.draw(graphics, mouseX, mouseY, partialTick, delta);
    }

    private static final class Headers extends UiNode {
        private final OrderSide side;
        private final int inset;
        private final boolean depthHeader;
        private final TextCompat.RetainedRow text = new TextCompat.RetainedRow();
        private final FormattedCharSequence title;
        private final FormattedCharSequence price = Component.literal("Price").getVisualOrderText();
        private final FormattedCharSequence quantity;
        private final FormattedCharSequence orders = Component.literal("Orders").getVisualOrderText();
        private final FormattedCharSequence total = Component.literal("Total").getVisualOrderText();
        private @Nullable OrderBookColumns columns;
        private boolean showTitle = true;

        private Headers(OrderSide side, int inset, boolean depthHeader, boolean compactRows) {
            this.side = side;
            this.inset = inset;
            this.depthHeader = depthHeader;
            this.quantity = Component.literal(compactRows ? "Qty" : "Quantity").getVisualOrderText();
            this.title = Component.literal(side == OrderSide.Buy ? "Buy orders" : "Sell offers")
                .getVisualOrderText();
        }

        private void update(OrderBookColumns columns, int height, boolean showTitle) {
            this.columns = columns;
            this.showTitle = showTitle;
            this.sizing(UiSizing.fill(100), UiSizing.fixed(height));
            if (this.depthHeader) {
                this.tooltip(WidgetTooltips.wrapped(columns.quantityBar()
                    ? "Quantity counts items at this exact price. Bars share one scale across all supplied levels."
                    : this.side == OrderSide.Buy
                        ? "Total counts items at this price or higher, including this level. Supplied levels only."
                        : "Total counts items at this price or cheaper, including this level. Supplied levels only."));
            }
        }

        @Override
        public boolean shouldDrawTooltip(double mouseX, double mouseY) {
            if (!this.depthHeader || this.columns == null) {
                return false;
            }
            int start = this.x + this.columns.barX(this.side);
            int width = this.columns.barWidth();
            return this.columns.hasDepth() && this.isInBoundingBox(mouseX, mouseY)
                && mouseY >= this.y + Minecraft.getInstance().font.lineHeight + 5
                && mouseX >= start
                && mouseX < start + width;
        }

        @Override
        public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
            if (!this.visible || this.columns == null) {
                return;
            }
            var font = Minecraft.getInstance().font;
            int headerY = this.depthHeader
                ? this.y + font.lineHeight + 5
                : this.y + (this.showTitle ? font.lineHeight + 1 : 0);
            int dividerOffset = this.depthHeader ? 3 : 2;
            graphics.fill(
                this.x + this.inset,
                this.y + this.height - dividerOffset,
                this.x + this.width - this.inset,
                this.y + this.height - dividerOffset + 1,
                OrderBookStyles.dividerColor());

            this.text.begin();
            if (this.showTitle) {
                int titleX = this.side == OrderSide.Buy ? this.inset : this.width - this.inset - font.width(this.title);
                this.text.draw(graphics, font, this.title, this.x + titleX, this.y,
                    UiStyles.argb(this.side.role()), false);
            }
            this.text.draw(graphics, font, this.price,
                this.x + this.columns.priceTextX(this.side, font.width(this.price)), headerY,
                UiTokens.colors().textSecondary(), false);
            this.text.draw(graphics, font, this.quantity,
                this.x + this.columns.quantityTextX(this.side, font.width(this.quantity)), headerY,
                UiTokens.colors().textSecondary(), false);
            if (this.columns.hasOrders()) {
                this.text.draw(graphics, font, this.orders,
                    this.x + this.columns.ordersTextX(this.side, font.width(this.orders)), headerY,
                    UiTokens.colors().textSecondary(), false);
            }
            if (this.columns.hasTotal()) {
                this.text.draw(graphics, font, this.total,
                    this.x + this.columns.totalTextX(this.side, font.width(this.total)), headerY,
                    UiTokens.colors().textSecondary(), false);
            }
        }
    }
}
