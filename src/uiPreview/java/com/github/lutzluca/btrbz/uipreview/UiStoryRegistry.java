package com.github.lutzluca.btrbz.uipreview;

import com.github.lutzluca.btrbz.BtrBz;
import com.github.lutzluca.btrbz.cache.CacheDependencies;
import com.github.lutzluca.btrbz.core.alert.AlertPreviewFixtures;
import com.github.lutzluca.btrbz.core.config.ConfigStore;
import com.github.lutzluca.btrbz.core.iteminfo.ItemInfoPreviewFixtures;
import com.github.lutzluca.btrbz.core.orderbook.OrderBookHintConfig;
import com.github.lutzluca.btrbz.core.runtime.Activation;
import com.github.lutzluca.btrbz.core.runtime.FeatureRuntime;
import com.github.lutzluca.btrbz.core.widgets.WidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.WidgetId;
import com.github.lutzluca.btrbz.core.widgets.cache.WidgetDataSource;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetStateStore;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetsConfig;
import com.github.lutzluca.btrbz.core.widgets.data.BazaarWidgetViewData.OrdersData;
import com.github.lutzluca.btrbz.core.widgets.data.OrdersWidgetData;
import com.github.lutzluca.btrbz.core.widgets.manager.WidgetManagementScreen;
import com.github.lutzluca.btrbz.core.widgets.manager.WidgetScenarios;
import com.github.lutzluca.btrbz.core.widgets.orderbook.OrderBookPriceWidgetConfig;
import com.github.lutzluca.btrbz.core.widgets.orderbook.OrderBookPriceWidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.orderbook.OrderBookWidgetData;
import com.github.lutzluca.btrbz.core.widgets.productcontext.ProductContextWidgetConfig;
import com.github.lutzluca.btrbz.core.widgets.productcontext.ProductContextWidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import com.github.lutzluca.btrbz.core.widgets.trackedorders.TrackedOrdersWidgetConfig;
import com.github.lutzluca.btrbz.core.widgets.trackedorders.TrackedOrdersWidgetDefinition;
import com.github.lutzluca.btrbz.data.BazaarData;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/** Single code-first registry of all UI preview stories. */
public final class UiStoryRegistry {
    private static final String SCENE_PREFIX = "scene/";
    private static final FeatureRuntime PREVIEW_RUNTIME = new FeatureRuntime(
        new Activation(() -> false, () -> false, _ -> {}),
        new BazaarData(), () -> {}, () -> {}, () -> {}, () -> {});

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
        if (!storyId.startsWith(SCENE_PREFIX)) {
            return null;
        }
        var spec = WidgetScenarios.findSpecific(storyId.substring(SCENE_PREFIX.length()));
        if (spec == null) {
            return null;
        }
        var resolved = WidgetScenarios.resolve(spec, BtrBz.widgetRuntime().registry().all());
        return new ResolvedScene(resolved.widgets(), resolved.profiles(), resolved.containerGuide());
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
            if (widget.isCollapsible()) {
                stories.add(new UiStory(
                    "widget-collapsed/" + slug,
                    UiStory.Category.Widgets,
                    widget.getDisplayName() + " (Collapsed)",
                    parent -> StorySurfaces.widget(widget, true, PREVIEW_RUNTIME, parent)));
            }
        }

        stories.add(new UiStory(
            "widget/tracked_orders_narrow",
            UiStory.Category.Widgets,
            "Tracked Orders (Narrow 180px)",
            parent -> {
                var narrowConfig = new TrackedOrdersWidgetConfig();
                narrowConfig.contentWidth = 180;
                narrowConfig.visibleRows = 3;
                var source = new WidgetDataSource<OrdersData>() {
                    @Override
                    public CacheDependencies cacheDependencies() {
                        return CacheDependencies.none();
                    }

                    @Override
                    public OrdersData snapshot(WidgetSession session) {
                        return OrdersWidgetData.preview();
                    }
                };
                var narrowWidget = TrackedOrdersWidgetDefinition.create(source, null, () -> narrowConfig);
                return StorySurfaces.widget(narrowWidget, false, PREVIEW_RUNTIME, parent);
            }));

        stories.add(new UiStory(
            "widget/product_context_detailed",
            UiStory.Category.Widgets,
            "Product Context (Detailed)",
            parent -> {
                var detailedConfig = new ProductContextWidgetConfig();
                detailedConfig.mode = ProductContextWidgetConfig.Mode.Detailed;
                var detailedWidget = ProductContextWidgetDefinition.create(new BazaarData(), () -> detailedConfig);
                return StorySurfaces.widget(detailedWidget, false, PREVIEW_RUNTIME, parent);
            }));

        for (var hintMode : OrderBookHintConfig.Mode.values()) {
            String slug = hintMode.name().toLowerCase(Locale.ROOT);
            stories.add(new UiStory(
                "widget/order_book_hint_" + slug,
                UiStory.Category.Widgets,
                "Order Book Hint (" + hintMode.name() + ")",
                parent -> {
                    var bookConfig = new OrderBookPriceWidgetConfig();
                    var hints = new OrderBookHintConfig();
                    hints.mode = hintMode;
                    var source = new WidgetDataSource<OrderBookWidgetData.Snapshot>() {
                        @Override
                        public CacheDependencies cacheDependencies() {
                            return CacheDependencies.none();
                        }

                        @Override
                        public OrderBookWidgetData.Snapshot snapshot(WidgetSession session) {
                            return OrderBookWidgetData.preview();
                        }
                    };
                    var bookWidget = OrderBookPriceWidgetDefinition.create(source, null, () -> bookConfig, () -> hints);
                    return StorySurfaces.widget(bookWidget, false, PREVIEW_RUNTIME, parent);
                }));
        }

        for (var spec : WidgetScenarios.SPECIFIC) {
            stories.add(new UiStory(
                SCENE_PREFIX + spec.id(),
                UiStory.Category.Scenes,
                spec.storyTitle(),
                parent -> {
                    var resolved = WidgetScenarios.resolve(spec, registry.all());
                    return StorySurfaces.scene(
                        spec.storyTitle(),
                        resolved.widgets(),
                        resolved.profiles(),
                        resolved.containerGuide(),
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
            parent -> StorySurfaces.nativeScreen(() -> {
                var screen = AlertPreviewFixtures.create(parent, true);
                screen.openWatching();
                return screen;
            }, _ -> {})));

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
            "screen/widget-manager",
            UiStory.Category.Screens,
            "Widget Manager",
            parent -> StorySurfaces.nativeScreen(
                () -> new WidgetManagementScreen(
                    parent,
                    BtrBz.widgetRuntime().registry(),
                    WidgetStateStore.isolated(new WidgetsConfig()),
                    PREVIEW_RUNTIME),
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
            "screen/item-info-orderbook-quote",
            UiStory.Category.Screens,
            "Item Info: Order Book + Quote",
            parent -> StorySurfaces.nativeScreen(
                () -> ItemInfoPreviewFixtures.orderBookWithQuote(parent),
                _ -> {})));

        stories.add(new UiStory(
            "screen/preset-sets",
            UiStory.Category.Screens,
            "Quantity Presets",
            parent -> StorySurfaces.nativeScreen(
                () -> ScreenPreviewFixtures.presetSets(parent),
                _ -> {})));

        stories.add(new UiStory(
            "screen/profile-management",
            UiStory.Category.Screens,
            "SkyBlock Profiles",
            parent -> StorySurfaces.nativeScreen(
                () -> ScreenPreviewFixtures.profileManagement(parent),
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
        var needles = new ArrayList<String>();
        for (var part : query.split(",")) {
            String trimmed = part.trim().toLowerCase(Locale.ROOT);
            if (!trimmed.isEmpty()) {
                needles.add(trimmed);
            }
        }
        if (needles.isEmpty()) {
            return stories;
        }
        return stories.stream()
            .filter(story -> {
                String id = story.id().toLowerCase(Locale.ROOT);
                String title = story.title().toLowerCase(Locale.ROOT);
                for (var needle : needles) {
                    if (id.contains(needle) || title.contains(needle)) {
                        return true;
                    }
                }
                return false;
            })
            .toList();
    }

    public static ConfigBackup applyPreviewConfig(boolean resetWidgets) {
        var config = ConfigStore.get().config();
        var backup = new ConfigBackup(config.widgets);
        if (resetWidgets) {
            config.widgets = new WidgetsConfig();
        }
        return backup;
    }

    public static void restoreConfig(ConfigBackup backup) {
        var config = ConfigStore.get().config();
        config.widgets = backup.widgets();
    }

    public record ConfigBackup(WidgetsConfig widgets) {}
}
