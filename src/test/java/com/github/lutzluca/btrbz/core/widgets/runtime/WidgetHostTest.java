package com.github.lutzluca.btrbz.core.widgets.runtime;

import com.github.lutzluca.btrbz.cache.CacheDependencies;
import com.github.lutzluca.btrbz.cache.CacheToken;
import com.github.lutzluca.btrbz.core.runtime.Activation;
import com.github.lutzluca.btrbz.core.runtime.FeatureRuntime;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiHost;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiScrollView;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.widgets.WidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.WidgetId;
import com.github.lutzluca.btrbz.core.widgets.WidgetPreview;
import com.github.lutzluca.btrbz.core.widgets.WidgetView;
import com.github.lutzluca.btrbz.core.widgets.cache.WidgetDataSource;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetConfigHandle;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetFrameConfig;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetStateStore;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetsConfig;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetCanvas;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetPlacement;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetChrome;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("WidgetHost preparation and action dispatch")
final class WidgetHostTest {

    @Test
    void preparedCacheHitSkipsSnapshotUpdateAndLayoutUntilInvalidated() {
        var harness = new Harness();
        var canvas = new WidgetCanvas(0, 0, 400, 300);
        var options = WidgetHostOptions.runtime(true);

        var first = harness.host.prepareFrame(canvas, options, null);
        Assertions.assertEquals(1, first.size());
        Assertions.assertEquals(1, harness.snapshotCalls.get());
        Assertions.assertEquals(1, harness.updateCalls.get());
        Assertions.assertEquals(1, harness.layoutCalls.get());

        // Identical frame hits prepared cache without invoking source, update, or layout again.
        var second = harness.host.prepareFrame(canvas, options, null);
        Assertions.assertEquals(1, second.size());
        Assertions.assertEquals(1, harness.snapshotCalls.get());
        Assertions.assertEquals(1, harness.updateCalls.get());
        Assertions.assertEquals(1, harness.layoutCalls.get());

        // Dependency token invalidation misses and re-prepares once.
        harness.dataToken.invalidate("market updated");
        harness.host.prepareFrame(canvas, options, null);
        Assertions.assertEquals(2, harness.snapshotCalls.get());
        Assertions.assertEquals(2, harness.updateCalls.get());
        Assertions.assertEquals(2, harness.layoutCalls.get());

        // Hidden-to-visible transition invalidates cleanly and produces results again.
        harness.visible.set(false);
        harness.dataToken.invalidate("became hidden");
        Assertions.assertTrue(harness.host.prepareFrame(canvas, options, null).isEmpty());
        Assertions.assertEquals(3, harness.snapshotCalls.get());

        harness.visible.set(true);
        harness.dataToken.invalidate("became visible");
        Assertions.assertEquals(1, harness.host.prepareFrame(canvas, options, null).size());
        Assertions.assertEquals(4, harness.snapshotCalls.get());
    }

    @Test
    void actionDispatchRejectsStaleGenerationDependencySessionAndInactiveState() {
        var harness = new Harness();
        var canvas = new WidgetCanvas(0, 0, 400, 300);
        var options = WidgetHostOptions.runtime(true);

        harness.host.prepareFrame(canvas, options, null);
        var firstCallback = harness.lastActions.get();
        Assertions.assertNotNull(firstCallback);

        // Fresh action succeeds.
        firstCallback.accept("valid");
        Assertions.assertEquals(List.of("valid"), harness.handledActions);

        // Changing a dependency invalidates the previously prepared action callback.
        harness.dataToken.invalidate("stale dependency");
        firstCallback.accept("stale-dep");
        Assertions.assertEquals(List.of("valid"), harness.handledActions);

        // Re-preparing mints a new generation; old callback remains rejected, new one works.
        harness.host.prepareFrame(canvas, options, null);
        var secondCallback = harness.lastActions.get();
        firstCallback.accept("stale-gen");
        secondCallback.accept("fresh-gen");
        Assertions.assertEquals(List.of("valid", "fresh-gen"), harness.handledActions);

        // Session change rejects actions prepared for the earlier session.
        harness.session.set(session(2, 1, false));
        secondCallback.accept("stale-session");
        Assertions.assertEquals(List.of("valid", "fresh-gen"), harness.handledActions);

        // Re-prepare for session 2, then deactivate runtime: inactive runtime blocks actions.
        harness.host.prepareFrame(canvas, options, null);
        var thirdCallback = harness.lastActions.get();
        harness.runtime.deactivate();
        thirdCallback.accept("inactive");
        Assertions.assertEquals(List.of("valid", "fresh-gen"), harness.handledActions);
    }

    @Test
    void detachedAndPreviewActionsRemainInert() {
        var harness = new Harness();
        var canvas = new WidgetCanvas(0, 0, 400, 300);

        harness.host.prepareFrame(canvas, WidgetHostOptions.runtime(true), null);
        var liveCallback = harness.lastActions.get();
        harness.host.dispose();
        Assertions.assertEquals(1, harness.closeCalls.get());
        liveCallback.accept("after-dispose");
        Assertions.assertTrue(harness.handledActions.isEmpty());

        harness.lastActions.set(null);
        var previewHost = WidgetHost.preview(List.of(harness.definition), harness.stateStore, harness.runtime);
        var previewResults = previewHost.prepareFrame(
            canvas, WidgetHostOptions.management(harness.id, Set.of(harness.id), Map.of()), null);
        Assertions.assertEquals(1, previewResults.size());
        var previewCallback = harness.lastActions.get();
        Assertions.assertNotNull(previewCallback);
        Assertions.assertNotSame(liveCallback, previewCallback);
        previewCallback.accept("preview-click");
        Assertions.assertTrue(harness.handledActions.isEmpty());
    }

    @Test
    void resolvesDistinctMultiProfilePlacementsForDefaultAndSignSessions() {
        var harness = new Harness();
        var canvas = new WidgetCanvas(0, 0, 400, 300);
        var options = WidgetHostOptions.runtime(true);
        harness.stateStore.setPlacement(harness.definition, "default", WidgetPlacement.topLeft(0.1, 0.1));
        harness.stateStore.setPlacement(harness.definition, "sign", WidgetPlacement.topLeft(0.6, 0.5));

        harness.session.set(session(1, 1, false));
        var containerResult = harness.host.prepareFrame(canvas, options, null).getFirst();
        Assertions.assertEquals("default", containerResult.placementProfile());

        harness.session.set(session(2, 1, true));
        var signResult = harness.host.prepareFrame(canvas, options, null).getFirst();
        Assertions.assertEquals("sign", signResult.placementProfile());
        Assertions.assertNotEquals(containerResult.bounds(), signResult.bounds());
    }

    @Test
    void rightClickCancelsRuntimeAltDragRestoresPlacementAndConsumesRelease() {
        var harness = new Harness(true);
        var canvas = new WidgetCanvas(0, 0, 400, 300);
        var options = WidgetHostOptions.runtime(true);
        var initialPlacement = WidgetPlacement.topLeft(0.1, 0.2);
        harness.stateStore.setPlacement(harness.definition, "default", initialPlacement);

        var result = harness.host.prepareFrame(canvas, options, null).getFirst();
        double startX = result.bounds().x() + 10;
        double startY = result.bounds().y() + 10;

        var altLeftDown = new MouseButtonEvent(
            startX, startY, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, InputConstants.MOD_ALT));
        Assertions.assertTrue(harness.host.mouseClicked(altLeftDown, false));

        var dragged = new MouseButtonEvent(
            startX + 120, startY + 80,
            new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, InputConstants.MOD_ALT));
        Assertions.assertTrue(harness.host.mouseDragged(dragged, 120, 80));
        Assertions.assertNotEquals(initialPlacement, harness.stateStore.placement(harness.definition, "default"));
        // An unrelated config flush mid-drag cannot serialize the transient drag preview.
        Assertions.assertEquals(initialPlacement, harness.definition.frame().placements.get("default"));

        // Right-click cancels active Alt-drag and restores pre-drag placement without saving.
        var rightClick = new MouseButtonEvent(
            startX + 120, startY + 80,
            new MouseButtonInfo(InputConstants.MOUSE_BUTTON_RIGHT, InputConstants.MOD_ALT));
        Assertions.assertTrue(harness.host.mouseClicked(rightClick, false));
        Assertions.assertEquals(initialPlacement, harness.stateStore.placement(harness.definition, "default"));
        Assertions.assertEquals(0, harness.saveCalls.get());

        // Subsequent drag and mouse releases are consumed so neither button clicks through.
        Assertions.assertTrue(harness.host.mouseDragged(
            new MouseButtonEvent(startX + 150, startY + 100, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0)),
            30, 20));
        Assertions.assertEquals(initialPlacement, harness.stateStore.placement(harness.definition, "default"));
        Assertions.assertTrue(harness.host.mouseReleased(rightClick));
        Assertions.assertTrue(harness.host.mouseReleased(
            new MouseButtonEvent(startX + 150, startY + 100,
                new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0))));
        Assertions.assertEquals(initialPlacement, harness.stateStore.placement(harness.definition, "default"));
        Assertions.assertEquals(0, harness.saveCalls.get());

        // Stray releases after cleanup are no longer consumed.
        Assertions.assertFalse(harness.host.mouseReleased(
            new MouseButtonEvent(startX + 150, startY + 100,
                new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0))));
    }

    @Test
    void focusLossAndDisposeRollbackRuntimeAltDragWithoutSaving() {
        var harness = new Harness(true);
        var canvas = new WidgetCanvas(0, 0, 400, 300);
        var options = WidgetHostOptions.runtime(true);
        var initialPlacement = WidgetPlacement.topLeft(0.15, 0.25);
        harness.stateStore.setPlacement(harness.definition, "default", initialPlacement);

        var result = harness.host.prepareFrame(canvas, options, null).getFirst();
        double startX = result.bounds().x() + 10;
        double startY = result.bounds().y() + 10;

        // Window loses focus mid-drag: next frame restores pre-drag placement and consumes eventual left release.
        var altLeftDown = new MouseButtonEvent(
            startX, startY, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, InputConstants.MOD_ALT));
        Assertions.assertTrue(harness.host.mouseClicked(altLeftDown, false));
        Assertions.assertTrue(harness.host.mouseDragged(
            new MouseButtonEvent(startX + 90, startY + 60,
                new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, InputConstants.MOD_ALT)),
            90, 60));
        Assertions.assertNotEquals(initialPlacement, harness.stateStore.placement(harness.definition, "default"));

        harness.windowActive.set(false);
        harness.host.prepareFrame(canvas, options, null);
        Assertions.assertEquals(initialPlacement, harness.stateStore.placement(harness.definition, "default"));
        Assertions.assertEquals(0, harness.saveCalls.get());

        harness.windowActive.set(true);
        Assertions.assertTrue(harness.host.mouseReleased(
            new MouseButtonEvent(startX + 90, startY + 60, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0))));
        Assertions.assertEquals(initialPlacement, harness.stateStore.placement(harness.definition, "default"));
        Assertions.assertEquals(0, harness.saveCalls.get());

        // Host dispose mid-drag (e.g. resource reload or suspension) restores pre-drag placement without saving
        // and still consumes the eventual left-mouse release exactly once.
        harness.host.prepareFrame(canvas, options, null);
        Assertions.assertTrue(harness.host.mouseClicked(altLeftDown, false));
        Assertions.assertTrue(harness.host.mouseDragged(
            new MouseButtonEvent(startX + 70, startY + 50,
                new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, InputConstants.MOD_ALT)),
            70, 50));
        Assertions.assertNotEquals(initialPlacement, harness.stateStore.placement(harness.definition, "default"));
        Assertions.assertEquals(initialPlacement, harness.definition.frame().placements.get("default"));

        harness.host.dispose();
        Assertions.assertEquals(initialPlacement, harness.stateStore.placement(harness.definition, "default"));
        Assertions.assertEquals(initialPlacement, harness.definition.frame().placements.get("default"));
        Assertions.assertEquals(0, harness.saveCalls.get());

        var releaseAfterDispose = new MouseButtonEvent(
            startX + 70, startY + 50, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
        Assertions.assertTrue(harness.host.mouseReleased(releaseAfterDispose));
        Assertions.assertFalse(harness.host.mouseReleased(releaseAfterDispose));
    }

    @Test
    void runtimeAltDragDefaultsEnabledRequiresUnmodifiedAltAndSkipsStationarySave() {
        Assertions.assertTrue(new WidgetsConfig().runtimeDragging);

        var harness = new Harness(true);
        var canvas = new WidgetCanvas(0, 0, 400, 300);
        var options = WidgetHostOptions.runtime(true);
        var initialPlacement = WidgetPlacement.topLeft(0.15, 0.25);
        harness.stateStore.setPlacement(harness.definition, "default", initialPlacement);

        var result = harness.host.prepareFrame(canvas, options, null).getFirst();
        double startX = result.bounds().x() + 10;
        double startY = result.bounds().y() + 10;

        // Alt+Ctrl and Alt+Shift do not trigger runtime placement drag.
        var altCtrlClick = new MouseButtonEvent(
            startX, startY,
            new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, InputConstants.MOD_ALT | InputConstants.MOD_CONTROL));
        harness.host.mouseClicked(altCtrlClick, false);
        harness.host.mouseDragged(
            new MouseButtonEvent(startX + 40, startY + 25, altCtrlClick.buttonInfo()), 40, 25);
        harness.host.mouseReleased(new MouseButtonEvent(startX + 40, startY + 25, altCtrlClick.buttonInfo()));
        Assertions.assertEquals(initialPlacement, harness.stateStore.placement(harness.definition, "default"));
        Assertions.assertEquals(0, harness.saveCalls.get());

        var altShiftClick = new MouseButtonEvent(
            startX, startY,
            new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, InputConstants.MOD_ALT | InputConstants.MOD_SHIFT));
        harness.host.mouseClicked(altShiftClick, false);
        harness.host.mouseDragged(
            new MouseButtonEvent(startX + 40, startY + 25, altShiftClick.buttonInfo()), 40, 25);
        harness.host.mouseReleased(new MouseButtonEvent(startX + 40, startY + 25, altShiftClick.buttonInfo()));
        Assertions.assertEquals(initialPlacement, harness.stateStore.placement(harness.definition, "default"));
        Assertions.assertEquals(0, harness.saveCalls.get());

        var altSuperClick = new MouseButtonEvent(
            startX, startY,
            new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, InputConstants.MOD_ALT | InputConstants.MOD_SUPER));
        harness.host.mouseClicked(altSuperClick, false);
        harness.host.mouseDragged(
            new MouseButtonEvent(startX + 40, startY + 25, altSuperClick.buttonInfo()), 40, 25);
        harness.host.mouseReleased(new MouseButtonEvent(startX + 40, startY + 25, altSuperClick.buttonInfo()));
        Assertions.assertEquals(initialPlacement, harness.stateStore.placement(harness.definition, "default"));
        Assertions.assertEquals(0, harness.saveCalls.get());

        // Stationary Alt-click does not persist a redundant placement save.
        var altClick = new MouseButtonEvent(
            startX, startY, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, InputConstants.MOD_ALT));
        Assertions.assertTrue(harness.host.mouseClicked(altClick, false));
        Assertions.assertTrue(harness.host.mouseReleased(altClick));
        Assertions.assertEquals(initialPlacement, harness.definition.frame().placements.get("default"));
        Assertions.assertEquals(0, harness.saveCalls.get());

        // Single-frame fast drag (press and release at a different point with no intervening drag event) commits.
        Assertions.assertTrue(harness.host.mouseClicked(altClick, false));
        var fastRelease = new MouseButtonEvent(
            startX + 40, startY + 25,
            new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, InputConstants.MOD_ALT));
        Assertions.assertTrue(harness.host.mouseReleased(fastRelease));
        var afterFastDrag = harness.definition.frame().placements.get("default");
        Assertions.assertNotEquals(initialPlacement, afterFastDrag);
        Assertions.assertEquals(1, harness.saveCalls.get());

        // Moving via mouseDragged also commits and saves placement.
        harness.host.prepareFrame(canvas, options, null);
        var movedStart = harness.host.prepareFrame(canvas, options, null).getFirst();
        var secondClick = new MouseButtonEvent(
            movedStart.bounds().x() + 10, movedStart.bounds().y() + 10,
            new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, InputConstants.MOD_ALT));
        Assertions.assertTrue(harness.host.mouseClicked(secondClick, false));
        var moved = new MouseButtonEvent(
            secondClick.x() + 20, secondClick.y() + 15,
            new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, InputConstants.MOD_ALT));
        Assertions.assertTrue(harness.host.mouseDragged(moved, 20, 15));
        Assertions.assertTrue(harness.host.mouseReleased(moved));
        Assertions.assertNotEquals(afterFastDrag, harness.definition.frame().placements.get("default"));
        Assertions.assertEquals(2, harness.saveCalls.get());
    }

    @Test
    void collapsedWidgetUsesCollapsedMinHeightPreservesAnchoringAndTogglesOnClick() {
        var harness = new Harness(true, true);
        var canvas = new WidgetCanvas(0, 0, 400, 300);
        var options = WidgetHostOptions.runtime(true);

        // Right + bottom anchored placement stays pinned to the canvas edges across collapse and expand.
        var bottomRight = WidgetPlacement.topLeft(1.0, 1.0);
        harness.stateStore.setPlacement(harness.definition, "default", bottomRight);

        var expanded = harness.host.prepareFrame(canvas, options, null).getFirst();
        Assertions.assertEquals(92, expanded.logicalWidth());
        Assertions.assertEquals(121 + WidgetChrome.COLLAPSE_TOGGLE_HEIGHT, expanded.logicalHeight());
        Assertions.assertEquals(canvas.width(), expanded.bounds().x() + expanded.bounds().width());
        Assertions.assertEquals(canvas.height(), expanded.bounds().y() + expanded.bounds().height());

        // Clicking the top-left collapse toggle collapses in place and persists.
        double toggleX = expanded.bounds().x() + 8;
        double toggleY = expanded.bounds().y() + 7;
        var collapseClick = new MouseButtonEvent(
            toggleX, toggleY, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
        Assertions.assertTrue(harness.host.mouseClicked(collapseClick, false));
        harness.host.mouseReleased(collapseClick);
        Assertions.assertTrue(harness.stateStore.isCollapsed(harness.definition));
        Assertions.assertEquals(1, harness.saveCalls.get());
        Assertions.assertEquals(bottomRight, harness.definition.frame().placements.get("default"));

        // Collapsed strip ignores the 48px expanded minHeight, keeps width, and stays bottom-right anchored.
        var collapsed = harness.host.prepareFrame(canvas, options, null).getFirst();
        Assertions.assertEquals(expanded.logicalWidth(), collapsed.logicalWidth());
        Assertions.assertEquals(WidgetChrome.COLLAPSED_MIN_HEIGHT, collapsed.logicalHeight());
        Assertions.assertEquals(canvas.width(), collapsed.bounds().x() + collapsed.bounds().width());
        Assertions.assertEquals(canvas.height(), collapsed.bounds().y() + collapsed.bounds().height());

        // Alt-dragging a collapsed strip moves it without expanding it.
        var altDown = new MouseButtonEvent(
            collapsed.bounds().x() + 20, collapsed.bounds().y() + 6,
            new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, InputConstants.MOD_ALT));
        Assertions.assertTrue(harness.host.mouseClicked(altDown, false));
        Assertions.assertTrue(harness.host.mouseDragged(
            new MouseButtonEvent(100, 80,
                new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, InputConstants.MOD_ALT)),
            -200, -200));
        Assertions.assertTrue(harness.host.mouseReleased(
            new MouseButtonEvent(100, 80, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0))));
        Assertions.assertTrue(harness.stateStore.isCollapsed(harness.definition));
        Assertions.assertEquals(2, harness.saveCalls.get());

        var movedCollapsed = harness.host.prepareFrame(canvas, options, null).getFirst();
        Assertions.assertNotEquals(collapsed.bounds(), movedCollapsed.bounds());

        // Clicking outside the collapsed chevron keeps the strip collapsed.
        var bodyClick = new MouseButtonEvent(
            movedCollapsed.bounds().x() + movedCollapsed.bounds().width() - 2,
            movedCollapsed.bounds().y() + 2,
            new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
        harness.host.mouseClicked(bodyClick, false);
        harness.host.mouseReleased(bodyClick);
        Assertions.assertTrue(harness.stateStore.isCollapsed(harness.definition));

        // Clicking the left expand chevron expands it back and persists.
        var expandClick = new MouseButtonEvent(
            movedCollapsed.bounds().x() + 8,
            movedCollapsed.bounds().y() + 7,
            new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
        Assertions.assertTrue(harness.host.mouseClicked(expandClick, false));
        harness.host.mouseReleased(expandClick);
        Assertions.assertFalse(harness.stateStore.isCollapsed(harness.definition));
        Assertions.assertEquals(3, harness.saveCalls.get());

        var reExpanded = harness.host.prepareFrame(canvas, options, null).getFirst();
        Assertions.assertEquals(121 + WidgetChrome.COLLAPSE_TOGGLE_HEIGHT, reExpanded.logicalHeight());
        Assertions.assertEquals(movedCollapsed.bounds().x(), reExpanded.bounds().x());
        Assertions.assertEquals(movedCollapsed.bounds().y(), reExpanded.bounds().y());

        // Management overlay disables interactive collapse toggling on the widget slot.
        var mgmtOptions = WidgetHostOptions.management(harness.id, Set.of(harness.id), Map.of());
        var mgmtResult = harness.host.prepareFrame(canvas, mgmtOptions, null).getFirst();
        harness.host.mouseClicked(new MouseButtonEvent(
            mgmtResult.bounds().x() + 8, mgmtResult.bounds().y() + 7,
            new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0)), false);
        Assertions.assertFalse(harness.stateStore.isCollapsed(harness.definition));
    }

    @Test
    void detachingRetainedScrollViewClearsThumbCaptureWhilePreservingScrollOffset() {
        var content = UiFlow.vertical(UiSizing.fixed(80), UiSizing.fixed(200));
        var scroll = new UiScrollView(UiSizing.fixed(80), UiSizing.fixed(50), content);
        var root = UiFlow.vertical(UiSizing.fixed(80), UiSizing.fixed(60));
        root.child(scroll);
        var host = new UiHost<>(root, 0, 0, 80, 60);
        host.ensureLayout();

        // Click on the scrollbar track to scroll and capture the thumb.
        var scrollbarClick = new MouseButtonEvent(79, 40, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
        Assertions.assertTrue(host.mouseClicked(scrollbarClick, false));
        double scrolledOffset = scroll.scrollOffset();
        Assertions.assertTrue(scrolledOffset > 0.0);

        // Detaching mid-drag (as happens on widget collapse) clears thumb capture without losing scroll offset.
        root.clearChildren();
        root.child(scroll);
        host.ensureLayout();
        Assertions.assertEquals(scrolledOffset, scroll.scrollOffset(), 0.0001);
        Assertions.assertFalse(scroll.onMouseDrag(
            new MouseButtonEvent(79, 5, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0)), 0, -35));
        Assertions.assertEquals(scrolledOffset, scroll.scrollOffset(), 0.0001);
    }

    private static WidgetSession session(long id, long contextRevision, boolean sign) {
        return new WidgetSession(
            id, false, sign,
            Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), contextRevision);
    }

    private static final class Harness {
        private final WidgetId id = WidgetId.parse("btrbz:test_host_widget");
        private final CacheToken dataToken = CacheToken.named("test.widget.data");
        private final AtomicBoolean visible = new AtomicBoolean(true);
        private final AtomicInteger snapshotCalls = new AtomicInteger();
        private final AtomicInteger updateCalls = new AtomicInteger();
        private final AtomicInteger layoutCalls = new AtomicInteger();
        private final AtomicInteger closeCalls = new AtomicInteger();
        private final AtomicInteger saveCalls = new AtomicInteger();
        private final AtomicBoolean windowActive = new AtomicBoolean(true);
        private final AtomicReference<Consumer<String>> lastActions = new AtomicReference<>();
        private final List<String> handledActions = new ArrayList<>();
        private final AtomicReference<WidgetSession> session = new AtomicReference<>(session(1, 1, false));
        private final FeatureRuntime runtime;
        private final WidgetStateStore stateStore;
        private final WidgetDefinition<String, WidgetFrameConfig, String> definition;
        private final WidgetHost host;

        private Harness() {
            this(false, false);
        }

        private Harness(boolean placementDragging) {
            this(placementDragging, false);
        }

        private Harness(boolean placementDragging, boolean collapsible) {
            var activation = new Activation(() -> true, () -> true, _ -> {});
            this.runtime = new FeatureRuntime(
                activation,
                new com.github.lutzluca.btrbz.data.BazaarData(),
                () -> {}, () -> {}, () -> {}, () -> {});
            this.runtime.activate();

            var widgetsConfig = new WidgetsConfig();
            widgetsConfig.runtimeDragging = placementDragging;
            var frame = new WidgetFrameConfig(WidgetPlacement.topLeft(0, 0));
            this.stateStore = new WidgetStateStore(
                () -> widgetsConfig, this.saveCalls::incrementAndGet, () -> 0xAA000000, () -> 1.0);
            var handle = new WidgetConfigHandle<>(
                this.id,
                () -> frame,
                () -> new WidgetFrameConfig(WidgetPlacement.topLeft(0, 0)),
                value -> value,
                (_, _) -> {});

            var builder = WidgetDefinition.<String, WidgetFrameConfig, String>builder(this.id, "Test Host Widget")
                .config(handle)
                .supports(_ -> true)
                .visibility((_, _, _) -> this.visible.get())
                .data(new WidgetDataSource<>() {
                    @Override
                    public CacheDependencies cacheDependencies() {
                        return CacheDependencies.of(Harness.this.dataToken);
                    }

                    @Override
                    public String snapshot(WidgetSession current) {
                        Harness.this.snapshotCalls.incrementAndGet();
                        return "snapshot-" + current.id();
                    }
                })
                .cachePrepared()
                .preview(() -> new WidgetPreview<>("preview", session(99, 1, false), "default"))
                .viewFactory(() -> new WidgetView<>() {
                    private final UiFlow root = UiFlow.vertical(UiSizing.fixed(80), UiSizing.content());
                    private final UiFlow expandedHeader = UiFlow.horizontal(
                        UiSizing.fill(100), UiSizing.fixed(WidgetChrome.COLLAPSE_TOGGLE_HEIGHT));
                    private final UiFlow expandedBody = UiFlow.vertical(
                        UiSizing.fill(100), UiSizing.fixed(collapsible ? 111 : 15));
                    private final UiFlow collapsedStrip = UiFlow.horizontal(
                        UiSizing.fill(100), UiSizing.fixed(WidgetChrome.COLLAPSE_TOGGLE_HEIGHT));
                    private Runnable onToggle = () -> {};

                    {
                        if (collapsible) {
                            this.expandedHeader.child(
                                WidgetChrome.collapseToggle("Test Host Widget", () -> this.onToggle.run()));
                            this.collapsedStrip.child(
                                WidgetChrome.expandToggle("Test Host Widget", () -> this.onToggle.run()));
                            this.root.setChildren(List.of(this.expandedHeader, this.expandedBody));
                        } else {
                            this.root.sizing(UiSizing.fixed(80), UiSizing.fixed(24));
                        }
                    }

                    @Override
                    public UiNode root() {
                        return this.root;
                    }

                    @Override
                    public void update(
                        String data,
                        WidgetFrameConfig config,
                        WidgetSession current,
                        Consumer<String> actions
                    ) {
                        Harness.this.updateCalls.incrementAndGet();
                        Harness.this.lastActions.set(actions);
                    }

                    @Override
                    public void updateCollapsed(boolean isCollapsed, Runnable onToggleCollapse) {
                        this.onToggle = onToggleCollapse;
                        this.root.setChildren(isCollapsed
                            ? List.of(this.collapsedStrip)
                            : List.of(this.expandedHeader, this.expandedBody));
                    }

                    @Override
                    public void updateLayout(com.github.lutzluca.btrbz.core.ui.kit.UiSize available) {
                        Harness.this.layoutCalls.incrementAndGet();
                    }

                    @Override
                    public void close() {
                        Harness.this.closeCalls.incrementAndGet();
                    }
                })
                .actionHandler((action, _) -> this.handledActions.add(action))
                .placementProfile("sign", "Sign")
                .minSize(40, collapsible ? 48 : 20);
            if (collapsible) {
                builder.collapsible();
            }
            this.definition = builder.build();

            this.host = WidgetHost.runtime(
                List.of(this.definition),
                this.stateStore,
                _ -> this.session.get(),
                new HashMap<>(),
                placementDragging,
                this.runtime,
                this.windowActive::get);
        }
    }
}
