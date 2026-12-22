package com.github.lutzluca.btrbz.core.widgets.trackedorders;

import com.github.lutzluca.btrbz.compat.mc.TextCompat;
import com.github.lutzluca.btrbz.core.ui.TextRenderRevision;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.UiText;
import com.github.lutzluca.btrbz.core.ui.kit.UiItem;
import com.github.lutzluca.btrbz.core.ui.kit.UiKeyedList;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.ui.kit.UiMath;
import com.github.lutzluca.btrbz.core.widgets.data.BazaarWidgetViewData;
import com.github.lutzluca.btrbz.core.widgets.ui.BazaarOrderText;
import com.github.lutzluca.btrbz.core.widgets.ui.BazaarUi;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetLayoutTokens;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetTooltips;
import com.github.lutzluca.btrbz.data.OrderModels.TrackedOrderId;
import java.util.List;
import java.util.Objects;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;

/** Full-name tracked-order row with an optional, layout-stable live fill bar. */
final class BazaarTrackedOrderRowComponent extends UiNode {
    static final int STANDARD_HEIGHT = 26;
    static final int COMPACT_HEIGHT = 17;
    private static final int STANDARD_ICON_SIZE = 16;
    private static final int COMPACT_ICON_SIZE = 12;
    private static final int TEXT_GAP = WidgetLayoutTokens.ORDER_TEXT_GAP;
    private static final int STANDARD_PROGRESS_HEIGHT = 2;
    private static final int COMPACT_PROGRESS_HEIGHT = 1;

    private final UiKeyedList<TrackedOrderId, BazaarWidgetViewData.Order, BazaarTrackedOrderRowComponent> list;
    private @Nullable UiItem item;

    private BazaarWidgetViewData.Order order;
    private TrackedOrdersWidgetConfig options;
    private Component productName;
    private boolean interactive;
    private boolean reserveScrollbarSpace;

    private @Nullable BazaarWidgetViewData.Order lastOrder;
    private @Nullable TrackedOrdersWidgetConfig.Snapshot lastOptions;
    private boolean lastInteractive;
    private boolean lastReserveScrollbarSpace;
    private boolean initialized;

    private @Nullable DrawLayout drawLayout;
    private int drawLayoutWidth = -1;
    private long drawLayoutRevision = -1;

    private record DrawLayout(
        Component side, int sideX,
        Component status, int statusX,
        FormattedCharSequence productText,
        @Nullable FormattedCharSequence identityText,
        @Nullable Component marketText, int marketX
    ) {}

    private final TextCompat.RetainedRow retainedText = new TextCompat.RetainedRow();

    BazaarTrackedOrderRowComponent(
        UiKeyedList<TrackedOrderId, BazaarWidgetViewData.Order, BazaarTrackedOrderRowComponent> list,
        BazaarWidgetViewData.Order order,
        TrackedOrdersWidgetConfig options,
        List<Component> tooltip,
        boolean interactive,
        boolean reserveScrollbarSpace
    ) {
        this.list = list;
        this.sizing(UiSizing.fill(100), UiSizing.fixed(
            options.layout == TrackedOrdersWidgetConfig.TrackedLayout.Compact ? COMPACT_HEIGHT : STANDARD_HEIGHT));

        this.update(order, options, tooltip, interactive, reserveScrollbarSpace);
    }

    void update(
        BazaarWidgetViewData.Order order,
        TrackedOrdersWidgetConfig options,
        List<Component> tooltip,
        boolean interactive,
        boolean reserveScrollbarSpace
    ) {
        this.order = order;
        this.options = options;

        var optionsSnapshot = TrackedOrdersWidgetConfig.Snapshot.of(options);

        if (this.initialized
            && order == this.lastOrder
            && optionsSnapshot.equals(this.lastOptions)
            && interactive == this.lastInteractive
            && reserveScrollbarSpace == this.lastReserveScrollbarSpace) {
            return;
        }

        this.drawLayout = null;
        boolean layoutChanged = this.lastOptions == null || this.lastOptions.layout() != optionsSnapshot.layout();

        this.productName = UiStyles.productName(order.nativeName(), false);
        this.interactive = interactive;
        this.reserveScrollbarSpace = reserveScrollbarSpace;

        int iconSize = options.layout == TrackedOrdersWidgetConfig.TrackedLayout.Compact
            ? COMPACT_ICON_SIZE : STANDARD_ICON_SIZE;

        var previousItem = this.item;
        this.item = BazaarUi.reconcileItem(this.item, order.itemStack(), iconSize);
        if (this.item != previousItem) {
            if (this.item != null) {
                this.attachChild(this.item);
            }
            this.invalidateLayout();
        }

        if (layoutChanged) {
            this.verticalSizing(UiSizing.fixed(
                options.layout == TrackedOrdersWidgetConfig.TrackedLayout.Compact ? COMPACT_HEIGHT : STANDARD_HEIGHT));
        }

        this.tooltip(interactive ? WidgetTooltips.wrapped(tooltip) : List.of());

        this.initialized = true;
        this.lastOrder = order;
        this.lastOptions = optionsSnapshot;
        this.lastInteractive = interactive;
        this.lastReserveScrollbarSpace = reserveScrollbarSpace;
    }

    @Override
    protected void onLayout() {
        if (this.item == null) {
            return;
        }

        boolean compact = this.options.layout == TrackedOrdersWidgetConfig.TrackedLayout.Compact;
        int iconSize = compact ? COMPACT_ICON_SIZE : STANDARD_ICON_SIZE;
        int progressHeight = compact ? COMPACT_PROGRESS_HEIGHT : STANDARD_PROGRESS_HEIGHT;
        int iconX = this.x + WidgetLayoutTokens.ROW_HORIZONTAL_PADDING;

        this.itemComponent().layout(
            iconX,
            this.y + Math.max(0, (this.height - progressHeight - iconSize) / 2),
            iconSize,
            iconSize);
    }

    @Override
    public List<UiNode> children() {
        return this.item == null ? List.of() : List.of(this.itemComponent());
    }

    @Override
    public boolean shouldDrawTooltip(double mouseX, double mouseY) {
        return this.interactive
            && !this.list.isDragging()
            && !this.list.scrollbarCaptured()
            && super.shouldDrawTooltip(mouseX, mouseY);
    }

    @Override
    public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
        if (!this.visible) {
            return;
        }
        boolean dragged = this.order.id().equals(this.list.draggedKey());
        boolean hovered = this.interactive
            && !this.list.isDragging()
            && !this.list.scrollbarCaptured()
            && this.isInBoundingBox(mouseX, mouseY);

        if (hovered) {
            graphics.fill(this.x, this.y, this.x + this.width, this.y + this.height, UiTokens.colors().rowHover());
        }

        if (dragged) {
            graphics.fill(this.x, this.y, this.x + this.width, this.y + this.height, UiTokens.colors().rowSelected());
        } else if (this.order.status() == BazaarWidgetViewData.OrderStatus.Undercut) {
            graphics.fill(this.x, this.y + 1, this.x + 2, this.y + this.height - 1,
                UiTokens.colors().warning());
        }

        super.draw(graphics, mouseX, mouseY, partialTick, delta);

        if (this.item != null) {
            this.itemComponent().draw(graphics, mouseX, mouseY, partialTick, delta);
        }

        if (this.options.layout == TrackedOrdersWidgetConfig.TrackedLayout.Compact) {
            this.drawCompact(graphics);
        } else {
            this.drawStandard(graphics);
        }

        this.drawProgress(graphics);
    }

    private void drawStandard(GuiGraphicsExtractor graphics) {
        long revision = TextRenderRevision.current();

        if (this.drawLayout == null || this.drawLayoutWidth != this.width || this.drawLayoutRevision != revision) {
            this.drawLayout = this.computeStandardLayout();
            this.drawLayoutWidth = this.width;
            this.drawLayoutRevision = revision;
        }

        var layout = this.drawLayout;
        var font = Minecraft.getInstance().font;

        int x = this.x + WidgetLayoutTokens.ROW_HORIZONTAL_PADDING;
        if (this.item != null) {
            x += STANDARD_ICON_SIZE + TEXT_GAP;
        }

        this.retainedText.begin();

        int firstY = this.y + 2;
        this.retainedText.draw(graphics, font, layout.productText(),
            x, firstY, UiTokens.colors().textPrimary(), false);
        this.retainedText.draw(graphics, font, layout.status().getVisualOrderText(),
            this.x + layout.statusX(), firstY, UiStyles.argb(this.order.status().role()), false);
        this.retainedText.draw(graphics, font, layout.side().getVisualOrderText(),
            this.x + layout.sideX(), firstY, UiStyles.argb(this.order.side().role()), false);

        int secondY = firstY + font.lineHeight + WidgetLayoutTokens.LINE_GAP;

        if (layout.identityText() != null) {
            this.retainedText.draw(graphics, font, layout.identityText(),
                x, secondY, UiTokens.colors().textSecondary(), false);
        }

        if (layout.marketText() != null) {
            this.retainedText.draw(graphics, font, layout.marketText().getVisualOrderText(),
                this.x + layout.marketX(), secondY, UiTokens.colors().textSecondary(), false);
        }
    }

    private DrawLayout computeStandardLayout() {
        var font = Minecraft.getInstance().font;
        int x = WidgetLayoutTokens.ROW_HORIZONTAL_PADDING;
        if (this.item != null) {
            x += STANDARD_ICON_SIZE + TEXT_GAP;
        }

        int right = this.width - WidgetLayoutTokens.rowTrailingInset(this.reserveScrollbarSpace);

        var side = Component.literal(this.order.side().label());
        int sideX = right - font.width(side);
        var status = Component.literal(this.order.status().label()).withStyle(ChatFormatting.BOLD);
        int statusX = sideX - TEXT_GAP - font.width(status);

        var productText = UiText.ellipsize(this.productName, Math.max(0, statusX - TEXT_GAP - x));

        var identity = BazaarOrderText.orderIdentity(this.order);
        var market = UiText.firstFittingText(
            BazaarOrderText.marketPositionCandidates(this.order, true, true),
            Math.max(0, right - x - font.width(identity) - TEXT_GAP));
        int marketX = market.getString().isBlank() ? right : right - font.width(market);

        var identityText = UiText.ellipsize(identity, Math.max(0, marketX - TEXT_GAP - x));

        return new DrawLayout(
            side, sideX, status, statusX, productText,
            identityText,
            market.getString().isBlank() ? null : market,
            marketX);
    }

    private void drawCompact(GuiGraphicsExtractor graphics) {
        long revision = TextRenderRevision.current();

        if (this.drawLayout == null || this.drawLayoutWidth != this.width || this.drawLayoutRevision != revision) {
            this.drawLayout = this.computeCompactLayout();
            this.drawLayoutWidth = this.width;
            this.drawLayoutRevision = revision;
        }

        var layout = this.drawLayout;
        var font = Minecraft.getInstance().font;

        int textY = this.y + Math.max(0, (this.height - COMPACT_PROGRESS_HEIGHT - font.lineHeight) / 2);
        int x = this.x + WidgetLayoutTokens.ROW_HORIZONTAL_PADDING;
        if (this.item != null) {
            x += COMPACT_ICON_SIZE + TEXT_GAP;
        }

        this.retainedText.begin();

        this.retainedText.draw(graphics, font, layout.productText(),
            x, textY, UiTokens.colors().textPrimary(), false);
        this.retainedText.draw(graphics, font, layout.status().getVisualOrderText(),
            this.x + layout.statusX(), textY, UiStyles.argb(this.order.status().role()), false);
        this.retainedText.draw(graphics, font, layout.side().getVisualOrderText(),
            this.x + layout.sideX(), textY, UiStyles.argb(this.order.side().role()), false);
    }

    private DrawLayout computeCompactLayout() {
        var font = Minecraft.getInstance().font;
        int x = WidgetLayoutTokens.ROW_HORIZONTAL_PADDING;
        if (this.item != null) {
            x += COMPACT_ICON_SIZE + TEXT_GAP;
        }

        int right = this.width - WidgetLayoutTokens.rowTrailingInset(this.reserveScrollbarSpace);

        var side = Component.literal(this.order.side().label());
        int sideX = right - font.width(side);
        var status = Component.literal(this.order.status().label()).withStyle(ChatFormatting.BOLD);
        int statusX = sideX - TEXT_GAP - font.width(status);

        var productText = UiText.ellipsize(this.productName, Math.max(0, statusX - TEXT_GAP - x));

        return new DrawLayout(side, sideX, status, statusX, productText, null, null, 0);
    }

    private void drawProgress(GuiGraphicsExtractor graphics) {
        if (this.order.liveProgress().isEmpty()) {
            return;
        }

        var progress = this.order.liveProgress().orElseThrow();
        boolean compact = this.options.layout == TrackedOrdersWidgetConfig.TrackedLayout.Compact;
        int progressHeight = compact ? COMPACT_PROGRESS_HEIGHT : STANDARD_PROGRESS_HEIGHT;
        int iconOffset = this.item == null ? 0 : (compact ? COMPACT_ICON_SIZE : STANDARD_ICON_SIZE) + TEXT_GAP;
        int left = this.x + WidgetLayoutTokens.ROW_HORIZONTAL_PADDING + iconOffset;
        int right = this.x + this.width - WidgetLayoutTokens.rowTrailingInset(this.reserveScrollbarSpace);
        int top = this.y + this.height - progressHeight - 1;

        graphics.fill(left, top, right, top + progressHeight, UiTokens.colors().progressTrack());
        graphics.fill(left, top, left + progressFillWidth(right - left, progress.fraction()),
            top + progressHeight, UiStyles.argb(this.order.side().role()));
    }

    static int progressFillWidth(int availableWidth, double fraction) {
        return UiMath.portion(availableWidth, fraction);
    }

    TrackedOrderId orderId() {
        return this.order.id();
    }

    private UiItem itemComponent() {
        return Objects.requireNonNull(this.item, "item");
    }
}
