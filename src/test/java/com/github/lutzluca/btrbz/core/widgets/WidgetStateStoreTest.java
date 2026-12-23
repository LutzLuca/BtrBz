package com.github.lutzluca.btrbz.core.widgets;

import com.github.lutzluca.btrbz.core.widgets.bookmarks.BookmarksWidgetConfig;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetStateStore;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetConfigHandle;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetsConfig;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetPlacement;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetScaleResolver;
import com.github.lutzluca.btrbz.core.widgets.presets.OrderPresetsWidgetConfig;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class WidgetStateStoreTest {
    @Test
    void managerPreferencesPersistThroughTheSharedStore() {
        var config = new WidgetsConfig();
        var saves = new AtomicInteger();
        var store = new WidgetStateStore(() -> config, saves::incrementAndGet);

        store.setManagerPanelWidth(190);
        store.setManagerPanelHeightPercent(70);
        store.setRuntimeDragging(true);
        store.setManagerLauncherVisible(false);
        store.setManagerLauncherScale(1.4);
        var launcherPosition = WidgetPlacement.topLeft(0.4, 0.2);
        store.setManagerLauncherPosition(launcherPosition);
        Assertions.assertEquals(0, saves.get());
        store.save();

        Assertions.assertEquals(190, config.managerPanelWidth);
        Assertions.assertEquals(70, config.managerPanelHeightPercent);
        Assertions.assertTrue(config.runtimeDragging);
        Assertions.assertFalse(config.managerLauncherVisible);
        Assertions.assertEquals(1.4, config.managerLauncherScale);
        Assertions.assertEquals(1.4, store.managerLauncherScale());
        Assertions.assertEquals(launcherPosition, config.managerLauncherPosition);
        Assertions.assertEquals(1, saves.get());

        store.setManagerLauncherScale(5.0);
        Assertions.assertEquals(WidgetScaleResolver.MAX_SCALE, store.managerLauncherScale());
        store.setManagerLauncherScale(0.1);
        Assertions.assertEquals(WidgetScaleResolver.MIN_SCALE, store.managerLauncherScale());
    }

    @Test
    void resettingTheManagerLauncherRestoresOnlyItsPosition() {
        var config = new WidgetsConfig();
        var saves = new AtomicInteger();
        var store = new WidgetStateStore(() -> config, saves::incrementAndGet);
        config.managerLauncherVisible = false;
        config.managerLauncherPosition = WidgetPlacement.topLeft(0.4, 0.2);

        store.commit(WidgetStateStore::resetManagerLauncherPosition);

        Assertions.assertFalse(config.managerLauncherVisible);
        Assertions.assertEquals(WidgetPlacement.topLeft(0.0, 0.0), config.managerLauncherPosition);
        Assertions.assertEquals(1, saves.get());
    }

    @Test
    void mutationsUseDefinitionOwnedFrameAndSaveCompletedChanges() {
        var config = new WidgetsConfig();
        var saves = new AtomicInteger();
        var store = new WidgetStateStore(() -> config, saves::incrementAndGet);
        var bookmarks = bookmarksDefinition(() -> config.bookmarks);
        var placement = WidgetPlacement.topLeft(0.2, 0.3);

        store.setActive(bookmarks, false);
        store.setWidgetScale(bookmarks, 3.0);
        store.setBackgroundColor(bookmarks, 0x7F102030);
        store.setPlacement(bookmarks, "default", placement);
        Assertions.assertEquals(0, saves.get());
        store.save();

        Assertions.assertFalse(config.bookmarks.frame.enabled);
        Assertions.assertEquals(WidgetScaleResolver.MAX_SCALE, config.bookmarks.frame.scale);
        Assertions.assertEquals(0x7F102030, config.bookmarks.frame.backgroundOverride);
        Assertions.assertEquals(placement, config.bookmarks.frame.placements.get("default"));
        Assertions.assertEquals(1, saves.get());
    }

    @Test
    void frameTokensSeparatePerWidgetGlobalAndManagerOnlyState() {
        var config = new WidgetsConfig();
        var store = new WidgetStateStore(() -> config, () -> {});
        var bookmarks = bookmarksDefinition(() -> config.bookmarks);
        var otherId = WidgetId.parse("btrbz:other");
        var bookmarksToken = store.frameChanges(bookmarks.getId());
        var otherToken = store.frameChanges(otherId);

        store.setPlacement(bookmarks, "default", WidgetPlacement.topLeft(0.2, 0.3));

        Assertions.assertEquals(1, bookmarksToken.revision());
        Assertions.assertEquals(0, otherToken.revision());
        Assertions.assertEquals(0, store.globalFrameChanges().revision());

        store.setGlobalFineTuneScale(1.2);
        Assertions.assertEquals(1, store.globalFrameChanges().revision());
        Assertions.assertEquals(1, bookmarksToken.revision());
        Assertions.assertEquals(0, otherToken.revision());

        store.setManagerPanelWidth(180);
        Assertions.assertEquals(1, store.globalFrameChanges().revision());
        Assertions.assertEquals(1, bookmarksToken.revision());
    }

    @Test
    void placementProfilesAreResolvedWithoutWidgetIdSwitches() {
        var config = new WidgetsConfig();
        var store = new WidgetStateStore(() -> config, () -> {});
        var definition = WidgetDefinition.<Object, OrderPresetsWidgetConfig, Void>builder(
            WidgetId.parse("btrbz:order_presets"), "Order Presets")
            .config(new WidgetConfigHandle<>(
                WidgetId.parse("btrbz:order_presets"), () -> config.orderPresets,
                OrderPresetsWidgetConfig::new, value -> value.frame,
                OrderPresetsWidgetConfig::resetPreferences))
            .data(TestWidgetDefinitions.constantSource(new Object()))
            .preview(() -> null)
            .viewFactory(() -> null)
            .placementProfile("sign", "Sign")
            .build();
        var container = WidgetPlacement.topLeft(0.25, 0.35);
        var sign = WidgetPlacement.topLeft(0.15, 0.2);

        store.setPlacement(definition, "default", container);
        store.setPlacement(definition, "sign", sign);

        Assertions.assertEquals(container, config.orderPresets.frame.placements.get("default"));
        Assertions.assertEquals(sign, config.orderPresets.frame.placements.get("sign"));
        Assertions.assertEquals(container, store.placement(definition, "default"));
        Assertions.assertEquals(sign, store.placement(definition, "sign"));
    }

    @Test
    void definitionResolvesAReplacedConfigObject() {
        var holder = new BookmarksWidgetConfig[]{new BookmarksWidgetConfig()};
        var definition = bookmarksDefinition(() -> holder[0]);
        var replacement = new BookmarksWidgetConfig();
        replacement.frame.enabled = false;
        holder[0] = replacement;
        Assertions.assertSame(replacement, definition.config());
        Assertions.assertFalse(definition.frame().enabled);
    }

    @Nested
    @DisplayName("global appearance overrides")
    class GlobalAppearanceOverrides {
        @Test
        @DisplayName("widgets inherit global appearance by default")
        void inheritsGlobalAppearance() {
            var config = new WidgetsConfig();
            var store = new WidgetStateStore(() -> config, () -> {});
            var bookmarks = bookmarksDefinition(() -> config.bookmarks);

            store.setGlobalFineTuneScale(1.35);
            store.setGlobalBackgroundColor(0xAA102030);

            Assertions.assertFalse(store.hasWidgetScaleOverride(bookmarks));
            Assertions.assertFalse(store.hasBackgroundOverride(bookmarks));
            Assertions.assertEquals(1.35, store.globalFineTuneScale());
            Assertions.assertEquals(0xAA102030, store.backgroundColor(bookmarks));
        }

        @Test
        @DisplayName("clearing background overrides returns to the inherited color")
        void clearsBackgroundOverrideAndPreservesScalePreference() {
            var config = new WidgetsConfig();
            var store = new WidgetStateStore(() -> config, () -> {});
            var bookmarks = bookmarksDefinition(() -> config.bookmarks);
            store.setWidgetScaleOverride(bookmarks, true);
            store.setWidgetScale(bookmarks, 1.6);
            store.setBackgroundOverride(bookmarks, true);
            store.setBackgroundColor(bookmarks, 0xCC304050);

            store.setWidgetScaleOverride(bookmarks, false);
            store.setBackgroundOverride(bookmarks, false);
            store.setGlobalFineTuneScale(0.8);
            store.setGlobalBackgroundColor(0xDD405060);

            Assertions.assertEquals(0.8, store.globalFineTuneScale());
            Assertions.assertEquals(0xDD405060, store.backgroundColor(bookmarks));
            Assertions.assertEquals(1.6, config.bookmarks.frame.scale);
            Assertions.assertNull(config.bookmarks.frame.backgroundOverride);

            store.setWidgetScaleOverride(bookmarks, true);
            store.setBackgroundOverride(bookmarks, true);

            Assertions.assertEquals(1.6, store.widgetScale(bookmarks));
            Assertions.assertEquals(0xDD405060, store.backgroundColor(bookmarks));
        }

    }

    @Test
    void backgroundPrecedenceTracksThemeChangesAndPreservesExplicitAlpha() {
        var config = new WidgetsConfig();
        int[] theme = {0xEF202030};
        var store = new WidgetStateStore(() -> config, () -> {}, () -> theme[0]);
        var bookmarks = bookmarksDefinition(() -> config.bookmarks);
        Assertions.assertEquals(0xEF202030, store.backgroundColor(bookmarks));
        theme[0] = 0xDD304050;
        Assertions.assertEquals(0xDD304050, store.backgroundColor(bookmarks));
        store.setGlobalBackgroundColor(0xAA405060);
        store.setBackgroundColor(bookmarks, 0x70506070);
        theme[0] = 0xCC607080;
        Assertions.assertEquals(0x70506070, store.backgroundColor(bookmarks));
        store.setBackgroundOverride(bookmarks, false);
        Assertions.assertEquals(0xAA405060, store.backgroundColor(bookmarks));
        store.setGlobalBackgroundOverride(false);
        Assertions.assertEquals(0xCC607080, store.backgroundColor(bookmarks));
        Assertions.assertFalse(store.hasBackgroundOverride(bookmarks));
        Assertions.assertFalse(store.hasGlobalBackgroundOverride());
    }

    private static WidgetDefinition<Object, BookmarksWidgetConfig, Void> bookmarksDefinition(
        Supplier<BookmarksWidgetConfig> supplier
    ) {
        var id = WidgetId.parse("btrbz:bookmarks");
        return WidgetDefinition.<Object, BookmarksWidgetConfig, Void>builder(id, "Bookmarks")
            .config(new WidgetConfigHandle<>(
                id, supplier, BookmarksWidgetConfig::new,
                value -> value.frame, BookmarksWidgetConfig::resetPreferences))
            .data(TestWidgetDefinitions.constantSource(new Object()))
            .preview(() -> null)
            .viewFactory(() -> null)
            .build();
    }
}
