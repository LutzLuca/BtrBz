package com.github.lutzluca.btrbz.core.widgets.manager;

import com.github.lutzluca.btrbz.core.ui.kit.UiCheckbox;
import com.github.lutzluca.btrbz.core.widgets.TestWidgetDefinitions;
import com.github.lutzluca.btrbz.core.widgets.WidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.WidgetId;
import com.github.lutzluca.btrbz.core.widgets.WidgetRegistry;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetStateStore;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetsConfig;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetCanvas;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetPlacement;
import com.github.lutzluca.btrbz.core.widgets.runtime.WidgetRenderResult;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetChrome;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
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

    @Test
    void editorExposesCollapsedToggleOnlyForCollapsibleWidgetsAndPersistsResetAndDrag() {
        var saves = new AtomicInteger();
        var collapsible = TestWidgetDefinitions.collapsibleStub("btrbz:collapsible");
        var hud = TestWidgetDefinitions.stub("btrbz:hud_only");
        var registry = WidgetRegistry.of(collapsible, hud);
        var config = new WidgetsConfig();
        var stateStore = new WidgetStateStore(() -> config, saves::incrementAndGet, () -> 0xAA000000, () -> 1.0);
        var initialPlacement = WidgetPlacement.topLeft(0.1, 0.2);
        stateStore.setPlacement(collapsible, "default", initialPlacement);

        var editor = new WidgetEditor(registry, stateStore, false, () -> {}, () -> true);
        editor.open(List.of(collapsible, hud), Map.of(), hud.getId());
        Assertions.assertNull(editor.inspector().focusTarget("selected.collapsed"));

        // Toggling collapsed alone marks the edit session dirty and persists on close.
        editor.open(List.of(collapsible, hud), Map.of(), collapsible.getId());
        var collapsedNode = editor.inspector().focusTarget("selected.collapsed");
        Assertions.assertInstanceOf(UiCheckbox.class, collapsedNode);
        var collapsedCheckbox = (UiCheckbox) collapsedNode;
        Assertions.assertFalse(collapsedCheckbox.checked());

        var inspectorHost = editor.inspector().host();
        Assertions.assertNotNull(inspectorHost);
        inspectorHost.focus(collapsedCheckbox, true);
        Assertions.assertTrue(editor.keyPressed(new KeyEvent(InputConstants.KEY_RETURN, 0, 0)));
        Assertions.assertTrue(stateStore.isCollapsed(collapsible));
        Assertions.assertTrue(collapsedCheckbox.checked());
        editor.close();
        Assertions.assertEquals(1, saves.get());
        Assertions.assertTrue(collapsible.frame().collapsed);

        // Reopening shows the checkbox checked, dragging moves the collapsed strip, and Reset all uncollapses.
        editor.open(List.of(collapsible, hud), Map.of(), collapsible.getId());
        var reopenedCheckbox = (UiCheckbox) editor.inspector().focusTarget("selected.collapsed");
        Assertions.assertNotNull(reopenedCheckbox);
        Assertions.assertTrue(reopenedCheckbox.checked());

        var canvas = new WidgetCanvas(0, 0, 400, 300);
        var stripBounds = initialPlacement.resolve(
            canvas.width(), canvas.height(), 120, WidgetChrome.COLLAPSED_MIN_HEIGHT);
        editor.updateCanvasState(
            canvas,
            List.of(new WidgetRenderResult(
                collapsible, "default", stripBounds, 120, WidgetChrome.COLLAPSED_MIN_HEIGHT, 1.0)));

        var down = new MouseButtonEvent(
            stripBounds.x() + 10, stripBounds.y() + 8, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
        var move = new MouseButtonEvent(
            stripBounds.x() + 90, stripBounds.y() + 60, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
        Assertions.assertTrue(editor.mouseClicked(down, false));
        Assertions.assertTrue(editor.mouseDragged(move, 80, 52));
        Assertions.assertTrue(editor.mouseReleased(move));
        Assertions.assertTrue(stateStore.isCollapsed(collapsible));
        Assertions.assertNotEquals(initialPlacement, stateStore.placement(collapsible, "default"));

        // Confirming Reset all restores uncollapsed state and rebuilds the checkbox unchecked.
        var resetHost = editor.inspector().host();
        Assertions.assertNotNull(resetHost);
        resetHost.focus(editor.inspector().focusTarget("selected.resetAll"), true);
        Assertions.assertTrue(editor.keyPressed(new KeyEvent(InputConstants.KEY_RETURN, 0, 0)));
        Assertions.assertTrue(editor.keyPressed(new KeyEvent(InputConstants.KEY_RETURN, 0, 0)));
        Assertions.assertFalse(stateStore.isCollapsed(collapsible));
        var resetCheckbox = (UiCheckbox) editor.inspector().focusTarget("selected.collapsed");
        Assertions.assertNotNull(resetCheckbox);
        Assertions.assertFalse(resetCheckbox.checked());

        editor.close();
        Assertions.assertEquals(2, saves.get());
        Assertions.assertFalse(collapsible.frame().collapsed);
    }
}
