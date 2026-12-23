package com.github.lutzluca.btrbz.core.widgets.config;

import com.github.lutzluca.btrbz.cache.CacheDependencies;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.widgets.WidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.WidgetId;
import com.github.lutzluca.btrbz.core.widgets.cache.WidgetDataSource;
import com.github.lutzluca.btrbz.core.widgets.dailylimit.DailyLimitWidgetConfig;
import com.github.lutzluca.btrbz.core.widgets.orderbook.OrderBookPriceWidgetConfig;
import com.github.lutzluca.btrbz.core.widgets.presets.OrderPresetsWidgetConfig;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetDisplayOptions.NumberStyle;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.Supplier;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayName("Widget config handle")
class WidgetConfigHandleTest {
    @Nested
    @DisplayName("preference resets")
    class PreferenceResets {
        @Test
        @DisplayName("preserve durable preset volumes")
        void preservesPresetVolumes() {
            var config = new OrderPresetsWidgetConfig();
            config.contentWidth = 91;
            config.volumes.addAll(List.of(64, 1024));
            var changes = new AtomicInteger();
            var liveHandle = handle(
                WidgetId.parse("btrbz:presets"), () -> config,
                OrderPresetsWidgetConfig::new, value -> value.frame,
                OrderPresetsWidgetConfig::resetPreferences);
            var bound = liveHandle.bound(changes::incrementAndGet);

            bound.resetPreferences();

            Assertions.assertEquals(50, config.contentWidth);
            Assertions.assertEquals(5, config.visibleRows);
            Assertions.assertEquals(List.of(64, 1024), config.volumes);
            Assertions.assertEquals(1, changes.get());
            Assertions.assertEquals(1L, liveHandle.contentChanges().revision());
        }

        @Test
        @DisplayName("preserve daily accounting state")
        void preservesDailyUsage() {
            var config = new DailyLimitWidgetConfig();
            config.numberStyle = NumberStyle.Exact;
            config.usedToday = 1234;
            config.lastResetEpochDay = 99;
            var bound = handle(
                WidgetId.parse("btrbz:daily"), () -> config,
                DailyLimitWidgetConfig::new, value -> value.frame,
                DailyLimitWidgetConfig::resetPreferences).bound(() -> {});

            bound.resetPreferences();

            Assertions.assertEquals(NumberStyle.Compact, config.numberStyle);
            Assertions.assertEquals(1234, config.usedToday);
            Assertions.assertEquals(99, config.lastResetEpochDay);
        }

        @Test
        @DisplayName("reset all routes content and frame changes through their owners")
        void resetsFrameAppearanceOverrides() {
            var widgets = new WidgetsConfig();
            var config = widgets.orderBookPrice;
            config.contentWidth = 600;
            config.visibleRows = 3;
            config.showOrderCount = false;
            config.sideDisplay = OrderBookPriceWidgetConfig.EmbeddedSideDisplay.Both;
            config.frame.overrideScale = true;
            config.frame.scale = 1.7;
            config.frame.backgroundOverride = 0xAA102030;
            var id = WidgetId.parse("btrbz:order_book_price");
            var handle = handle(
                id, () -> config, OrderBookPriceWidgetConfig::new,
                value -> value.frame, OrderBookPriceWidgetConfig::resetPreferences);
            var definition = WidgetDefinition.<Object, OrderBookPriceWidgetConfig, Void>builder(id, "Order Book Price")
                .config(handle)
                .data(source())
                .preview(() -> null)
                .viewFactory(() -> null)
                .build();
            var store = new WidgetStateStore(() -> widgets, () -> {});

            store.resetAll(definition);

            Assertions.assertEquals(1, handle.contentChanges().revision());
            Assertions.assertEquals(1, store.frameChanges(id).revision());
            Assertions.assertFalse(config.frame.overrideScale);
            Assertions.assertEquals(1.0, config.frame.scale);
            Assertions.assertFalse(store.hasBackgroundOverride(definition));
            Assertions.assertEquals(UiStyles.palette().panelBackground(), store.backgroundColor(definition));
            Assertions.assertEquals(220, config.contentWidth);
            Assertions.assertEquals(8, config.visibleRows);
            Assertions.assertTrue(config.showOrderCount);
            Assertions.assertEquals(OrderBookPriceWidgetConfig.EmbeddedSideDisplay.Relevant, config.sideDisplay);
            Assertions.assertTrue(config.frame.enabled);
        }
    }

    @Test
    @DisplayName("bound handles track config replacement and share the live change token")
    void boundHandlesTrackReplacement() {
        var holder = new OrderPresetsWidgetConfig[]{new OrderPresetsWidgetConfig()};
        var changes = new AtomicInteger();
        var live = handle(
            WidgetId.parse("btrbz:presets"), () -> holder[0],
            OrderPresetsWidgetConfig::new, value -> value.frame,
            OrderPresetsWidgetConfig::resetPreferences);
        var bound = live.bound(changes::incrementAndGet);

        var replacement = new OrderPresetsWidgetConfig();
        holder[0] = replacement;
        bound.mutate(cfg -> cfg.contentWidth = 77);

        Assertions.assertSame(replacement, bound.current());
        Assertions.assertEquals(77, replacement.contentWidth);
        Assertions.assertEquals(1, changes.get());
        Assertions.assertEquals(1L, live.contentChanges().revision());
    }

    @Test
    @DisplayName("isolated handles never mutate live config or live change tokens")
    void isolatedHandlesNeverMutateLiveConfig() {
        var liveConfig = new OrderPresetsWidgetConfig();
        liveConfig.contentWidth = 88;
        var live = handle(
            WidgetId.parse("btrbz:presets"), () -> liveConfig,
            OrderPresetsWidgetConfig::new, value -> value.frame,
            OrderPresetsWidgetConfig::resetPreferences);
        var isolated = live.isolated();

        isolated.mutate(cfg -> cfg.contentWidth = 42);
        isolated.resetPreferences();

        Assertions.assertEquals(88, liveConfig.contentWidth);
        Assertions.assertEquals(0L, live.contentChanges().revision());
        Assertions.assertEquals(2L, isolated.contentChanges().revision());
    }

    private static <C> WidgetConfigHandle<C> handle(
        WidgetId id,
        Supplier<C> current,
        Supplier<C> defaults,
        Function<C, WidgetFrameConfig> frame,
        WidgetPreferenceReset<C> reset
    ) {
        return new WidgetConfigHandle<>(id, current, defaults, frame, reset);
    }

    private static WidgetDataSource<Object> source() {
        return new WidgetDataSource<>() {
            @Override
            public CacheDependencies cacheDependencies() {
                return CacheDependencies.none();
            }

            @Override
            public Object snapshot(WidgetSession session) {
                return new Object();
            }
        };
    }
}
