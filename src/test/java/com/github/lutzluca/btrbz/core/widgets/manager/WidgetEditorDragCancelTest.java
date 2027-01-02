package com.github.lutzluca.btrbz.core.widgets.manager;

import com.github.lutzluca.btrbz.core.widgets.TestWidgetDefinitions;
import com.github.lutzluca.btrbz.core.widgets.WidgetRegistry;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetStateStore;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetsConfig;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetBounds;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetCanvas;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetPlacement;
import com.github.lutzluca.btrbz.core.widgets.runtime.WidgetRenderResult;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("WidgetEditor drag rollback and cancel")
final class WidgetEditorDragCancelTest {

    @Test
    void escapeDuringCleanWidgetDragRestoresPlacementClearsDirtyAndKeepsEditorOpen() {
        var saves = new AtomicInteger();
        var closedCount = new AtomicInteger();
        var widget = TestWidgetDefinitions.stub("btrbz:first");
        var registry = WidgetRegistry.of(widget);
        var widgetsConfig = new WidgetsConfig();
        var stateStore = new WidgetStateStore(
            () -> widgetsConfig, saves::incrementAndGet, () -> 0xAA000000, () -> 1.0);
        var initialPlacement = WidgetPlacement.topLeft(0.1, 0.2);
        stateStore.setPlacement(widget, "default", initialPlacement);

        var editor = new WidgetEditor(registry, stateStore, false, closedCount::incrementAndGet, () -> true);
        var canvas = new WidgetCanvas(0, 0, 400, 300);
        var initialBounds = initialPlacement.resolve(canvas.width(), canvas.height(), 80, 40);
        editor.open(List.of(widget), Map.of(widget.getId(), "default"), widget.getId());
        editor.updateCanvasState(
            canvas,
            List.of(new WidgetRenderResult(widget, "default", initialBounds, 80, 40, 1.0)));

        var startClick = leftMouse(initialBounds.x() + 10, initialBounds.y() + 10);
        Assertions.assertTrue(editor.mouseClicked(startClick, false));
        Assertions.assertTrue(editor.isDragging());

        var dragEvent = leftMouse(initialBounds.x() + 120, initialBounds.y() + 90);
        Assertions.assertTrue(editor.mouseDragged(dragEvent, 110, 80));
        Assertions.assertNotEquals(initialPlacement, stateStore.placement(widget, "default"));
        // Persisted widget frame stays untouched while the drag is still in preview.
        Assertions.assertEquals(initialPlacement, widget.frame().placements.get("default"));

        // First Esc cancels the drag, restores pre-drag placement, and keeps the editor open.
        Assertions.assertTrue(editor.keyPressed(escapeKey()));
        Assertions.assertTrue(editor.isOpen());
        Assertions.assertFalse(editor.isDragging());
        Assertions.assertEquals(0, closedCount.get());
        Assertions.assertEquals(initialPlacement, stateStore.placement(widget, "default"));

        // Subsequent drag and mouse release for the cancelled drag are consumed without moving or marking dirty.
        Assertions.assertTrue(editor.mouseDragged(leftMouse(initialBounds.x() + 160, initialBounds.y() + 110), 40, 20));
        Assertions.assertEquals(initialPlacement, stateStore.placement(widget, "default"));
        Assertions.assertTrue(editor.mouseReleased(leftMouse(initialBounds.x() + 160, initialBounds.y() + 110)));
        Assertions.assertEquals(initialPlacement, stateStore.placement(widget, "default"));

        // Second Esc closes normally and skips saving because the session was clean before the cancelled drag.
        Assertions.assertTrue(editor.keyPressed(escapeKey()));
        Assertions.assertFalse(editor.isOpen());
        Assertions.assertEquals(1, closedCount.get());
        Assertions.assertEquals(0, saves.get());
    }

    @Test
    void escapeDuringWidgetDragPreservesPriorSessionEditsAndDirtyState() {
        var saves = new AtomicInteger();
        var closedCount = new AtomicInteger();
        var first = TestWidgetDefinitions.stub("btrbz:first");
        var second = TestWidgetDefinitions.stub("btrbz:second");
        var registry = WidgetRegistry.of(first, second);
        var widgetsConfig = new WidgetsConfig();
        var stateStore = new WidgetStateStore(
            () -> widgetsConfig, saves::incrementAndGet, () -> 0xAA000000, () -> 1.0);
        var firstInitial = WidgetPlacement.topLeft(0.05, 0.05);
        var secondInitial = WidgetPlacement.topLeft(0.5, 0.5);
        stateStore.setPlacement(first, "default", firstInitial);
        stateStore.setPlacement(second, "default", secondInitial);

        var editor = new WidgetEditor(registry, stateStore, false, closedCount::incrementAndGet, () -> true);
        var canvas = new WidgetCanvas(0, 0, 400, 300);
        var firstBounds = firstInitial.resolve(canvas.width(), canvas.height(), 60, 30);
        var secondBounds = secondInitial.resolve(canvas.width(), canvas.height(), 60, 30);
        editor.open(List.of(first, second), Map.of(), first.getId());
        editor.updateCanvasState(
            canvas,
            List.of(
                new WidgetRenderResult(first, "default", firstBounds, 60, 30, 1.0),
                new WidgetRenderResult(second, "default", secondBounds, 60, 30, 1.0)));

        // First edit completes normally, making the session dirty.
        Assertions.assertTrue(editor.mouseClicked(leftMouse(firstBounds.x() + 5, firstBounds.y() + 5), false));
        Assertions.assertTrue(editor.mouseDragged(leftMouse(firstBounds.x() + 55, firstBounds.y() + 35), 50, 30));
        Assertions.assertTrue(editor.mouseReleased(leftMouse(firstBounds.x() + 55, firstBounds.y() + 35)));
        var firstMoved = stateStore.placement(first, "default");
        Assertions.assertNotEquals(firstInitial, firstMoved);
        Assertions.assertEquals(0, saves.get());

        // Second drag is cancelled with Esc; only the second widget rolls back, prior edit stays dirty.
        Assertions.assertTrue(editor.mouseClicked(leftMouse(secondBounds.x() + 5, secondBounds.y() + 5), false));
        Assertions.assertTrue(editor.mouseDragged(leftMouse(secondBounds.x() + 70, secondBounds.y() + 40), 65, 35));
        Assertions.assertNotEquals(secondInitial, stateStore.placement(second, "default"));

        Assertions.assertTrue(editor.keyPressed(escapeKey()));
        Assertions.assertTrue(editor.isOpen());
        Assertions.assertEquals(secondInitial, stateStore.placement(second, "default"));
        Assertions.assertEquals(firstMoved, stateStore.placement(first, "default"));
        Assertions.assertTrue(editor.mouseReleased(leftMouse(secondBounds.x() + 70, secondBounds.y() + 40)));

        // Closing via second Esc saves the earlier edit exactly once.
        Assertions.assertTrue(editor.keyPressed(escapeKey()));
        Assertions.assertFalse(editor.isOpen());
        Assertions.assertEquals(1, closedCount.get());
        Assertions.assertEquals(1, saves.get());
        Assertions.assertEquals(firstMoved, stateStore.placement(first, "default"));
        Assertions.assertEquals(secondInitial, stateStore.placement(second, "default"));
    }

    @Test
    void escapeDuringDragPreservesIndependentKeyboardSettingEditMadeDuringDrag() {
        var saves = new AtomicInteger();
        var closedCount = new AtomicInteger();
        var widget = TestWidgetDefinitions.stub("btrbz:first");
        var registry = WidgetRegistry.of(widget);
        var widgetsConfig = new WidgetsConfig();
        var stateStore = new WidgetStateStore(
            () -> widgetsConfig, saves::incrementAndGet, () -> 0xAA000000, () -> 1.0);
        var initialPlacement = WidgetPlacement.topLeft(0.1, 0.2);
        stateStore.setPlacement(widget, "default", initialPlacement);
        double initialGlobalScale = stateStore.globalFineTuneScale();

        var editor = new WidgetEditor(registry, stateStore, false, closedCount::incrementAndGet, () -> true);
        var canvas = new WidgetCanvas(0, 0, 400, 300);
        var initialBounds = initialPlacement.resolve(canvas.width(), canvas.height(), 80, 40);
        editor.open(List.of(widget), Map.of(widget.getId(), "default"), widget.getId());
        editor.updateCanvasState(
            canvas,
            List.of(new WidgetRenderResult(widget, "default", initialBounds, 80, 40, 1.0)));

        // Start a drag in a clean session, then make an independent keyboard edit while dragging.
        Assertions.assertTrue(editor.mouseClicked(leftMouse(initialBounds.x() + 10, initialBounds.y() + 10), false));
        Assertions.assertTrue(editor.mouseDragged(leftMouse(initialBounds.x() + 120, initialBounds.y() + 90), 110, 80));
        Assertions.assertNotEquals(initialPlacement, stateStore.placement(widget, "default"));

        var inspectorHost = editor.inspector().host();
        var globalScaleSlider = editor.inspector().focusTarget("global.scale");
        Assertions.assertNotNull(inspectorHost);
        Assertions.assertNotNull(globalScaleSlider);
        inspectorHost.focus(globalScaleSlider, true);
        Assertions.assertTrue(editor.keyPressed(new KeyEvent(InputConstants.KEY_RIGHT, 0, 0)));
        Assertions.assertTrue(stateStore.globalFineTuneScale() > initialGlobalScale);
        double updatedGlobalScale = stateStore.globalFineTuneScale();

        // Cancelling the drag rolls back placement without clearing the independent edit's dirty state.
        Assertions.assertTrue(editor.keyPressed(escapeKey()));
        Assertions.assertTrue(editor.isOpen());
        Assertions.assertEquals(initialPlacement, stateStore.placement(widget, "default"));
        Assertions.assertEquals(initialPlacement, widget.frame().placements.get("default"));
        Assertions.assertTrue(editor.mouseReleased(leftMouse(initialBounds.x() + 120, initialBounds.y() + 90)));

        // Second Esc closes and saves the global scale edit while keeping placement rolled back.
        Assertions.assertTrue(editor.keyPressed(escapeKey()));
        Assertions.assertFalse(editor.isOpen());
        Assertions.assertEquals(1, closedCount.get());
        Assertions.assertEquals(1, saves.get());
        Assertions.assertEquals(updatedGlobalScale, stateStore.globalFineTuneScale());
        Assertions.assertEquals(initialPlacement, widget.frame().placements.get("default"));
    }

    @Test
    void escapeDuringInspectorHeaderDragRestoresPositionReleasesCaptureAndKeepsEditorOpen() {
        var closedCount = new AtomicInteger();
        var windowActive = new AtomicBoolean(true);
        var widget = TestWidgetDefinitions.stub("btrbz:first");
        var registry = WidgetRegistry.of(widget);
        var stateStore = WidgetStateStore.isolated(new WidgetsConfig());
        var editor = new WidgetEditor(
            registry, stateStore, false, closedCount::incrementAndGet, windowActive::get);

        editor.open(List.of(widget), Map.of(), widget.getId());
        var defaultBounds = new WidgetBounds(356, 34, 236, 200);
        editor.inspector().mountHeaderForTest(defaultBounds);
        Assertions.assertNull(editor.inspector().position());

        // Start dragging the inspector header.
        double headerX = defaultBounds.x() + 20;
        double headerY = defaultBounds.y() + 10;
        Assertions.assertTrue(editor.mouseClicked(leftMouse(headerX, headerY), false));
        Assertions.assertTrue(editor.inspector().isDraggingHeader());
        Assertions.assertTrue(editor.inspector().isCapturingMouse());

        Assertions.assertTrue(editor.mouseDragged(leftMouse(headerX - 80, headerY + 40), -80, 40));
        Assertions.assertNotNull(editor.inspector().position());

        // Esc cancels the inspector header drag, restores default position (null), releases capture, keeps editor open.
        Assertions.assertTrue(editor.keyPressed(escapeKey()));
        Assertions.assertTrue(editor.isOpen());
        Assertions.assertFalse(editor.inspector().isDraggingHeader());
        Assertions.assertFalse(editor.inspector().isCapturingMouse());
        Assertions.assertNull(editor.inspector().position());
        Assertions.assertEquals(0, closedCount.get());

        // Eventual drag/release after cancel is consumed without moving the inspector.
        Assertions.assertTrue(editor.mouseDragged(leftMouse(headerX - 100, headerY + 60), -20, 20));
        Assertions.assertTrue(editor.mouseReleased(leftMouse(headerX - 100, headerY + 60)));
        Assertions.assertNull(editor.inspector().position());

        // Drag and commit a custom position, then start a second drag and cancel with Esc to verify prior custom
        // position is restored.
        Assertions.assertTrue(editor.mouseClicked(leftMouse(headerX, headerY), false));
        Assertions.assertTrue(editor.mouseDragged(leftMouse(headerX - 50, headerY + 25), -50, 25));
        Assertions.assertTrue(editor.mouseReleased(leftMouse(headerX - 50, headerY + 25)));
        var committedPosition = editor.inspector().position();
        Assertions.assertNotNull(committedPosition);

        var movedBounds = new WidgetBounds(committedPosition.x(), committedPosition.y(), 236, 200);
        editor.inspector().mountHeaderForTest(movedBounds);
        double movedHeaderX = movedBounds.x() + 20;
        double movedHeaderY = movedBounds.y() + 10;
        Assertions.assertTrue(editor.mouseClicked(leftMouse(movedHeaderX, movedHeaderY), false));
        Assertions.assertTrue(editor.mouseDragged(leftMouse(movedHeaderX - 40, movedHeaderY + 30), -40, 30));
        Assertions.assertNotEquals(committedPosition, editor.inspector().position());

        Assertions.assertTrue(editor.keyPressed(escapeKey()));
        Assertions.assertTrue(editor.isOpen());
        Assertions.assertEquals(committedPosition, editor.inspector().position());
        Assertions.assertTrue(editor.mouseReleased(leftMouse(movedHeaderX - 40, movedHeaderY + 30)));

        // Second Esc closes editor normally.
        Assertions.assertTrue(editor.keyPressed(escapeKey()));
        Assertions.assertFalse(editor.isOpen());
        Assertions.assertEquals(1, closedCount.get());
    }

    @Test
    void arrowKeysDoNotNudgeWidgetWhileInspectorControlHoldsFocus() {
        var widget = TestWidgetDefinitions.stub("btrbz:first");
        var registry = WidgetRegistry.of(widget);
        var stateStore = WidgetStateStore.isolated(new WidgetsConfig());
        var initialPlacement = WidgetPlacement.topLeft(0.25, 0.25);
        stateStore.setPlacement(widget, "default", initialPlacement);

        var editor = new WidgetEditor(registry, stateStore, false, () -> {}, () -> true);
        var canvas = new WidgetCanvas(0, 0, 400, 300);
        var bounds = initialPlacement.resolve(canvas.width(), canvas.height(), 80, 40);
        editor.open(List.of(widget), Map.of(widget.getId(), "default"), widget.getId());
        editor.updateCanvasState(
            canvas,
            List.of(new WidgetRenderResult(widget, "default", bounds, 80, 40, 1.0)));

        var inspectorHost = editor.inspector().host();
        var slider = editor.inspector().focusTarget("global.scale");
        Assertions.assertNotNull(inspectorHost);
        Assertions.assertNotNull(slider);
        inspectorHost.focus(slider, true);

        // Up/Down are not consumed by UiSlider, but must NOT nudge the selected widget while focused.
        Assertions.assertFalse(editor.keyPressed(new KeyEvent(InputConstants.KEY_UP, 0, 0)));
        Assertions.assertFalse(editor.keyPressed(new KeyEvent(InputConstants.KEY_DOWN, 0, 0)));
        Assertions.assertEquals(initialPlacement, stateStore.placement(widget, "default"));

        // Focusing an inspector button also blocks arrow-key nudging.
        var resetPosBtn = editor.inspector().focusTarget("selected.resetPos");
        Assertions.assertNotNull(resetPosBtn);
        inspectorHost.focus(resetPosBtn, true);
        Assertions.assertFalse(editor.keyPressed(new KeyEvent(InputConstants.KEY_RIGHT, 0, 0)));
        Assertions.assertEquals(initialPlacement, stateStore.placement(widget, "default"));

        // Once focus leaves the inspector, arrow keys nudge the selected widget normally.
        editor.clearFocus();
        Assertions.assertTrue(editor.keyPressed(new KeyEvent(InputConstants.KEY_RIGHT, 0, 0)));
        Assertions.assertNotEquals(initialPlacement, stateStore.placement(widget, "default"));
    }

    @Test
    void canvasResizeCancelsActiveWidgetDragAndRestoresPlacement() {
        var widget = TestWidgetDefinitions.stub("btrbz:first");
        var registry = WidgetRegistry.of(widget);
        var stateStore = WidgetStateStore.isolated(new WidgetsConfig());
        var initialPlacement = WidgetPlacement.topLeft(0.1, 0.2);
        stateStore.setPlacement(widget, "default", initialPlacement);

        var editor = new WidgetEditor(registry, stateStore, false, () -> {}, () -> true);
        var canvas = new WidgetCanvas(0, 0, 400, 300);
        var bounds = initialPlacement.resolve(canvas.width(), canvas.height(), 80, 40);
        var renderResults = List.of(new WidgetRenderResult(widget, "default", bounds, 80, 40, 1.0));
        editor.open(List.of(widget), Map.of(widget.getId(), "default"), widget.getId());
        editor.updateCanvasState(canvas, renderResults);

        Assertions.assertTrue(editor.mouseClicked(leftMouse(bounds.x() + 10, bounds.y() + 10), false));
        Assertions.assertTrue(editor.mouseDragged(leftMouse(bounds.x() + 90, bounds.y() + 60), 80, 50));
        Assertions.assertTrue(editor.isDragging());
        Assertions.assertNotEquals(initialPlacement, stateStore.placement(widget, "default"));

        // Canvas resize cancels the active drag and rolls back to the pre-drag placement.
        var resizedCanvas = new WidgetCanvas(0, 0, 640, 360);
        editor.updateCanvasState(resizedCanvas, renderResults);
        Assertions.assertFalse(editor.isDragging());
        Assertions.assertEquals(initialPlacement, stateStore.placement(widget, "default"));
    }

    private static MouseButtonEvent leftMouse(double x, double y) {
        return new MouseButtonEvent(x, y, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
    }

    private static KeyEvent escapeKey() {
        return new KeyEvent(InputConstants.KEY_ESCAPE, 0, 0);
    }
}
