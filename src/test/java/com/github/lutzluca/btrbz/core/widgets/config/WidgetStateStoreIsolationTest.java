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

        isolated.setPlacement(definition, "default", moved);
        isolated.setActive(definition, false);
        isolated.setWidgetScaleOverride(definition, true);
        isolated.setWidgetScale(definition, 1.4);

        Assertions.assertEquals(moved, isolated.placement(definition, "default"));
        Assertions.assertFalse(isolated.isActive(definition));
        Assertions.assertEquals(1.4, isolated.widgetScale(definition), 0.0001);

        Assertions.assertTrue(isolated.isIsolated());
        isolated.resetConfig(definition);
        Assertions.assertEquals(moved, isolated.placement(definition, "default"));
        isolated.resetAll(definition);
        Assertions.assertEquals(initialPlacement, isolated.placement(definition, "default"));
        Assertions.assertEquals(0L, handle.contentChanges().revision());

        Assertions.assertEquals(initialPlacement, liveFrame.placements.get("default"));
        Assertions.assertTrue(liveFrame.enabled);
        Assertions.assertFalse(liveFrame.overrideScale);
        Assertions.assertEquals(1.0, liveFrame.scale, 0.0001);
    }

    @Test
    void collapsedStateRespectsCollapsibilityInvalidatesFrameCacheAndStaysIsolated() {
        var collapsibleId = WidgetId.of(Identifier.fromNamespaceAndPath("btrbz", "test_collapsible"));
        var fixedId = WidgetId.of(Identifier.fromNamespaceAndPath("btrbz", "test_non_collapsible"));
        var collapsibleFrame = new WidgetFrameConfig(WidgetPlacement.topLeft(0.1, 0.1));
        var fixedFrame = new WidgetFrameConfig(WidgetPlacement.topLeft(0.2, 0.2));
        fixedFrame.collapsed = true;

        var collapsible = definition(collapsibleId, collapsibleFrame, true);
        var fixed = definition(fixedId, fixedFrame, false);

        var config = new WidgetsConfig();
        var store = new WidgetStateStore(() -> config, () -> {}, () -> 0xAA000000, () -> 1.0);
        var token = store.frameChanges(collapsibleId);
        var fixedToken = store.frameChanges(fixedId);

        Assertions.assertFalse(store.isCollapsed(collapsible));
        Assertions.assertEquals(0L, token.revision());

        store.setCollapsed(collapsible, true);
        Assertions.assertTrue(store.isCollapsed(collapsible));
        Assertions.assertTrue(collapsibleFrame.collapsed);
        Assertions.assertEquals(1L, token.revision());

        // Setting the same state does not spuriously invalidate the frame cache token.
        store.setCollapsed(collapsible, true);
        Assertions.assertEquals(1L, token.revision());

        // Isolated store copies live collapsed state without mutating the live frame.
        var isolated = WidgetStateStore.isolated(new WidgetsConfig());
        Assertions.assertTrue(isolated.isCollapsed(collapsible));
        isolated.setCollapsed(collapsible, false);
        Assertions.assertFalse(isolated.isCollapsed(collapsible));
        Assertions.assertTrue(collapsibleFrame.collapsed);

        // Resetting frame restores default uncollapsed state and invalidates.
        store.resetFrame(collapsible);
        Assertions.assertFalse(store.isCollapsed(collapsible));
        Assertions.assertFalse(collapsibleFrame.collapsed);
        Assertions.assertEquals(2L, token.revision());

        // Non-collapsible definitions always report uncollapsed and ignore mutations.
        Assertions.assertFalse(store.isCollapsed(fixed));
        store.setCollapsed(fixed, true);
        store.toggleCollapsed(fixed);
        Assertions.assertFalse(store.isCollapsed(fixed));
        Assertions.assertEquals(0L, fixedToken.revision());
    }

    private static WidgetDefinition<String, WidgetFrameConfig, Void> definition(
        WidgetId id,
        WidgetFrameConfig frame,
        boolean collapsible
    ) {
        var handle = new WidgetConfigHandle<>(
            id,
            () -> frame,
            () -> new WidgetFrameConfig(WidgetPlacement.topLeft(0, 0)),
            value -> value,
            (_, _) -> {});
        var builder = WidgetDefinition.<String, WidgetFrameConfig, Void>builder(id, id.toString())
            .config(handle)
            .data(new WidgetDataSource<>() {
                @Override
                public CacheDependencies cacheDependencies() {
                    return CacheDependencies.none();
                }

                @Override
                public String snapshot(WidgetSession session) {
                    return "ok";
                }
            })
            .preview(() -> new WidgetPreview<>("ok", WidgetPreviewSessions.hud(), "default"))
            .viewFactory(() -> new WidgetView<>() {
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
            });
        if (collapsible) {
            builder.collapsible();
        }
        return builder.build();
    }
}
