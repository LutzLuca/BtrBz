package com.github.lutzluca.btrbz.core.widgets.config;

import com.github.lutzluca.btrbz.cache.CacheDependencies;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.widgets.WidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.WidgetId;
import com.github.lutzluca.btrbz.core.widgets.WidgetPreview;
import com.github.lutzluca.btrbz.core.widgets.WidgetView;
import com.github.lutzluca.btrbz.core.widgets.cache.WidgetDataSource;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetPlacement;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetPreviewSessions;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import java.util.function.Consumer;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class WidgetStateStoreIsolationTest {
    @Test
    void isolatedStoreDoesNotMutateLiveDefinitionFrame() {
        var id = WidgetId.of(Identifier.fromNamespaceAndPath("btrbz", "test_isolated"));
        var initialPlacement = WidgetPlacement.fromAbsolute(10, 20, 400, 300, 80, 40);
        var liveFrame = new WidgetFrameConfig(initialPlacement);
        liveFrame.enabled = true;
        liveFrame.scale = 1.0;

        var handle = new WidgetConfigHandle<>(
            id,
            () -> liveFrame,
            () -> new WidgetFrameConfig(initialPlacement),
            frame -> frame,
            (_, _) -> Assertions.fail("Preview reset reached live preferences"));

        WidgetDataSource<String> source = new WidgetDataSource<>() {
            @Override
            public CacheDependencies cacheDependencies() {
                return CacheDependencies.none();
            }

            @Override
            public String snapshot(WidgetSession session) {
                return "ok";
            }
        };

        var definition = WidgetDefinition.<String, WidgetFrameConfig, Void>builder(id, "Test")
            .config(handle)
            .data(source)
            .preview(() -> new WidgetPreview<>("ok", WidgetPreviewSessions.hud(), "default"))
            .viewFactory(() -> new WidgetView<String, WidgetFrameConfig, Void>() {
                private final UiFlow root = UiFlow.vertical(UiSizing.fixed(10), UiSizing.fixed(10));

                @Override
                public UiNode root() {
                    return this.root;
                }

                @Override
                public void update(
                    String data,
                    WidgetFrameConfig config,
                    WidgetSession session,
                    Consumer<Void> actions
                ) {}
            })
            .build();

        var isolated = WidgetStateStore.isolated(new WidgetsConfig());
        var moved = WidgetPlacement.fromAbsolute(200, 150, 400, 300, 80, 40);

        isolated.setPlacement(definition, "default", moved, true);
        isolated.setActive(definition, false, true);
        isolated.setWidgetScaleOverride(definition, true, true);
        isolated.setWidgetScale(definition, 1.4, true);

        Assertions.assertEquals(moved, isolated.placement(definition, "default"));
        Assertions.assertFalse(isolated.isActive(definition));
        Assertions.assertEquals(1.4, isolated.widgetScale(definition), 0.0001);

        Assertions.assertTrue(isolated.isIsolated());
        isolated.resetConfig(definition, true);
        Assertions.assertEquals(moved, isolated.placement(definition, "default"));
        isolated.resetAll(definition, true);
        Assertions.assertEquals(initialPlacement, isolated.placement(definition, "default"));
        Assertions.assertEquals(0L, handle.contentChanges().revision());

        Assertions.assertEquals(initialPlacement, liveFrame.placements.get("default"));
        Assertions.assertTrue(liveFrame.enabled);
        Assertions.assertFalse(liveFrame.overrideScale);
        Assertions.assertEquals(1.0, liveFrame.scale, 0.0001);
    }
}
