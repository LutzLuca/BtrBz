package com.github.lutzluca.btrbz.core.widgets.bookmarks;

import com.github.lutzluca.btrbz.core.ui.kit.UiKeyedList;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetLayoutTokens;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Bookmark-specific rows over one retained {@link UiKeyedList} instance. */
final class BazaarBookmarkListComponent extends UiNode {
    private final UiKeyedList<String, BookmarksWidgetData.Bookmark, BazaarBookmarkRowComponent> list;
    private final List<UiNode> children;

    BazaarBookmarkListComponent() {
        this.list = new UiKeyedList<>(BazaarBookmarkRowComponent.HEIGHT, WidgetLayoutTokens.LIST_GAP, true);
        this.children = Collections.singletonList(this.list);
        this.attachChild(this.list);
        this.sizing(UiSizing.fill(100), UiSizing.fixed(BazaarBookmarkRowComponent.HEIGHT));
    }

    void update(
        List<BookmarksWidgetData.Bookmark> bookmarks,
        BookmarksWidgetConfig options,
        boolean interactive,
        Consumer<BookmarksAction> actions
    ) {
        int viewportHeight = viewportHeight(options, bookmarks.size());
        boolean reserveScrollbarSpace = reserveScrollbarSpace(bookmarks.size(), viewportHeight);
        boolean manual = interactive && options.sort == BookmarksWidgetConfig.BookmarkSort.Manual;

        this.verticalSizing(UiSizing.fixed(viewportHeight));
        this.list.reorderable(manual, manual
            ? (key, index) -> actions.accept(new BookmarksAction.Reorder(key, index))
            : null);
        this.list.onItemClick(manual ? (key, _) -> actions.accept(new BookmarksAction.Open(key)) : null);

        this.list.reconcile(
            bookmarks,
            BookmarksWidgetData.Bookmark::productId,
            (bookmark, _) -> new BazaarBookmarkRowComponent(
                this.list, bookmark, options, interactive, reserveScrollbarSpace, actions),
            (row, bookmark, _) -> row.update(bookmark, options, interactive, reserveScrollbarSpace, actions),
            viewportHeight,
            interactive);
    }

    double scrollOffset() {
        return this.list.scrollOffset();
    }

    void scrollOffset(double offset) {
        this.list.restoreScrollOffset(offset);
    }

    void flashScrollbar() {
        this.list.flashScrollbar();
    }

    static boolean reserveScrollbarSpace(int bookmarkCount, int viewportHeight) {
        return WidgetLayoutTokens.requiresScrollbar(
            BazaarBookmarkRowComponent.HEIGHT, bookmarkCount, viewportHeight);
    }

    private static int viewportHeight(BookmarksWidgetConfig options, int bookmarkCount) {
        return WidgetLayoutTokens.configuredListViewportHeight(
            BazaarBookmarkRowComponent.HEIGHT, bookmarkCount, options.visibleRows, true);
    }

    @Override
    public List<UiNode> children() {
        return this.children;
    }

    @Override
    protected void onLayout() {
        this.list.layout(this.x, this.y, this.width, this.height);
    }

    @Override
    public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
        if (!this.visible) {
            return;
        }
        super.draw(graphics, mouseX, mouseY, partialTick, delta);
        this.list.draw(graphics, mouseX, mouseY, partialTick, delta);
    }
}
