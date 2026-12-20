package com.github.lutzluca.btrbz.core.widgets.manager;

import com.github.lutzluca.btrbz.cache.CacheDependencies;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitButton;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.widgets.WidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.WidgetId;
import com.github.lutzluca.btrbz.core.widgets.WidgetPreview;
import com.github.lutzluca.btrbz.core.widgets.cache.WidgetDataSource;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetConfigHandle;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetFrameConfig;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetStateStore;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetsConfig;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetPlacement;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetPreviewSessions;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

final class WidgetInspectorPanelFocusTest {
    @Test
    void rebuildPreservesKeyboardFocusAcrossResetConfirmation() {
        var stateStore = WidgetStateStore.isolated(new WidgetsConfig());
        var definition = stubWidget();
        var panel = new WidgetInspectorPanel(stateStore, new WidgetInspectorPanel.Callbacks() {
            @Override
            public boolean isCanvasVisible(WidgetId id) {
                return true;
            }

            @Override
            public String currentProfile(WidgetDefinition<?, ?, ?> def) {
                return "default";
            }

            @Override
            public void onCollapse() {}

            @Override
            public void onSelectWidget(WidgetId id) {}

            @Override
            public void onToggleCanvasVisibility(WidgetId id) {}

            @Override
            public void onSelectProfile(WidgetId id, String profile) {}

            @Override
            public void onResetAllClicked(WidgetDefinition<?, ?, ?> selected) {}

            @Override
            public void onStateChanged(boolean rebuildInspector) {}
        });

        panel.rebuild(true, false, List.of(definition), definition, false);
        var hostBefore = panel.host();
        Assertions.assertNotNull(hostBefore);
        var resetAll = findButton(hostBefore.root(), "Reset all");
        Assertions.assertNotNull(resetAll);

        hostBefore.focus(resetAll, true);
        Assertions.assertTrue(resetAll.isKeyboardFocused());

        panel.rebuild(true, false, List.of(definition), definition, true);
        var hostAfter = panel.host();
        Assertions.assertNotNull(hostAfter);
        var confirmReset = findButton(hostAfter.root(), "Confirm reset");
        Assertions.assertNotNull(confirmReset);
        Assertions.assertSame(confirmReset, hostAfter.focused());
        Assertions.assertTrue(hostAfter.isKeyboardFocusVisible());
    }

    private static @Nullable UiKitButton findButton(UiNode node, String label) {
        if (node instanceof UiKitButton button && label.equals(button.message().getString())) {
            return button;
        }
        for (var child : node.children()) {
            var match = findButton(child, label);
            if (match != null) {
                return match;
            }
        }
        return null;
    }

    private static WidgetDefinition<Object, WidgetFrameConfig, Void> stubWidget() {
        var id = WidgetId.parse("btrbz:test_widget");
        var handle = new WidgetConfigHandle<>(
            id,
            () -> new WidgetFrameConfig(WidgetPlacement.topLeft(0, 0)),
            () -> new WidgetFrameConfig(WidgetPlacement.topLeft(0, 0)),
            frame -> frame,
            (_, _) -> {});
        return WidgetDefinition.<Object, WidgetFrameConfig, Void>builder(id, "Test Widget")
            .config(handle)
            .supports(_ -> true)
            .data(new WidgetDataSource<>() {
                @Override
                public CacheDependencies cacheDependencies() {
                    return CacheDependencies.none();
                }

                @Override
                public Object snapshot(WidgetSession session) {
                    return new Object();
                }
            })
            .preview(() -> new WidgetPreview<>(new Object(), WidgetPreviewSessions.hud(), "default"))
            .viewFactory(() -> {
                throw new UnsupportedOperationException();
            })
            .actionHandler((_, _) -> {})
            .build();
    }
}
