package com.github.lutzluca.btrbz.core.widgets.bookmarks;

import com.github.lutzluca.btrbz.compat.mc.InputCompat;
import com.github.lutzluca.btrbz.compat.mc.TextCompat;
import com.github.lutzluca.btrbz.core.ui.TextRenderRevision;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.UiText;
import com.github.lutzluca.btrbz.core.ui.kit.UiItem;
import com.github.lutzluca.btrbz.core.ui.kit.UiKeyedList;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.style.UiIcons;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.bookmarks.BookmarksWidgetDefinition.Action;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetLayoutTokens;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetTooltips;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;

final class BazaarBookmarkRowComponent extends UiNode {
    static final int HEIGHT = 18;
    private static final int ICON_SIZE = 14;
    private static final int GRIP_GUTTER = 6;
    private static final int INDICATOR_SLOT_WIDTH = 5;
    private static final int INDICATOR_GAP = 3;
    private static final int INDICATOR_BLOCK_WIDTH = INDICATOR_SLOT_WIDTH * 2 + INDICATOR_GAP;

    private final UiKeyedList<String, BookmarksWidgetData.Bookmark, BazaarBookmarkRowComponent> list;
    private final UiItem item;
    private final List<UiNode> children;

    private BookmarksWidgetData.Bookmark bookmark;
    private Component productName;

    private boolean interactive;
    private boolean canOpen;
    private boolean reorderable;
    private boolean reserveScrollbarSpace;
    private Consumer<Action> actions;

    private final TextCompat.RetainedRow retainedText = new TextCompat.RetainedRow();
    private @Nullable FormattedCharSequence drawName;
    private int drawNameWidth = -1;
    private long drawNameRevision = -1;

    BazaarBookmarkRowComponent(
        UiKeyedList<String, BookmarksWidgetData.Bookmark, BazaarBookmarkRowComponent> list,
        BookmarksWidgetData.Bookmark bookmark,
        BookmarksWidgetConfig options,
        boolean interactive,
        boolean canOpen,
        boolean reserveScrollbarSpace,
        Consumer<Action> actions
    ) {
        this.list = list;
        this.item = new UiItem(bookmark.itemStack(), ICON_SIZE);
        this.children = List.of(this.item);
        this.attachChild(this.item);
        this.sizing(UiSizing.fill(100), UiSizing.fixed(HEIGHT));

        this.update(bookmark, options, interactive, canOpen, reserveScrollbarSpace, actions);
    }

    void update(
        BookmarksWidgetData.Bookmark bookmark,
        BookmarksWidgetConfig options,
        boolean interactive,
        boolean canOpen,
        boolean reserveScrollbarSpace,
        Consumer<Action> actions
    ) {
        boolean nextReorderable = interactive && options.sort == BookmarksWidgetConfig.BookmarkSort.Manual;
        boolean reorderChanged = this.reorderable != nextReorderable;
        this.bookmark = bookmark;
        this.productName = UiStyles.productName(bookmark.nativeName(), false);
        this.interactive = interactive;
        this.canOpen = canOpen;
        this.reorderable = nextReorderable;
        this.reserveScrollbarSpace = reserveScrollbarSpace;
        this.actions = actions;
        this.drawName = null;
        this.item.stack(bookmark.itemStack());
        this.cursor(interactive && (canOpen || this.reorderable) ? CursorTypes.POINTING_HAND : null);
        this.tooltip(WidgetTooltips.wrapped(buildTooltip(this.productName, bookmark, canOpen, this.reorderable)));
        if (reorderChanged) {
            this.invalidateLayout();
        }
    }

    private static List<Component> buildTooltip(
        Component productName,
        BookmarksWidgetData.Bookmark bookmark,
        boolean canOpen,
        boolean reorderable
    ) {
        var lines = new ArrayList<Component>(4);
        lines.add(productName);
        if (bookmark.buyOrder() && bookmark.sellOrder()) {
            lines.add(Component.literal("Active: ").withStyle(UiStyles.muted())
                .append(Component.literal("Buy Order").withStyle(UiStyles.color(UiTokens.colors().buyOrder())))
                .append(Component.literal(" & ").withStyle(UiStyles.muted()))
                .append(Component.literal("Sell Offer").withStyle(UiStyles.color(UiTokens.colors().sellOffer()))));
        } else if (bookmark.buyOrder()) {
            lines.add(Component.literal("Active: ").withStyle(UiStyles.muted())
                .append(Component.literal("Buy Order").withStyle(UiStyles.color(UiTokens.colors().buyOrder()))));
        } else if (bookmark.sellOrder()) {
            lines.add(Component.literal("Active: ").withStyle(UiStyles.muted())
                .append(Component.literal("Sell Offer").withStyle(UiStyles.color(UiTokens.colors().sellOffer()))));
        } else {
            lines.add(Component.literal("No active orders").withStyle(UiStyles.muted()));
        }
        if (canOpen) {
            lines.add(Component.literal(reorderable
                ? "Click to open | Drag to reorder | Ctrl+Right-Click to remove"
                : "Click to open | Ctrl+Right-Click to remove").withStyle(UiStyles.label()));
        } else {
            lines.add(Component.literal("Requires an active Booster Cookie to open via /bz.")
                .withStyle(UiStyles.muted()));
            lines.add(Component.literal("Ctrl+Right-Click to remove").withStyle(UiStyles.label()));
        }
        return lines;
    }

    @Override
    public List<UiNode> children() {
        return this.children;
    }

    private int leadingInset() {
        return WidgetLayoutTokens.ROW_HORIZONTAL_PADDING + (this.reorderable ? GRIP_GUTTER : 0);
    }

    @Override
    protected void onLayout() {
        this.item.layout(
            this.x + this.leadingInset(),
            this.y + (this.height - ICON_SIZE) / 2,
            ICON_SIZE,
            ICON_SIZE);
    }

    @Override
    public boolean canFocus() {
        return false;
    }

    @Override
    public boolean onMouseDown(MouseButtonEvent click, boolean doubled) {
        if (!this.interactive) {
            return false;
        }

        if (InputCompat.isPrimaryClick(click)) {
            if (this.reorderable) {
                // Bubble to UiKeyedList to distinguish click from hold/drag reorder.
                return false;
            }
            if (!this.canOpen) {
                return false;
            }
            this.actions.accept(new Action.Open(this.bookmark.productId()));
            return true;
        }

        if (InputCompat.isSecondaryClick(click) && click.hasControlDown()) {
            this.actions.accept(new Action.Remove(this.bookmark.productId()));
            return true;
        }

        return false;
    }

    @Override
    public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
        if (!this.visible) {
            return;
        }
        boolean dragged = this.bookmark.productId().equals(this.list.draggedKey());
        boolean hovered = !dragged
            && this.interactive
            && !this.list.isDragging()
            && !this.list.scrollbarCaptured()
            && this.isInBoundingBox(mouseX, mouseY);
        if (dragged) {
            graphics.fill(this.x, this.y, this.x + this.width, this.y + this.height, UiTokens.colors().rowSelected());
        } else if (hovered) {
            graphics.fill(this.x, this.y, this.x + this.width, this.y + this.height, UiTokens.colors().rowHover());
        }

        super.draw(graphics, mouseX, mouseY, partialTick, delta);
        this.item.draw(graphics, mouseX, mouseY, partialTick, delta);

        var font = Minecraft.getInstance().font;
        int textX = this.x + this.leadingInset() + ICON_SIZE + 3;

        boolean hasIndicator = this.bookmark.buyOrder() || this.bookmark.sellOrder();
        int indicatorWidth = hasIndicator ? INDICATOR_BLOCK_WIDTH : 0;

        int trailingInset = WidgetLayoutTokens.rowTrailingInset(this.reserveScrollbarSpace);
        int available = Math.max(0,
            this.x + this.width - trailingInset - indicatorWidth - (hasIndicator ? 5 : 2) - textX);

        long revision = TextRenderRevision.current();
        if (this.drawName == null || this.drawNameWidth != this.width || this.drawNameRevision != revision) {
            this.drawName = UiText.ellipsize(this.productName, available);
            this.drawNameWidth = this.width;
            this.drawNameRevision = revision;
        }

        int textY = this.y + (this.height - font.lineHeight) / 2;
        this.retainedText.begin();
        this.retainedText.draw(graphics, font, this.drawName, textX, textY, UiTokens.colors().textPrimary(), false);

        if (hasIndicator) {
            int buyX = this.x + this.width - trailingInset - INDICATOR_BLOCK_WIDTH;
            int sellX = buyX + INDICATOR_SLOT_WIDTH + INDICATOR_GAP;
            int indicatorY = this.y + (this.height - 3) / 2;
            if (this.bookmark.buyOrder()) {
                drawUpTriangle(graphics, buyX, indicatorY, UiTokens.colors().buyOrder());
            }
            if (this.bookmark.sellOrder()) {
                drawDownTriangle(graphics, sellX, indicatorY, UiTokens.colors().sellOffer());
            }
        }

        if ((hovered || dragged) && this.reorderable) {
            UiIcons.DRAG_GRIP.draw(
                graphics,
                this.x + 2,
                this.y + (this.height - 5) / 2,
                5,
                UiTokens.colors().textMuted());
        }
    }

    private static void drawUpTriangle(GuiGraphicsExtractor graphics, int x, int y, int color) {
        graphics.fill(x + 2, y, x + 3, y + 1, color);
        graphics.fill(x + 1, y + 1, x + 4, y + 2, color);
        graphics.fill(x, y + 2, x + 5, y + 3, color);
    }

    private static void drawDownTriangle(GuiGraphicsExtractor graphics, int x, int y, int color) {
        graphics.fill(x, y, x + 5, y + 1, color);
        graphics.fill(x + 1, y + 1, x + 4, y + 2, color);
        graphics.fill(x + 2, y + 2, x + 3, y + 3, color);
    }
}
