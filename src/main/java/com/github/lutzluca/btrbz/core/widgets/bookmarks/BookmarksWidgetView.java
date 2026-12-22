package com.github.lutzluca.btrbz.core.widgets.bookmarks;

import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiLabel;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.ScrollOffsetView;
import com.github.lutzluca.btrbz.core.widgets.WidgetView;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import com.github.lutzluca.btrbz.core.widgets.ui.BazaarUi;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;

final class BookmarksWidgetView implements
    WidgetView<BookmarksWidgetData.Snapshot, BookmarksWidgetConfig, BookmarksAction>,
    ScrollOffsetView {
    private final UiFlow root = BazaarUi.panel(1);
    private final UiLabel title = new UiLabel(
        Component.literal("Bookmarks").withStyle(UiStyles.heading()),
        UiTokens.colors().textPrimary());

    private final BazaarBookmarkListComponent list = new BazaarBookmarkListComponent();
    private final BookmarkAdditionTracker additions = new BookmarkAdditionTracker();

    BookmarksWidgetView() {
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
        this.list.scrollOffset(offset);
    }

    @Override
    public void update(
        BookmarksWidgetData.Snapshot data,
        BookmarksWidgetConfig config,
        WidgetSession session,
        Consumer<BookmarksAction> actions
    ) {
        this.root.horizontalSizing(UiSizing.fixed(config.contentWidth));

        boolean added = this.additions.update(
            data.bookmarks().stream().map(BookmarksWidgetData.Bookmark::productId).toList());

        this.list.update(
            BookmarksWidget.sortedBookmarks(data.bookmarks(), config.sort),
            config,
            true,
            actions);

        if (added) {
            this.list.flashScrollbar();
        }
    }
}
