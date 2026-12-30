package com.github.lutzluca.btrbz.core.widgets.bookmarks;

import com.github.lutzluca.btrbz.core.config.Config;
import com.github.lutzluca.btrbz.core.config.ProfileConfig;
import com.github.lutzluca.btrbz.core.config.ProfileConfig.Scope;
import com.github.lutzluca.btrbz.core.trackedorders.OrderManagerConfig;
import com.github.lutzluca.btrbz.core.trackedorders.TrackedOrderManager;
import com.github.lutzluca.btrbz.core.widgets.bookmarks.BookmarksWidgetConfig.BookmarkedProduct;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.IndexedProduct;
import com.github.lutzluca.btrbz.screen.BazaarProductContext;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class BookmarkComponentTest {
    private static final UUID PROFILE_A = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID PROFILE_B = UUID.fromString("22222222-2222-2222-2222-222222222222");

    @Test
    void containsTracksBookmarkMutationsAndProfileScopeChangesWithoutStaleness() {
        var config = new Config();
        var profileConfig = new ProfileConfig(() -> config, () -> {});
        var data = new BazaarData();
        var orderCfg = new OrderManagerConfig();
        orderCfg.enabled = false;
        var orders = new TrackedOrderManager(data, () -> orderCfg);
        var bookmarks = new BookmarkComponent(
            data,
            new BazaarProductContext(data),
            orders,
            () -> config.widgets.bookmarks,
            profileConfig,
            _ -> true,
            () -> true,
            false);

        var diamond = new BookmarkedProduct(new IndexedProduct("ENCHANTED_DIAMOND", "Enchanted Diamond"));
        var cookie = new BookmarkedProduct(new IndexedProduct("BOOSTER_COOKIE", "Booster Cookie"));

        Assertions.assertFalse(bookmarks.contains("ENCHANTED_DIAMOND"));
        profileConfig.mutateBookmarks(list -> {
            list.add(diamond);
            return true;
        });
        Assertions.assertTrue(bookmarks.contains("ENCHANTED_DIAMOND"));
        Assertions.assertFalse(bookmarks.contains("BOOSTER_COOKIE"));

        // Switching to Profile A inherits shared defaults until overridden.
        profileConfig.updateScope(new Scope.Verified(PROFILE_A), "Papaya");
        Assertions.assertTrue(bookmarks.contains("ENCHANTED_DIAMOND"));
        profileConfig.mutateBookmarks(list -> {
            list.clear();
            list.add(cookie);
            return true;
        });
        Assertions.assertFalse(bookmarks.contains("ENCHANTED_DIAMOND"));
        Assertions.assertTrue(bookmarks.contains("BOOSTER_COOKIE"));

        // Switching to Profile B immediately reflects Profile B's effective bookmarks.
        profileConfig.updateScope(new Scope.Verified(PROFILE_B), "Mango");
        Assertions.assertTrue(bookmarks.contains("ENCHANTED_DIAMOND"));
        Assertions.assertFalse(bookmarks.contains("BOOSTER_COOKIE"));

        // Removing a bookmark updates the cached lookup set immediately.
        Assertions.assertTrue(bookmarks.remove("ENCHANTED_DIAMOND"));
        Assertions.assertFalse(bookmarks.contains("ENCHANTED_DIAMOND"));
    }
}
