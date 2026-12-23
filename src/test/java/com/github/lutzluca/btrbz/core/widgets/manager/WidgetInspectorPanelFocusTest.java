package com.github.lutzluca.btrbz.core.widgets.manager;

import com.github.lutzluca.btrbz.core.widgets.TestWidgetDefinitions;
import com.github.lutzluca.btrbz.core.widgets.WidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.WidgetId;
import com.github.lutzluca.btrbz.core.widgets.WidgetRegistry;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetStateStore;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetsConfig;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

final class WidgetInspectorPanelFocusTest {
    @Test
    void rebuildPreservesKeyboardFocusAcrossResetConfirmation() {
        var stateStore = WidgetStateStore.isolated(new WidgetsConfig());
        var definition = TestWidgetDefinitions.stub("btrbz:test_widget");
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
        var resetAll = panel.focusTarget("selected.resetAll");
        Assertions.assertNotNull(resetAll);

        hostBefore.focus(resetAll, true);
        Assertions.assertTrue(resetAll.isKeyboardFocused());

        panel.rebuild(true, false, List.of(definition), definition, true);
        var hostAfter = panel.host();
        Assertions.assertNotNull(hostAfter);
        var confirmReset = panel.focusTarget("selected.resetAll");
        Assertions.assertNotNull(confirmReset);
        Assertions.assertNotSame(resetAll, confirmReset);
        Assertions.assertSame(confirmReset, hostAfter.focused());
        Assertions.assertTrue(hostAfter.isKeyboardFocusVisible());
    }

    @Test
    void editorCachesHostOptionsAcrossFramesUntilEditorStateChanges() {
        var first = TestWidgetDefinitions.stub("btrbz:first");
        var second = TestWidgetDefinitions.stub("btrbz:second");
        var registry = WidgetRegistry.of(first, second);
        var stateStore = WidgetStateStore.isolated(new WidgetsConfig());
        var editor = new WidgetEditor(registry, stateStore, false, () -> {});

        editor.open(List.of(first, second), Map.of(first.getId(), "default"), first.getId());
        var initial = editor.hostOptions();
        Assertions.assertSame(initial, editor.hostOptions());

        editor.open(List.of(first, second), Map.of(first.getId(), "sign"), second.getId());
        var updated = editor.hostOptions();
        Assertions.assertNotSame(initial, updated);
        Assertions.assertSame(updated, editor.hostOptions());
        Assertions.assertEquals(second.getId(), updated.selectedWidget());
        Assertions.assertEquals("sign", updated.placementProfiles().get(first.getId()));
    }
}
