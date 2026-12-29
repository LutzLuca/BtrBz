package com.github.lutzluca.btrbz.core.widgets.trackedorders;

import com.github.lutzluca.btrbz.compat.mc.TextCompat;
import com.github.lutzluca.btrbz.core.ui.TextRenderRevision;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.kit.UiItem;
import com.github.lutzluca.btrbz.core.ui.kit.UiKeyedList;
import com.github.lutzluca.btrbz.core.ui.kit.UiMath;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.style.UiIcons;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.data.BazaarWidgetViewData;
import com.github.lutzluca.btrbz.core.widgets.ui.BazaarOrderText;
import com.github.lutzluca.btrbz.core.widgets.ui.BazaarUi;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetLayoutTokens;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetTooltips;
import com.github.lutzluca.btrbz.data.OrderModels.TrackedOrderId;
import java.util.List;
import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/** Full-name tracked-order row with an optional, layout-stable live fill bar. */
final class BazaarTrackedOrderRowComponent extends UiNode {
    static final int STANDARD_HEIGHT = 22;
    static final int COMPACT_HEIGHT = 17;
    private static final int STANDARD_ICON_SIZE = 16;
    private static final int COMPACT_ICON_SIZE = 12;
    private static final int GRIP_GUTTER = 6;
    private static final int TEXT_GAP = WidgetLayoutTokens.ORDER_TEXT_GAP;
    private static final int STANDARD_PROGRESS_HEIGHT = 1;
    private static final int COMPACT_PROGRESS_HEIGHT = 1;

    private final UiKeyedList<TrackedOrderId, BazaarWidgetViewData.Order, BazaarTrackedOrderRowComponent> list;
    private final TextCompat.RetainedRow retainedText = new TextCompat.RetainedRow();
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

    private @Nullable BazaarOrderText.RowLayout drawLayout;
    private int drawLayoutWidth = -1;
    private long drawLayoutRevision = -1;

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
            && order.equals(this.lastOrder)
            && optionsSnapshot.equals(this.lastOptions)
            && interactive == this.lastInteractive
            && reserveScrollbarSpace == this.lastReserveScrollbarSpace) {
            return;
        }

        this.drawLayout = null;
        boolean layoutChanged = this.lastOptions == null || this.lastOptions.layout() != optionsSnapshot.layout();
        boolean sortChanged = this.lastOptions == null || this.lastOptions.sort() != optionsSnapshot.sort();

        this.productName = UiStyles.productName(order.nativeName(), options.abbreviateEnchanted);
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
        } else if (sortChanged) {
            this.invalidateLayout();
        }

        this.tooltip(interactive ? WidgetTooltips.wrapped(tooltip) : List.of());

        this.initialized = true;
        this.lastOrder = order;
        this.lastOptions = optionsSnapshot;
        this.lastInteractive = interactive;
        this.lastReserveScrollbarSpace = reserveScrollbarSpace;
    }

    private int leadingInset() {
        boolean manual = this.options.sort == TrackedOrdersWidgetConfig.TrackedSort.Manual;
        return WidgetLayoutTokens.ROW_HORIZONTAL_PADDING + (manual ? GRIP_GUTTER : 0);
    }

    @Override
    protected void onLayout() {
        if (this.item == null) {
            return;
        }

        boolean compact = this.options.layout == TrackedOrdersWidgetConfig.TrackedLayout.Compact;
        int iconSize = compact ? COMPACT_ICON_SIZE : STANDARD_ICON_SIZE;
        int iconX = this.x + this.leadingInset();

        this.itemComponent().layout(
            iconX,
            this.y + Math.max(0, (this.height - iconSize) / 2),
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

        this.drawText(graphics, this.options.layout == TrackedOrdersWidgetConfig.TrackedLayout.Compact);
        this.drawProgress(graphics);
        if ((hovered || dragged) && this.options.sort == TrackedOrdersWidgetConfig.TrackedSort.Manual) {
            int gripX = this.x + 2;
            int gripY = this.y + (this.height - 5) / 2;
            UiIcons.DRAG_GRIP.draw(graphics, gripX, gripY, 5, UiTokens.colors().textMuted());
        }
    }

    private void drawText(GuiGraphicsExtractor graphics, boolean compact) {
        var font = Minecraft.getInstance().font;
        long revision = TextRenderRevision.current();

        if (this.drawLayout == null || this.drawLayoutWidth != this.width || this.drawLayoutRevision != revision) {
            int iconSize = compact ? COMPACT_ICON_SIZE : STANDARD_ICON_SIZE;
            int textLeft = this.leadingInset()
                + (this.item == null ? 0 : iconSize + TEXT_GAP);
            int right = this.width - WidgetLayoutTokens.rowTrailingInset(this.reserveScrollbarSpace);
            this.drawLayout = BazaarOrderText.computeRowLayout(
                font,
                textLeft,
                right,
                this.productName,
                this.order.side(),
                this.order.status(),
                compact ? null : BazaarOrderText.orderIdentity(this.order),
                compact ? List.of() : BazaarOrderText.marketPositionCandidates(this.order, true, true));
            this.drawLayoutWidth = this.width;
            this.drawLayoutRevision = revision;
        }

        int firstY = compact
            ? this.y + Math.max(0, (this.height - font.lineHeight) / 2)
            : this.y + 1;
        int secondY = this.y + 11;
        this.drawLayout.draw(
            this.retainedText, graphics, font, this.x, firstY, secondY,
            this.order.side(), this.order.status());
    }

    private void drawProgress(GuiGraphicsExtractor graphics) {
        if (this.order.liveProgress().isEmpty()) {
            return;
        }

        var progress = this.order.liveProgress().orElseThrow();
        if (progress.fraction() <= 0.0) {
            return;
        }
        boolean compact = this.options.layout == TrackedOrdersWidgetConfig.TrackedLayout.Compact;
        int progressHeight = compact ? COMPACT_PROGRESS_HEIGHT : STANDARD_PROGRESS_HEIGHT;
        int iconOffset = this.item == null ? 0 : (compact ? COMPACT_ICON_SIZE : STANDARD_ICON_SIZE) + TEXT_GAP;
        int left = this.x + this.leadingInset() + iconOffset;
        int right = this.x + this.width - WidgetLayoutTokens.rowTrailingInset(this.reserveScrollbarSpace);
        int top = this.y + this.height - progressHeight;

        graphics.fill(left, top, right, top + progressHeight, UiTokens.colors().progressTrack());
        graphics.fill(left, top, left + progressFillWidth(right - left, progress.fraction()),
            top + progressHeight, UiStyles.argb(this.order.side().role()));
    }

    static int progressFillWidth(int availableWidth, double fraction) {
        return UiMath.portion(availableWidth, fraction);
    }

    private UiItem itemComponent() {
        return Objects.requireNonNull(this.item, "item");
    }
}
