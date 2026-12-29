package com.github.lutzluca.btrbz.core.widgets;

import com.github.lutzluca.btrbz.cache.CacheDependencies;
import com.github.lutzluca.btrbz.core.widgets.cache.WidgetDataSource;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetConfigHandle;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetFrameConfig;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetPlacement;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetPreviewSessions;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** Shared headless widget definition builders for widget tests. */
public final class TestWidgetDefinitions {
    private TestWidgetDefinitions() {}

    public static WidgetDefinition<Object, WidgetFrameConfig, Void> stub(String id) {
        return stub(id, _ -> true);
    }

    public static WidgetDefinition<Object, WidgetFrameConfig, Void> collapsibleStub(String id) {
        var frame = new WidgetFrameConfig(WidgetPlacement.topLeft(0, 0));
        return stub(id, () -> frame, _ -> true, true);
    }

    public static WidgetDefinition<Object, WidgetFrameConfig, Void> stub(
        String id,
        Predicate<WidgetSession> supports
    ) {
        var frame = new WidgetFrameConfig(WidgetPlacement.topLeft(0, 0));
        return stub(id, () -> frame, supports);
    }

    public static WidgetDefinition<Object, WidgetFrameConfig, Void> stub(
        String id,
        Supplier<WidgetFrameConfig> frameSupplier,
        Predicate<WidgetSession> supports
    ) {
        return stub(id, frameSupplier, supports, false);
    }

    private static WidgetDefinition<Object, WidgetFrameConfig, Void> stub(
        String id,
        Supplier<WidgetFrameConfig> frameSupplier,
        Predicate<WidgetSession> supports,
        boolean collapsible
    ) {
        var widgetId = WidgetId.parse(id);
        var handle = new WidgetConfigHandle<>(
            widgetId,
            frameSupplier,
            () -> new WidgetFrameConfig(WidgetPlacement.topLeft(0, 0)),
            frame -> frame,
            (_, _) -> {});
        var builder = WidgetDefinition.<Object, WidgetFrameConfig, Void>builder(widgetId, id)
            .config(handle)
            .supports(supports)
            .data(constantSource(new Object()))
            .preview(() -> new WidgetPreview<>(new Object(), WidgetPreviewSessions.hud(), "default"))
            .viewFactory(() -> {
                throw new UnsupportedOperationException("No view configured for test stub " + id);
            })
            .actionHandler((_, _) -> {});
        if (collapsible) {
            builder.collapsible();
        }
        return builder.build();
    }

    public static <D> WidgetDataSource<D> constantSource(D value) {
        return new WidgetDataSource<>() {
            @Override
            public CacheDependencies cacheDependencies() {
                return CacheDependencies.none();
            }

            @Override
            public D snapshot(WidgetSession session) {
                return value;
            }
        };
    }
}
