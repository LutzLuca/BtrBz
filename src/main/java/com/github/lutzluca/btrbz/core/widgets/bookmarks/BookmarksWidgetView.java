package com.github.lutzluca.btrbz.core.widgets.bookmarks;

import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.kit.UiAlign;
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
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetChrome;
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
    private static final int ROW_GAP = 1;

    private final UiFlow root = BazaarUi.panel(1);
    private final UiFlow expandedHeader = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
        .verticalAlignment(UiAlign.Vertical.CENTER)
        .gap(WidgetChrome.COLLAPSE_TOGGLE_GAP);
    private final UiLabel expandedCount = new UiLabel(Component.empty(), UiTokens.colors().textMuted());
    private final UiFlow collapsedHeader = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
        .verticalAlignment(UiAlign.Vertical.CENTER)
        .gap(WidgetChrome.COLLAPSE_TOGGLE_GAP);
    private final UiLabel collapsedCount = new UiLabel(Component.empty(), UiTokens.colors().textMuted());

    private final UiKeyedList<String, BookmarksWidgetData.Bookmark, BazaarBookmarkRowComponent> list;
    private final AdditionTracker additions = new AdditionTracker();
    private Runnable onToggleCollapse = () -> {};

    BookmarksWidgetView() {
        this.list = new UiKeyedList<>(BazaarBookmarkRowComponent.HEIGHT, ROW_GAP, true);

        this.expandedHeader.child(WidgetChrome.collapseToggle("Bookmarks", () -> this.onToggleCollapse.run()));
        this.expandedHeader.child(new UiLabel(
            Component.literal("Bookmarks").withStyle(UiStyles.heading()),
            UiTokens.colors().textPrimary()));
        this.expandedHeader.child(BazaarUi.spacer());
        this.expandedHeader.child(this.expandedCount);

        this.collapsedHeader.child(WidgetChrome.expandToggle("Bookmarks", () -> this.onToggleCollapse.run()));
        this.collapsedHeader.child(new UiLabel(
            Component.literal("Bookmarks").withStyle(UiStyles.heading()),
            UiTokens.colors().textPrimary()));
        this.collapsedHeader.child(BazaarUi.spacer());
        this.collapsedHeader.child(this.collapsedCount);

        this.root.setChildren(List.of(this.expandedHeader, this.list));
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
        int count = bookmarks.size();
        var countText = Component.literal(count == 1 ? "1 item" : count + " items");
        this.expandedCount.text(countText);
        this.collapsedCount.text(countText);

        int visibleCount = Math.min(count, Math.max(1, config.visibleRows));
        int viewportHeight = listHeight(BazaarBookmarkRowComponent.HEIGHT, visibleCount);
        boolean reserveScrollbarSpace = listHeight(BazaarBookmarkRowComponent.HEIGHT, count) > viewportHeight;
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

    @Override
    public void updateCollapsed(boolean collapsed, Runnable onToggleCollapse) {
        this.onToggleCollapse = onToggleCollapse;
        this.root.setChildren(collapsed
            ? List.of(this.collapsedHeader)
            : List.of(this.expandedHeader, this.list));
    }

    private static int listHeight(int rowHeight, int rows) {
        int safeRows = Math.max(0, rows);
        return Math.max(1, Math.max(1, rowHeight) * safeRows + ROW_GAP * Math.max(0, safeRows - 1));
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
