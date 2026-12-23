package com.github.lutzluca.btrbz.core.widgets.manager;

import com.github.lutzluca.btrbz.core.widgets.TestWidgetDefinitions;
import com.github.lutzluca.btrbz.core.widgets.WidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.WidgetId;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetStateStore;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetsConfig;
import java.util.List;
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
}
