package com.github.lutzluca.btrbz.core.widgets.bookmarks;

import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiWrappedLabel;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.WidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.WidgetId;
import com.github.lutzluca.btrbz.core.widgets.WidgetPreview;
import com.github.lutzluca.btrbz.core.widgets.cache.MemoizedWidgetDataSource;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetConfigHandle;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetPreviewSessions;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetLayoutTokens;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetSettingsPanel;
import com.github.lutzluca.btrbz.screen.ScreenTracker.BazaarMenuType;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

public final class BookmarksWidgetDefinition {
    public static final WidgetId ID = WidgetId.of(Identifier.fromNamespaceAndPath("btrbz", "bookmarks"));

    private BookmarksWidgetDefinition() {}

    public static WidgetDefinition<BookmarksWidgetData.Snapshot, BookmarksWidgetConfig, Action> create(
        BookmarkComponent component,
        Supplier<BookmarksWidgetConfig> configSupplier
    ) {
        var config = new WidgetConfigHandle<>(ID,
            configSupplier, BookmarksWidgetConfig::new,
            value -> value.frame, BookmarksWidgetConfig::resetPreferences);
        var provider = new MemoizedWidgetDataSource<>(new BookmarksWidgetData(component));

        return WidgetDefinition.<BookmarksWidgetData.Snapshot, BookmarksWidgetConfig, Action>builder(ID, "Bookmarks")
            .description("Open bookmarked Bazaar products and see which ones have active orders. "
                + "Remove a bookmark with Ctrl + right-click.")
            .config(config)
            .supports(BookmarksWidgetDefinition::supportsSession)
            .visibility((data, _, _) -> !data.bookmarks().isEmpty())
            .data(provider)
            .cachePrepared()
            .preview(() -> new WidgetPreview<>(BookmarksWidgetData.preview(),
                WidgetPreviewSessions.container(BazaarMenuType.Main), "default"))
            .viewFactory(BookmarksWidgetView::new)
            .actionHandler((action, current) -> handleAction(component, config, action, current))
            .settingsPanel(BookmarksWidgetDefinition::settingsPanel)
            .minSize(WidgetLayoutTokens.panelWidth(140), 16)
            .collapsible()
            .build();
    }

    public static boolean supportsSession(WidgetSession session) {
        return session.showBazaarWidgets();
    }

    private static void handleAction(
        BookmarkComponent bookmarks,
        WidgetConfigHandle<BookmarksWidgetConfig> config,
        Action action,
        WidgetSession current
    ) {
        if (!current.inBazaarContainer()) {
            return;
        }
        switch (action) {
            case Action.Open open -> {
                if (bookmarks.allowsRemoteAccess() && bookmarks.contains(open.productId())) {
                    bookmarks.open(open.productId());
                }
            }
            case Action.Remove remove -> {
                if (bookmarks.contains(remove.productId())) {
                    bookmarks.remove(remove.productId());
                }
            }
            case Action.Reorder reorder -> {
                if (config.current().sort == BookmarksWidgetConfig.BookmarkSort.Manual
                    && bookmarks.contains(reorder.productId())) {
                    bookmarks.reorder(reorder.productId(), reorder.insertionIndex());
                }
            }
        }
    }

    private static UiNode settingsPanel(
        WidgetConfigHandle<BookmarksWidgetConfig> binding
    ) {
        var panel = WidgetSettingsPanel.panel();
        WidgetSettingsPanel.integer(panel, "Widget width", binding, c -> c.contentWidth,
            (c, v) -> c.contentWidth = v, 140, 300,
            "Controls horizontal space without changing text or icon scale.");
        WidgetSettingsPanel.integer(panel, "Visible rows", binding, c -> c.visibleRows,
            (c, v) -> c.visibleRows = v, 1, 12,
            "Maximum bookmarks shown before the list scrolls.");
        WidgetSettingsPanel.enumeration(panel, "Sort order", binding, c -> c.sort, (c, v) -> c.sort = v,
            "Manual supports drag reordering. Alphabetical sorts by the displayed product name.");
        panel.child(new UiWrappedLabel(
            Component.literal("Click a bookmark to open it. Ctrl+Right-Click to remove."),
            UiTokens.colors().textMuted()));
        return panel;
    }

    public sealed interface Action permits Action.Open, Action.Remove, Action.Reorder {
        record Open(String productId) implements Action {}

        record Remove(String productId) implements Action {}

        record Reorder(String productId, int insertionIndex) implements Action {}
    }
}
