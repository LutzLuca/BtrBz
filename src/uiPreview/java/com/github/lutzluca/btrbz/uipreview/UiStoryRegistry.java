package com.github.lutzluca.btrbz.uipreview;

import com.github.lutzluca.btrbz.BtrBz;
import com.github.lutzluca.btrbz.core.alert.AlertPreviewFixtures;
import com.github.lutzluca.btrbz.core.iteminfo.ItemInfoPreviewFixtures;
import com.github.lutzluca.btrbz.core.appearance.AppearanceConfig;
import com.github.lutzluca.btrbz.core.appearance.AppearanceManager;
import com.github.lutzluca.btrbz.core.appearance.AppearanceScreen;
import com.github.lutzluca.btrbz.core.appearance.ThemePreset;
import com.github.lutzluca.btrbz.core.appearance.UiTheme;
import com.github.lutzluca.btrbz.core.config.ConfigStore;
import com.github.lutzluca.btrbz.core.runtime.Activation;
import com.github.lutzluca.btrbz.core.runtime.FeatureRuntime;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.widgets.WidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.WidgetId;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetStateStore;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetsConfig;
import com.github.lutzluca.btrbz.core.widgets.manager.WidgetManagementScreen;
import com.github.lutzluca.btrbz.data.BazaarData;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.gui.screens.Screen;
import org.jetbrains.annotations.Nullable;

/** Single code-first registry of all UI preview stories. */
public final class UiStoryRegistry {
    private static final FeatureRuntime PREVIEW_RUNTIME = new FeatureRuntime(
        new Activation(() -> false, () -> false, _ -> {}),
        new BazaarData(), () -> {}, () -> {}, () -> {}, () -> {});

    private static final List<SceneSpec> SCENES = List.of(
        new SceneSpec(
            "scene/bazaar-main",
            "Bazaar: Main Menu",
            List.of("tracked_orders_list", "bookmarks", "order_limit", "alerts"),
            Map.of(),
            true),
        new SceneSpec(
            "scene/bazaar-item",
            "Bazaar: Item View",
            List.of("tracked_orders_list", "bookmarks", "product_context", "alerts"),
            Map.of(),
            true),
        new SceneSpec(
            "scene/bazaar-orders",
            "Bazaar: Manage Orders",
            List.of("order_value", "bookmarks", "alerts"),
            Map.of(),
            true),
        new SceneSpec(
            "scene/sign-entry",
            "Sign: Price & Presets",
            List.of("order_book_price", "order_presets"),
            Map.of("order_presets", "sign"),
            false));

    public record SceneSpec(
        String id,
        String title,
        List<String> widgetPaths,
        Map<String, String> profileOverrides,
        boolean showContainerGuide
    ) {}

    public record ResolvedScene(
        List<WidgetDefinition<?, ?, ?>> widgets,
        Map<WidgetId, String> profileOverrides,
        boolean showContainerGuide
    ) {}

    private UiStoryRegistry() {}

    static FeatureRuntime previewRuntime() {
        return PREVIEW_RUNTIME;
    }

    static @Nullable ResolvedScene resolveScene(String storyId) {
        var spec = SCENES.stream().filter(scene -> scene.id().equals(storyId)).findFirst().orElse(null);
        if (spec == null) {
            return null;
        }
        return resolveScene(spec);
    }

    private static ResolvedScene resolveScene(SceneSpec spec) {
        var allWidgets = BtrBz.widgetRuntime().registry().all();
        var widgets = new ArrayList<WidgetDefinition<?, ?, ?>>();
        var profiles = new LinkedHashMap<WidgetId, String>();
        for (var path : spec.widgetPaths()) {
            for (var widget : allWidgets) {
                if (widget.getId().identifier().getPath().equals(path)) {
                    widgets.add(widget);
                    String override = spec.profileOverrides().get(path);
                    if (override != null) {
                        profiles.put(widget.getId(), override);
                    }
                    break;
                }
            }
        }
        return new ResolvedScene(List.copyOf(widgets), Map.copyOf(profiles), spec.showContainerGuide());
    }

    public static List<UiStory> all() {
        var stories = new ArrayList<UiStory>();
        var registry = BtrBz.widgetRuntime().registry();

        for (var widget : registry.all()) {
            String slug = widget.getId().identifier().getPath();
            stories.add(new UiStory(
                "widget/" + slug,
                UiStory.Category.Widgets,
                widget.getDisplayName(),
                parent -> StorySurfaces.widget(widget, PREVIEW_RUNTIME, parent)));
        }

        for (var spec : SCENES) {
            stories.add(new UiStory(
                spec.id(),
                UiStory.Category.Scenes,
                spec.title(),
                parent -> {
                    var resolved = resolveScene(spec);
                    return StorySurfaces.scene(
                        spec.title(),
                        resolved.widgets(),
                        resolved.profileOverrides(),
                        resolved.showContainerGuide(),
                        PREVIEW_RUNTIME,
                        parent);
                }));
        }

        for (var widget : registry.all()) {
            String slug = widget.getId().identifier().getPath();
            stories.add(new UiStory(
                "settings/" + slug,
                UiStory.Category.Settings,
                widget.getDisplayName(),
                parent -> StorySurfaces.settings(widget, parent)));
        }

        stories.add(new UiStory(
            "screen/alerts-inbox",
            UiStory.Category.Screens,
            "Alerts: Inbox",
            parent -> StorySurfaces.nativeScreen(
                () -> AlertPreviewFixtures.create(parent, true),
                _ -> {})));

        stories.add(new UiStory(
            "screen/alerts-watching",
            UiStory.Category.Screens,
            "Alerts: Watching",
            parent -> StorySurfaces.nativeScreen(
                () -> AlertPreviewFixtures.create(parent, true),
                screen -> StorySurfaces.pressButton(screen, "Watching"))));

        stories.add(new UiStory(
            "screen/alerts-editor",
            UiStory.Category.Screens,
            "Alerts: Editor",
            parent -> StorySurfaces.nativeScreen(() -> {
                var screen = AlertPreviewFixtures.create(parent, true);
                screen.preselectProduct(AlertPreviewFixtures.sampleProduct());
                return screen;
            }, _ -> {})));

        stories.add(new UiStory(
            "screen/appearance-basics",
            UiStory.Category.Screens,
            "Appearance: Basics",
            parent -> StorySurfaces.nativeScreen(
                () -> createAppearanceScreen(parent, false),
                _ -> {})));

        stories.add(new UiStory(
            "screen/appearance-colors",
            UiStory.Category.Screens,
            "Appearance: Colors",
            parent -> StorySurfaces.nativeScreen(
                () -> createAppearanceScreen(parent, false),
                screen -> StorySurfaces.pressButton(screen, "Colors"))));

        stories.add(new UiStory(
            "screen/appearance-library",
            UiStory.Category.Screens,
            "Appearance: Library",
            parent -> StorySurfaces.nativeScreen(
                () -> createAppearanceScreen(parent, true),
                screen -> StorySurfaces.pressButton(screen, "Theme 3"))));

        stories.add(new UiStory(
            "screen/widget-manager",
            UiStory.Category.Screens,
            "Widget Manager",
            parent -> StorySurfaces.nativeScreen(
                () -> new WidgetManagementScreen(
                    parent,
                    BtrBz.widgetRuntime().registry(),
                    new WidgetStateStore(() -> ConfigStore.get().config().widgets, () -> {}),
                    PREVIEW_RUNTIME,
                    owner -> createAppearanceScreen(owner, false)),
                _ -> {})));

        stories.add(new UiStory(
            "screen/ui-controls",
            UiStory.Category.Screens,
            "UI Controls",
            parent -> StorySurfaces.nativeScreen(
                () -> new UiControlsPreviewScreen(parent),
                _ -> {})));

        stories.add(new UiStory(
            "screen/item-info-orderbook",
            UiStory.Category.Screens,
            "Item Info: Order Book",
            parent -> StorySurfaces.nativeScreen(
                () -> ItemInfoPreviewFixtures.orderBook(parent),
                _ -> {})));

        stories.add(new UiStory(
            "screen/item-info-history",
            UiStory.Category.Screens,
            "Item Info: History",
            parent -> StorySurfaces.nativeScreen(
                () -> ItemInfoPreviewFixtures.history(parent),
                _ -> {})));

        stories.add(new UiStory(
            "screen/item-info-history-volume",
            UiStory.Category.Screens,
            "Item Info: History + Volume",
            parent -> StorySurfaces.nativeScreen(
                () -> ItemInfoPreviewFixtures.historyWithVolume(parent),
                _ -> {})));

        stories.add(new UiStory(
            "screen/item-info-history-gaps",
            UiStory.Category.Screens,
            "Item Info: History (Gaps)",
            parent -> StorySurfaces.nativeScreen(
                () -> ItemInfoPreviewFixtures.historyWithGaps(parent),
                _ -> {})));

        return List.copyOf(stories);
    }

    public static List<UiStory> filter(List<UiStory> stories, @Nullable String query) {
        if (query == null || query.isBlank()) {
            return stories;
        }
        String needle = query.trim().toLowerCase(Locale.ROOT);
        return stories.stream()
            .filter(story -> story.id().toLowerCase(Locale.ROOT).contains(needle)
                || story.title().toLowerCase(Locale.ROOT).contains(needle))
            .toList();
    }

    public static ThemePreset resolveTheme(@Nullable String name) {
        if (name == null || name.isBlank()) {
            return ThemePreset.BtrBzDark;
        }
        String needle = name.trim().toLowerCase(Locale.ROOT);
        for (var preset : ThemePreset.values()) {
            if (preset.name().toLowerCase(Locale.ROOT).equals(needle)
                || preset.theme().name().toLowerCase(Locale.ROOT).equals(needle)) {
                return preset;
            }
        }
        throw new IllegalArgumentException("Unknown theme preset: " + name);
    }

    public static ConfigBackup applyPreviewConfig(UiTheme theme, boolean resetWidgets) {
        var config = ConfigStore.get().config();
        var backup = new ConfigBackup(config.widgets, config.appearance);
        if (resetWidgets) {
            config.widgets = new WidgetsConfig();
        }
        config.appearance = new AppearanceConfig();
        config.appearance.theme = theme;
        UiStyles.configure(theme);
        return backup;
    }

    public static void restoreConfig(ConfigBackup backup) {
        var config = ConfigStore.get().config();
        config.widgets = backup.widgets();
        config.appearance = backup.appearance();
        UiStyles.configure(backup.appearance().theme);
    }

    public record ConfigBackup(WidgetsConfig widgets, AppearanceConfig appearance) {}

    private static Screen createAppearanceScreen(@Nullable Screen parent, boolean populateLibrary) {
        var appearance = new AppearanceConfig();
        appearance.theme = ConfigStore.get().config().appearance.theme;
        if (populateLibrary) {
            for (int index = 1; index <= 4; index++) {
                appearance.savedThemes.add(appearance.theme.withName("Theme " + index));
            }
        }
        return new AppearanceScreen(
            parent,
            new AppearanceManager(() -> appearance, () -> {}),
            null,
            BtrBz.widgetRuntime().registry());
    }
}
