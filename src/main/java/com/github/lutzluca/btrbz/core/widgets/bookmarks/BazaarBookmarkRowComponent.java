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
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.bookmarks.BookmarksWidgetDefinition.Action;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetLayoutTokens;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetTooltips;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;

final class BazaarBookmarkRowComponent extends UiNode {
    static final int HEIGHT = 19;
    private static final int ICON_SIZE = 14;
    private static final int DOT_SIZE = 6;
    private static final int DOT_GAP = 4;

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
        this.bookmark = bookmark;
        this.productName = UiStyles.productName(bookmark.nativeName(), false);
        this.interactive = interactive;
        this.canOpen = canOpen;
        this.reorderable = interactive && options.sort == BookmarksWidgetConfig.BookmarkSort.Manual;
        this.reserveScrollbarSpace = reserveScrollbarSpace;
        this.actions = actions;
        this.drawName = null;
        this.item.stack(bookmark.itemStack());
        this.cursor(interactive && (canOpen || this.reorderable) ? CursorTypes.POINTING_HAND : null);
        this.tooltip(canOpen
            ? null
            : WidgetTooltips.wrapped(
                "Requires an active Booster Cookie to open via /bz. Ctrl+Right-Click to remove."));
    }

    @Override
    public List<UiNode> children() {
        return this.children;
    }

    @Override
    protected void onLayout() {
        this.item.layout(
            this.x + WidgetLayoutTokens.ROW_HORIZONTAL_PADDING,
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
        if (dragged) {
            graphics.fill(this.x, this.y, this.x + this.width, this.y + this.height, UiTokens.colors().rowSelected());
        } else if (this.interactive
            && !this.list.isDragging()
            && !this.list.scrollbarCaptured()
            && this.isInBoundingBox(mouseX, mouseY)) {
            graphics.fill(this.x, this.y, this.x + this.width, this.y + this.height, UiTokens.colors().rowHover());
        }

        super.draw(graphics, mouseX, mouseY, partialTick, delta);
        this.item.draw(graphics, mouseX, mouseY, partialTick, delta);

        var font = Minecraft.getInstance().font;
        int textX = this.x + WidgetLayoutTokens.ROW_HORIZONTAL_PADDING + ICON_SIZE + 3;

        int indicatorCount = (this.bookmark.buyOrder() ? 1 : 0) + (this.bookmark.sellOrder() ? 1 : 0);
        int indicatorWidth = indicatorCount == 0
            ? 0
            : indicatorCount * DOT_SIZE + (indicatorCount - 1) * DOT_GAP;

        int trailingInset = WidgetLayoutTokens.rowTrailingInset(this.reserveScrollbarSpace);
        int available = Math.max(0, this.x + this.width - trailingInset - indicatorWidth - 6 - textX);

        long revision = TextRenderRevision.current();
        if (this.drawName == null || this.drawNameWidth != this.width || this.drawNameRevision != revision) {
            this.drawName = UiText.ellipsize(this.productName, available);
            this.drawNameWidth = this.width;
            this.drawNameRevision = revision;
        }

        int textY = this.y + (this.height - font.lineHeight) / 2;
        this.retainedText.begin();
        this.retainedText.draw(graphics, font, this.drawName, textX, textY, UiTokens.colors().textPrimary(), false);

        int dotX = this.x + this.width - trailingInset - indicatorWidth;
        int dotY = this.y + (this.height - DOT_SIZE) / 2;

        if (this.bookmark.buyOrder()) {
            drawCircleDot(graphics, dotX, dotY, UiTokens.colors().buyOrder());
            dotX += DOT_SIZE + DOT_GAP;
        }
        if (this.bookmark.sellOrder()) {
            drawCircleDot(graphics, dotX, dotY, UiTokens.colors().sellOffer());
        }
    }

    private static void drawCircleDot(GuiGraphicsExtractor graphics, int x, int y, int color) {
        graphics.fill(x + 1, y, x + DOT_SIZE - 1, y + DOT_SIZE, color);
        graphics.fill(x, y + 1, x + DOT_SIZE, y + DOT_SIZE - 1, color);
    }
}
