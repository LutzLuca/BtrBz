package com.github.lutzluca.btrbz.core.widgets.bookmarks;

import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiKeyedList;
import com.github.lutzluca.btrbz.core.ui.kit.UiLabel;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.ScrollOffsetView;
import com.github.lutzluca.btrbz.core.widgets.WidgetView;
import com.github.lutzluca.btrbz.core.widgets.bookmarks.BookmarksWidgetDefinition.Action;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import com.github.lutzluca.btrbz.core.widgets.ui.BazaarUi;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetLayoutTokens;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;

final class BookmarksWidgetView implements
    WidgetView<BookmarksWidgetData.Snapshot, BookmarksWidgetConfig, Action>,
    ScrollOffsetView {
    private final UiFlow root = BazaarUi.panel(1);
    private final UiLabel title = new UiLabel(
        Component.literal("Bookmarks").withStyle(UiStyles.heading()),
        UiTokens.colors().textPrimary());

    private final UiKeyedList<String, BookmarksWidgetData.Bookmark, BazaarBookmarkRowComponent> list;
    private final AdditionTracker additions = new AdditionTracker();

    BookmarksWidgetView() {
        this.list = new UiKeyedList<>(BazaarBookmarkRowComponent.HEIGHT, WidgetLayoutTokens.LIST_GAP, true);
        this.root.child(this.title);
        this.root.child(this.list);
    }

    @Override
    public UiNode root() {
        return this.root;
    }

    @Override
    public double scrollOffset() {
        return this.list.scrollOffset();
    }

    @Override
    public void scrollOffset(double offset) {
        this.list.restoreScrollOffset(offset);
    }

    @Override
    public void update(
        BookmarksWidgetData.Snapshot data,
        BookmarksWidgetConfig config,
        WidgetSession session,
        Consumer<Action> actions
    ) {
        this.root.horizontalSizing(UiSizing.fixed(config.contentWidth));

        boolean added = this.additions.update(
            data.bookmarks().stream().map(BookmarksWidgetData.Bookmark::productId).toList());

        var bookmarks = sortedBookmarks(data.bookmarks(), config.sort);
        int viewportHeight = WidgetLayoutTokens.configuredListViewportHeight(
            BazaarBookmarkRowComponent.HEIGHT, bookmarks.size(), config.visibleRows, true);
        boolean reserveScrollbarSpace = WidgetLayoutTokens.requiresScrollbar(
            BazaarBookmarkRowComponent.HEIGHT, bookmarks.size(), viewportHeight);
        boolean manual = config.sort == BookmarksWidgetConfig.BookmarkSort.Manual;
        boolean canOpen = data.remoteAccessAvailable();

        this.list.reorderable(manual, manual
            ? (key, index) -> actions.accept(new Action.Reorder(key, index))
            : null);
        this.list.onItemClick(manual && canOpen ? (key, _) -> actions.accept(new Action.Open(key)) : null);
        this.list.reconcile(
            bookmarks,
            BookmarksWidgetData.Bookmark::productId,
            (bookmark, _) -> new BazaarBookmarkRowComponent(
                this.list, bookmark, config, true, canOpen, reserveScrollbarSpace, actions),
            (row, bookmark, _) -> row.update(bookmark, config, true, canOpen, reserveScrollbarSpace, actions),
            viewportHeight,
            true);

        if (added) {
            this.list.flashScrollbar();
        }
    }

    static List<BookmarksWidgetData.Bookmark> sortedBookmarks(
        List<BookmarksWidgetData.Bookmark> source,
        BookmarksWidgetConfig.BookmarkSort sort
    ) {
        var data = new ArrayList<>(source);
        if (sort == BookmarksWidgetConfig.BookmarkSort.Alphabetical) {
            data.sort(Comparator.comparing(
                BookmarksWidgetData.Bookmark::productName,
                String.CASE_INSENSITIVE_ORDER));
        }
        return List.copyOf(data);
    }

    /** Detects actual bookmark additions while ignoring the retained view's first snapshot. */
    static final class AdditionTracker {
        private Set<String> previousIds;

        boolean update(Collection<String> productIds) {
            var currentIds = Set.copyOf(productIds);
            boolean added = this.previousIds != null
                && currentIds.stream().anyMatch(id -> !this.previousIds.contains(id));
            this.previousIds = new HashSet<>(currentIds);
            return added;
        }
    }
}
