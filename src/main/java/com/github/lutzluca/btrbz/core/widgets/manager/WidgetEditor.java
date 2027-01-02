package com.github.lutzluca.btrbz.core.widgets.manager;

import com.github.lutzluca.btrbz.compat.mc.InputCompat;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.kit.UiAlign;
import com.github.lutzluca.btrbz.core.ui.kit.UiDragGesture;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiHost;
import com.github.lutzluca.btrbz.core.ui.kit.UiInsets;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitButton;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitSurfaces;
import com.github.lutzluca.btrbz.core.ui.kit.UiLabel;
import com.github.lutzluca.btrbz.core.ui.kit.UiSize;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.WidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.WidgetId;
import com.github.lutzluca.btrbz.core.widgets.WidgetRegistry;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetStateStore;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetBounds;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetCanvas;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetPlacement;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetPlacementDrag;
import com.github.lutzluca.btrbz.core.widgets.runtime.WidgetHostOptions;
import com.github.lutzluca.btrbz.core.widgets.runtime.WidgetRenderResult;
import com.github.lutzluca.btrbz.utils.GameUtils;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Reusable widget editor controller shared by in-place Bazaar/Sign overlays, standalone
 * {@link WidgetManagementScreen}, and Storybook.
 */
public final class WidgetEditor {
    private static final int MARGIN = 8;

    private final WidgetRegistry registry;
    private final WidgetStateStore stateStore;
    private final boolean modalInPlace;
    private final Runnable onClosed;
    private final BooleanSupplier windowActive;
    private final WidgetInspectorPanel inspector;

    private final UiDragGesture dragGesture = new UiDragGesture(2.0);
    private final Map<WidgetId, String> profileOverrides = new LinkedHashMap<>();
    private final Set<WidgetId> canvasVisibleWidgets = new HashSet<>();
    private final Set<Integer> swallowedReleaseButtons = new HashSet<>();
    private final Set<Integer> cancelledDragButtons = new HashSet<>();

    private boolean resetArmed;
    private boolean open;
    private boolean collapsed;
    private List<WidgetDefinition<?, ?, ?>> editableWidgets = List.of();
    private @Nullable WidgetId selectedWidget;
    private @Nullable WidgetHostOptions cachedHostOptions;
    private @Nullable WidgetManagerEditSession editSession;

    private @Nullable UiHost<UiFlow> statusBarHost;
    private @Nullable UiLabel statusBarHint;
    private @Nullable UiKitButton toggleInspectorButton;
    private int statusBarPreferredWidth;
    private WidgetBounds statusBarBounds = new WidgetBounds(0, 0, 1, 1);

    private WidgetCanvas lastCanvas = new WidgetCanvas(0, 0, 1, 1);
    private List<WidgetRenderResult> lastResults = List.of();
    private @Nullable WidgetPlacementDrag activeDrag;
    private @Nullable WidgetBounds containerGuideBounds;
    private @Nullable WidgetSnapper.SnapResult activeSnap;

    public WidgetEditor(
        WidgetRegistry registry,
        WidgetStateStore stateStore,
        boolean modalInPlace,
        Runnable onClosed
    ) {
        this(registry, stateStore, modalInPlace, onClosed, GameUtils::isWindowActive);
    }

    WidgetEditor(
        WidgetRegistry registry,
        WidgetStateStore stateStore,
        boolean modalInPlace,
        Runnable onClosed,
        BooleanSupplier windowActive
    ) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.stateStore = Objects.requireNonNull(stateStore, "stateStore");
        this.modalInPlace = modalInPlace;
        this.onClosed = Objects.requireNonNull(onClosed, "onClosed");
        this.windowActive = Objects.requireNonNull(windowActive, "windowActive");
        this.inspector = new WidgetInspectorPanel(this.stateStore, new InspectorCallbacks());
    }

    public boolean isOpen() {
        return this.open;
    }

    public boolean isDragging() {
        return this.activeDrag != null || this.inspector.isDraggingHeader();
    }

    public boolean cancelActiveDrag() {
        if (this.activeDrag != null) {
            var drag = this.activeDrag;
            this.activeDrag = null;
            this.activeSnap = null;
            this.dragGesture.cancel();
            drag.cancel(this.stateStore);
            this.cancelledDragButtons.add(drag.button());
            this.swallowedReleaseButtons.add(drag.button());
            return true;
        }

        int headerButton = this.inspector.cancelHeaderDrag();
        if (headerButton >= 0) {
            this.cancelledDragButtons.add(headerButton);
            this.swallowedReleaseButtons.add(headerButton);
            return true;
        }

        return false;
    }

    public void onFocusLost() {
        this.cancelActiveDrag();
    }

    public @Nullable WidgetId selectedWidget() {
        return this.selectedWidget;
    }

    WidgetInspectorPanel inspector() {
        return this.inspector;
    }

    public void setContainerGuideBounds(@Nullable WidgetBounds bounds) {
        this.containerGuideBounds = bounds;
    }

    void updateCanvasState(WidgetCanvas canvas, List<WidgetRenderResult> results) {
        if (this.activeDrag != null && !this.lastCanvas.equals(canvas)) {
            this.cancelActiveDrag();
        }
        this.lastCanvas = canvas;
        this.lastResults = List.copyOf(results);
    }

    @Nullable
    UiHost<UiFlow> inspectorHost() {
        return this.inspector.host();
    }

    @Nullable
    UiHost<UiFlow> statusBarHost() {
        return this.statusBarHost;
    }

    public void open(
        List<WidgetDefinition<?, ?, ?>> widgets,
        Map<WidgetId, String> profiles,
        @Nullable WidgetId initialSelection
    ) {
        this.open(widgets, profiles, initialSelection, widgets.stream().map(WidgetDefinition::getId).toList());
    }

    void open(
        List<WidgetDefinition<?, ?, ?>> widgets,
        Map<WidgetId, String> profiles,
        @Nullable WidgetId initialSelection,
        List<WidgetId> initiallyVisible
    ) {
        if (this.editSession == null || this.editSession.closed()) {
            this.editSession = new WidgetManagerEditSession(this.stateStore::save);
        }
        this.open = true;
        this.canvasVisibleWidgets.clear();
        this.canvasVisibleWidgets.addAll(initiallyVisible);
        this.lastResults = List.of();
        this.resetArmed = false;
        this.editableWidgets = List.copyOf(widgets);
        this.profileOverrides.clear();
        this.profileOverrides.putAll(profiles);
        this.rollbackAndClearDrag();
        this.inspector.cancelHeaderDrag();
        this.cancelledDragButtons.clear();

        if (initialSelection != null && this.containsWidget(initialSelection)) {
            this.selectedWidget = initialSelection;
        } else if (this.selectedWidget == null || !this.containsWidget(this.selectedWidget)) {
            this.selectedWidget = this.editableWidgets.isEmpty() ? null : this.editableWidgets.getFirst().getId();
        }
        this.cachedHostOptions = null;

        this.rebuildInspector();
        this.rebuildStatusBar(false);
    }

    public void close() {
        if (this.open) {
            this.finishSession();
            this.onClosed.run();
        }
    }

    public void dispose() {
        this.swallowedReleaseButtons.clear();
        this.cancelledDragButtons.clear();
        this.finishSession();
    }

    private void finishSession() {
        this.open = false;
        this.canvasVisibleWidgets.clear();
        this.resetArmed = false;
        this.selectedWidget = null;
        this.editableWidgets = List.of();
        this.profileOverrides.clear();
        this.cachedHostOptions = null;
        this.lastResults = List.of();
        this.collapsed = false;
        this.rollbackAndClearDrag();
        this.cancelledDragButtons.clear();
        this.inspector.reset();
        this.disposeStatusBar();

        var session = this.editSession;
        this.editSession = null;
        if (session != null) {
            session.close();
        }
    }

    public WidgetHostOptions hostOptions() {
        if (this.cachedHostOptions == null) {
            this.cachedHostOptions = WidgetHostOptions.management(
                this.selectedWidget, this.canvasVisibleWidgets, this.profileOverrides);
        }
        return this.cachedHostOptions;
    }

    public void renderOverlay(
        GuiGraphicsExtractor graphics,
        int mouseX,
        int mouseY,
        float partialTick,
        WidgetCanvas canvas,
        List<WidgetRenderResult> results,
        int topInset
    ) {
        if (!this.open) {
            return;
        }
        if (this.isDragging() && !this.windowActive.getAsBoolean()) {
            this.cancelActiveDrag();
        }
        this.updateCanvasState(canvas, results);
        this.drawSnapGuides(graphics, canvas);

        if (this.modalInPlace) {
            this.ensureStatusBar();
            this.layoutAndRenderStatusBar(graphics, mouseX, mouseY, partialTick, canvas, topInset);
        }

        if (!this.collapsed) {
            if (this.inspector.host() == null) {
                this.rebuildInspector();
            }
            this.inspector.render(graphics, mouseX, mouseY, partialTick, canvas, topInset, this.modalInPlace);
        } else if (!this.modalInPlace) {
            this.ensureStatusBar();
            this.layoutAndRenderStatusBar(graphics, mouseX, mouseY, partialTick, canvas, topInset);
        }

        if (this.statusBarHost != null && this.statusBarBounds.contains(mouseX, mouseY)) {
            this.statusBarHost.renderTooltip(graphics, mouseX, mouseY);
        } else if (!this.collapsed) {
            this.inspector.renderTooltip(graphics, mouseX, mouseY);
        }
    }

    public boolean mouseClicked(MouseButtonEvent event, boolean doubled) {
        if (!this.open) {
            return false;
        }

        if (this.isDragging()) {
            if (!this.windowActive.getAsBoolean()) {
                this.cancelActiveDrag();
            } else {
                this.swallowedReleaseButtons.add(event.button());
                return true;
            }
        }

        this.cancelledDragButtons.remove(event.button());
        // A button action can close the editor before the matching release arrives.
        this.swallowedReleaseButtons.add(event.button());
        if (this.statusBarHost != null && this.statusBarBounds.contains(event.x(), event.y())) {
            this.inspector.clearFocus();
            this.statusBarHost.mouseClicked(event, doubled);
            return true;
        }

        if (this.statusBarHost != null) {
            this.statusBarHost.focus(null);
        }
        if (!this.collapsed && this.inspector.mouseClicked(event, doubled)) {
            return true;
        }

        this.inspector.clearFocus();
        if (InputCompat.isPrimaryClick(event)) {
            var hit = this.hitResult(event.x(), event.y());
            if (hit != null) {
                var id = hit.definition().getId();
                this.selectWidget(id);
                this.dragGesture.begin(event.x(), event.y());
                this.activeDrag = WidgetPlacementDrag.begin(
                    hit, this.lastCanvas, event.x(), event.y(), event.button());
                return true;
            }
        }

        return this.modalInPlace;
    }

    public boolean mouseDragged(MouseButtonEvent event, double deltaX, double deltaY) {
        if (!this.open) {
            return false;
        }

        if (this.isDragging() && !this.windowActive.getAsBoolean()) {
            this.cancelActiveDrag();
            return true;
        }

        if (this.cancelledDragButtons.contains(event.button())) {
            return true;
        }

        if (this.activeDrag != null && this.activeDrag.button() == event.button()) {
            if (this.dragGesture.update(event.x(), event.y())) {
                var snapped = this.resolveDragSnap(
                    this.activeDrag, event.x(), event.y(), this.isSnapBypassed(event));
                this.activeSnap = snapped;
                if (snapped != null) {
                    this.activeDrag.previewAt(this.stateStore, snapped.x(), snapped.y());
                } else {
                    this.activeDrag.preview(this.stateStore, event.x(), event.y());
                }
            }
            return true;
        }

        if (this.statusBarHost != null && this.statusBarHost.isCapturingMouse()) {
            this.statusBarHost.mouseDragged(event, deltaX, deltaY);
            return true;
        }

        if (!this.collapsed && this.inspector.mouseDragged(event, deltaX, deltaY)) {
            return true;
        }

        return this.modalInPlace;
    }

    public boolean mouseReleased(MouseButtonEvent event) {
        boolean cancelledDrag = this.cancelledDragButtons.remove(event.button());
        boolean pressedWhileOpen = this.swallowedReleaseButtons.remove(event.button());
        if (!this.open) {
            return cancelledDrag || pressedWhileOpen;
        }

        if (cancelledDrag) {
            return true;
        }

        if (this.activeDrag != null && this.activeDrag.button() == event.button()) {
            if (!this.windowActive.getAsBoolean()) {
                this.cancelActiveDrag();
                this.cancelledDragButtons.remove(event.button());
                return true;
            }
            boolean moved = this.dragGesture.end();
            if (moved) {
                var snapped = this.resolveDragSnap(
                    this.activeDrag, event.x(), event.y(), this.isSnapBypassed(event));
                if (snapped != null) {
                    this.activeDrag.commitAt(this.stateStore, snapped.x(), snapped.y());
                } else {
                    this.activeDrag.commit(this.stateStore, event.x(), event.y());
                }
                this.markDirty();
            } else {
                this.activeDrag.cancel(this.stateStore);
            }
            this.activeDrag = null;
            this.activeSnap = null;
            return true;
        }

        if (this.statusBarHost != null && this.statusBarHost.isCapturingMouse()) {
            this.statusBarHost.mouseReleased(event);
            return true;
        }

        if (!this.collapsed && this.inspector.mouseReleased(event)) {
            return true;
        }

        return pressedWhileOpen || this.modalInPlace;
    }

    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (!this.open) {
            return false;
        }

        if (!this.collapsed && this.inspector.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount)) {
            return true;
        }

        return this.modalInPlace;
    }

    void clearFocus() {
        this.inspector.clearFocus();
        if (this.statusBarHost != null) {
            this.statusBarHost.focus(null);
        }
    }

    public boolean keyPressed(KeyEvent event) {
        return this.keyPressed(event, null);
    }

    boolean keyPressed(KeyEvent event, @Nullable UiHost<?> topBar) {
        if (!this.open) {
            return false;
        }

        if (InputCompat.isEscapeKey(event)) {
            if (this.cancelActiveDrag()) {
                return true;
            }
            this.close();
            return true;
        }
        if (InputCompat.isTabKey(event)) {
            return UiHost.cycleFocus(event.hasShiftDown(), this.statusBarHost, topBar, this.inspector.host())
                || this.modalInPlace;
        }

        if ((topBar != null && topBar.keyPressed(event))
            || (this.statusBarHost != null && this.statusBarHost.keyPressed(event))
            || this.inspector.keyPressed(event)) {
            return true;
        }
        if (!this.hasFocusedControl(topBar) && this.nudgeSelectedWidget(event)) {
            return true;
        }
        return this.modalInPlace;
    }

    private boolean hasFocusedControl(@Nullable UiHost<?> topBar) {
        return (topBar != null && topBar.focused() != null)
            || (this.statusBarHost != null && this.statusBarHost.focused() != null)
            || (!this.collapsed && this.inspector.hasFocus());
    }

    private boolean nudgeSelectedWidget(KeyEvent event) {
        if (this.selectedWidget == null || this.activeDrag != null) {
            return false;
        }
        int step = event.hasShiftDown() ? 5 : 1;
        int dx = 0;
        int dy = 0;
        switch (event.key()) {
            case InputConstants.KEY_LEFT -> dx = -step;
            case InputConstants.KEY_RIGHT -> dx = step;
            case InputConstants.KEY_UP -> dy = -step;
            case InputConstants.KEY_DOWN -> dy = step;
            default -> {
                return false;
            }
        }
        WidgetRenderResult selectedResult = null;
        for (var result : this.lastResults) {
            if (result.definition().getId().equals(this.selectedWidget)
                && this.canvasVisibleWidgets.contains(this.selectedWidget)
                && result.placementProfile().equals(this.currentProfile(result.definition()))) {
                selectedResult = result;
                break;
            }
        }
        if (selectedResult == null) {
            return false;
        }
        var currentPlacement = this.stateStore.placement(
            selectedResult.definition(), selectedResult.placementProfile());
        var resolved = currentPlacement.resolve(
            this.lastCanvas.width(),
            this.lastCanvas.height(),
            selectedResult.bounds().width(),
            selectedResult.bounds().height());
        var updated = WidgetPlacement.fromAbsolute(
            resolved.x() + dx,
            resolved.y() + dy,
            this.lastCanvas.width(),
            this.lastCanvas.height(),
            resolved.width(),
            resolved.height());
        if (!updated.equals(currentPlacement)) {
            this.stateStore.setPlacement(selectedResult.definition(), selectedResult.placementProfile(), updated);
            this.markDirty();
        }
        return true;
    }

    private boolean isSnapBypassed(MouseButtonEvent event) {
        var minecraft = Minecraft.getInstance();
        return event.hasAltDown() || (minecraft != null && minecraft.hasAltDown());
    }

    private @Nullable WidgetSnapper.SnapResult resolveDragSnap(
        WidgetPlacementDrag drag,
        double mouseX,
        double mouseY,
        boolean bypassSnap
    ) {
        if (bypassSnap) {
            return null;
        }
        return WidgetSnapper.snap(
            drag.rawScreenX(mouseX),
            drag.rawScreenY(mouseY),
            drag.scaledWidth(),
            drag.scaledHeight(),
            this.lastCanvas,
            this.containerGuideBounds,
            this.siblingBounds(drag.definition().getId()));
    }

    private List<WidgetBounds> siblingBounds(WidgetId excludedId) {
        var siblings = new ArrayList<WidgetBounds>(this.lastResults.size());
        for (var result : this.lastResults) {
            var id = result.definition().getId();
            if (!id.equals(excludedId) && this.canvasVisibleWidgets.contains(id)) {
                siblings.add(result.bounds());
            }
        }
        return siblings;
    }

    private void drawSnapGuides(GuiGraphicsExtractor graphics, WidgetCanvas canvas) {
        if (this.activeDrag == null || this.activeSnap == null) {
            return;
        }
        int guideColor = UiTokens.withAlpha(UiTokens.colors().accent(), 0.72);
        if (this.activeSnap.guideX() != null) {
            int gx = this.activeSnap.guideX();
            graphics.fill(gx, canvas.y(), gx + 1, canvas.y() + canvas.height(), guideColor);
        }
        if (this.activeSnap.guideY() != null) {
            int gy = this.activeSnap.guideY();
            graphics.fill(canvas.x(), gy, canvas.x() + canvas.width(), gy + 1, guideColor);
        }
    }

    public boolean keyReleased(KeyEvent event) {
        return this.open && this.modalInPlace;
    }

    public boolean charTyped(CharacterEvent event) {
        if (!this.open) {
            return false;
        }
        if (!this.collapsed && this.inspector.charTyped(event)) {
            return true;
        }
        return this.modalInPlace;
    }

    private void rollbackAndClearDrag() {
        var drag = this.activeDrag;
        this.activeDrag = null;
        this.activeSnap = null;
        this.dragGesture.cancel();
        if (drag != null) {
            drag.cancel(this.stateStore);
        }
    }

    private void selectWidget(WidgetId id) {
        if (!id.equals(this.selectedWidget)) {
            this.resetArmed = false;
            this.selectedWidget = id;
            this.cachedHostOptions = null;
            this.rebuildInspector();
        }
    }

    private void markDirty() {
        if (this.editSession != null && !this.editSession.closed()) {
            this.editSession.markDirty();
        }
    }

    private boolean containsWidget(WidgetId id) {
        for (var widget : this.editableWidgets) {
            if (widget.getId().equals(id)) {
                return true;
            }
        }
        return false;
    }

    private @Nullable WidgetDefinition<?, ?, ?> findSelected() {
        if (this.selectedWidget == null) {
            return null;
        }
        for (var widget : this.editableWidgets) {
            if (widget.getId().equals(this.selectedWidget)) {
                return widget;
            }
        }
        return this.registry.find(this.selectedWidget).orElse(null);
    }

    private @Nullable WidgetRenderResult hitResult(double x, double y) {
        for (int index = this.lastResults.size() - 1; index >= 0; index--) {
            var result = this.lastResults.get(index);
            if (this.canvasVisibleWidgets.contains(result.definition().getId()) && result.bounds().contains(x, y)) {
                return result;
            }
        }
        return null;
    }

    private String currentProfile(WidgetDefinition<?, ?, ?> definition) {
        String override = this.profileOverrides.get(definition.getId());
        if (override != null) {
            return override;
        }
        return definition.placementProfileKeys().isEmpty() ? "default" : definition.placementProfileKeys().getFirst();
    }

    private void rebuildInspector() {
        this.inspector.rebuild(
            this.open,
            this.collapsed,
            this.editableWidgets,
            this.findSelected(),
            this.resetArmed);
    }

    private void ensureStatusBar() {
        if (this.statusBarHost == null) {
            this.rebuildStatusBar(false);
        }
    }

    private void rebuildStatusBar(boolean focusToggleIfKeyboard) {
        boolean restoreToggleFocus = focusToggleIfKeyboard
            || (this.statusBarHost != null
                && this.toggleInspectorButton != null
                && this.statusBarHost.focused() == this.toggleInspectorButton);
        boolean keepKeyboardFocus = focusToggleIfKeyboard
            || (this.statusBarHost != null && this.statusBarHost.isKeyboardFocusVisible());

        this.disposeStatusBar();
        if (!this.open || (!this.modalInPlace && !this.collapsed)) {
            return;
        }

        var bar = UiFlow.horizontal(UiSizing.content(), UiSizing.content())
            .padding(UiInsets.both(8, 4))
            .gap(6)
            .verticalAlignment(UiAlign.Vertical.CENTER);
        bar.surface(UiKitSurfaces.defaultPanel());

        if (this.modalInPlace) {
            bar.child(new UiLabel(
                Component.literal("Editing Widgets").withStyle(UiStyles.heading()),
                UiTokens.colors().textPrimary()));
            this.statusBarHint = new UiLabel(
                Component.literal("Drag to move, Arrows to nudge, Alt free-drag, Esc to finish"),
                UiTokens.colors().textMuted());
            bar.child(this.statusBarHint);
        }

        this.toggleInspectorButton = UiKitButton.subtle(
            this.collapsed ? "Show Inspector" : "Hide Inspector",
            () -> {
                this.collapsed = !this.collapsed;
                this.rebuildStatusBar(false);
                this.rebuildInspector();
            });
        bar.child(this.toggleInspectorButton);

        if (this.modalInPlace) {
            bar.child(UiKitButton.primary("Done", this::close));
        }

        this.statusBarPreferredWidth = bar.measure(UiSize.of(Integer.MAX_VALUE, 40)).width();
        this.statusBarHost = new UiHost<>(bar, 0, 0, 1, 1);
        if (restoreToggleFocus && this.toggleInspectorButton != null) {
            this.statusBarHost.focus(this.toggleInspectorButton, keepKeyboardFocus);
        }
    }

    private void layoutAndRenderStatusBar(
        GuiGraphicsExtractor graphics,
        int mouseX,
        int mouseY,
        float partialTick,
        WidgetCanvas canvas,
        int topInset
    ) {
        if (this.statusBarHost == null) {
            return;
        }
        int available = Math.max(100, canvas.width() - MARGIN * 2);
        if (this.statusBarHint != null) {
            this.statusBarHint.visible(this.statusBarPreferredWidth <= available);
        }
        var measured = this.statusBarHost.root().measure(UiSize.of(available, 40));
        int barX = canvas.x() + Math.max(MARGIN, (canvas.width() - measured.width()) / 2);
        int barY = canvas.y() + Math.max(MARGIN, topInset);
        this.statusBarBounds = new WidgetBounds(barX, barY, measured.width(), measured.height());
        this.statusBarHost.moveAndResize(barX, barY, measured.width(), measured.height());
        this.statusBarHost.render(graphics, mouseX, mouseY, partialTick);
    }

    private void disposeStatusBar() {
        if (this.statusBarHost != null) {
            this.statusBarHost.dispose();
            this.statusBarHost = null;
            this.statusBarHint = null;
            this.toggleInspectorButton = null;
        }
    }

    private final class InspectorCallbacks implements WidgetInspectorPanel.Callbacks {
        @Override
        public boolean isCanvasVisible(WidgetId id) {
            return WidgetEditor.this.canvasVisibleWidgets.contains(id);
        }

        @Override
        public String currentProfile(WidgetDefinition<?, ?, ?> definition) {
            return WidgetEditor.this.currentProfile(definition);
        }

        @Override
        public void onCollapse() {
            boolean keyboardDriven = WidgetEditor.this.inspector.host() != null
                && WidgetEditor.this.inspector.host().isKeyboardFocusVisible();
            WidgetEditor.this.collapsed = true;
            WidgetEditor.this.rebuildInspector();
            WidgetEditor.this.rebuildStatusBar(keyboardDriven);
        }

        @Override
        public void onSelectWidget(WidgetId id) {
            WidgetEditor.this.selectWidget(id);
        }

        @Override
        public void onToggleCanvasVisibility(WidgetId id) {
            if (!WidgetEditor.this.canvasVisibleWidgets.remove(id)) {
                WidgetEditor.this.canvasVisibleWidgets.add(id);
            }
            WidgetEditor.this.cachedHostOptions = null;
            WidgetEditor.this.rebuildInspector();
        }

        @Override
        public void onSelectProfile(WidgetId id, String profile) {
            WidgetEditor.this.profileOverrides.put(id, profile);
            WidgetEditor.this.cachedHostOptions = null;
            WidgetEditor.this.rebuildInspector();
        }

        @Override
        public void onResetAllClicked(WidgetDefinition<?, ?, ?> selected) {
            if (WidgetEditor.this.resetArmed) {
                WidgetEditor.this.stateStore.resetAll(selected);
                WidgetEditor.this.markDirty();
            }
            WidgetEditor.this.resetArmed = !WidgetEditor.this.resetArmed;
            WidgetEditor.this.rebuildInspector();
        }

        @Override
        public void onStateChanged(boolean rebuildInspector) {
            WidgetEditor.this.markDirty();
            if (rebuildInspector) {
                WidgetEditor.this.rebuildInspector();
            }
        }
    }
}
