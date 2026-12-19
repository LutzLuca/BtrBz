package com.github.lutzluca.btrbz.core.widgets.manager;

import com.github.lutzluca.btrbz.compat.mc.InputCompat;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.kit.UiAlign;
import com.github.lutzluca.btrbz.core.ui.kit.UiCheckbox;
import com.github.lutzluca.btrbz.core.ui.kit.UiDivider;
import com.github.lutzluca.btrbz.core.ui.kit.UiDragGesture;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiHost;
import com.github.lutzluca.btrbz.core.ui.kit.UiInsets;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitButton;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitSurfaces;
import com.github.lutzluca.btrbz.core.ui.kit.UiLabel;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiScrollView;
import com.github.lutzluca.btrbz.core.ui.kit.UiSize;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.kit.UiSlider;
import com.github.lutzluca.btrbz.core.ui.kit.UiTextBox;
import com.github.lutzluca.btrbz.core.ui.style.UiGlyphs;
import com.github.lutzluca.btrbz.core.ui.style.UiIcons;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.WidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.WidgetId;
import com.github.lutzluca.btrbz.core.widgets.WidgetRegistry;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetStateStore;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetBounds;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetCanvas;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetPlacementDrag;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetScaleResolver;
import com.github.lutzluca.btrbz.core.widgets.runtime.WidgetHostOptions;
import com.github.lutzluca.btrbz.core.widgets.runtime.WidgetRenderResult;
import com.github.lutzluca.btrbz.core.widgets.ui.BazaarUi;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetTooltips;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ARGB;
import org.jetbrains.annotations.Nullable;

/**
 * Reusable widget editor controller shared by in-place Bazaar/Sign overlays, standalone
 * {@link WidgetManagementScreen}, and Storybook.
 */
public final class WidgetEditor {
    private static final int INSPECTOR_WIDTH = 236;
    private static final int MARGIN = 8;

    private final WidgetRegistry registry;
    private final WidgetStateStore stateStore;
    private final boolean modalInPlace;
    private final Runnable onClosed;

    private final UiDragGesture dragGesture = new UiDragGesture(2.0);
    private final Map<WidgetId, String> profileOverrides = new LinkedHashMap<>();

    private final Set<WidgetId> canvasVisibleWidgets = new HashSet<>();
    private final Set<Integer> swallowedReleaseButtons = new HashSet<>();
    private boolean resetArmed;
    private boolean open;
    private @Nullable InspectorPosition inspectorPosition;
    private boolean collapsed;
    private List<WidgetDefinition<?, ?, ?>> editableWidgets = List.of();
    private @Nullable WidgetId selectedWidget;
    private @Nullable WidgetManagerEditSession editSession;

    private @Nullable UiHost<UiFlow> inspectorHost;
    private WidgetBounds inspectorBounds = new WidgetBounds(0, 0, 1, 1);
    private double inspectorScrollOffset;
    private @Nullable UiScrollView inspectorScroll;

    private @Nullable UiHost<UiFlow> statusBarHost;
    private @Nullable UiLabel statusBarHint;
    private int statusBarPreferredWidth;
    private WidgetBounds statusBarBounds = new WidgetBounds(0, 0, 1, 1);

    private WidgetCanvas lastCanvas = new WidgetCanvas(0, 0, 1, 1);
    private List<WidgetRenderResult> lastResults = List.of();
    private @Nullable WidgetPlacementDrag activeDrag;

    public WidgetEditor(
        WidgetRegistry registry,
        WidgetStateStore stateStore,
        boolean modalInPlace,
        Runnable onClosed
    ) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.stateStore = Objects.requireNonNull(stateStore, "stateStore");
        this.modalInPlace = modalInPlace;
        this.onClosed = Objects.requireNonNull(onClosed, "onClosed");
    }

    public boolean isOpen() {
        return this.open;
    }

    public @Nullable WidgetId selectedWidget() {
        return this.selectedWidget;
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
        this.activeDrag = null;
        this.dragGesture.cancel();

        if (initialSelection != null && this.containsWidget(initialSelection)) {
            this.selectedWidget = initialSelection;
        } else if (this.selectedWidget == null || !this.containsWidget(this.selectedWidget)) {
            this.selectedWidget = this.editableWidgets.isEmpty() ? null : this.editableWidgets.getFirst().getId();
        }

        this.rebuildInspector();
        this.rebuildStatusBar();
    }

    public void close() {
        if (this.open) {
            this.finishSession();
            this.onClosed.run();
        }
    }

    public void dispose() {
        this.swallowedReleaseButtons.clear();
        this.finishSession();
    }

    private void finishSession() {
        this.open = false;
        this.inspectorPosition = null;
        this.canvasVisibleWidgets.clear();
        this.resetArmed = false;
        this.selectedWidget = null;
        this.editableWidgets = List.of();
        this.profileOverrides.clear();
        this.lastResults = List.of();
        this.inspectorScrollOffset = 0;
        this.collapsed = false;
        this.activeDrag = null;
        this.dragGesture.cancel();
        this.disposeHosts();

        var session = this.editSession;
        this.editSession = null;
        if (session != null) {
            session.close();
        }
    }

    public WidgetHostOptions hostOptions() {
        return WidgetHostOptions.management(this.selectedWidget, this.canvasVisibleWidgets, this.profileOverrides);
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
        this.lastCanvas = canvas;
        this.lastResults = List.copyOf(results);

        if (this.modalInPlace) {
            this.ensureStatusBar();
            this.layoutAndRenderStatusBar(graphics, mouseX, mouseY, partialTick, canvas, topInset);
        }

        if (!this.collapsed) {
            this.ensureInspector();
            this.layoutAndRenderInspector(graphics, mouseX, mouseY, partialTick, canvas, topInset);
        } else if (!this.modalInPlace) {
            this.ensureStatusBar();
            this.layoutAndRenderStatusBar(graphics, mouseX, mouseY, partialTick, canvas, topInset);
        }

        if (this.statusBarHost != null && this.statusBarBounds.contains(mouseX, mouseY)) {
            this.statusBarHost.renderTooltip(graphics, mouseX, mouseY);
        } else if (!this.collapsed && this.inspectorHost != null && this.inspectorBounds.contains(mouseX, mouseY)) {
            this.inspectorHost.renderTooltip(graphics, mouseX, mouseY);
        }
    }

    public boolean mouseClicked(MouseButtonEvent event, boolean doubled) {
        if (!this.open) {
            return false;
        }

        // A button action can close the editor before the matching release arrives.
        this.swallowedReleaseButtons.add(event.button());
        if (this.statusBarHost != null && this.statusBarBounds.contains(event.x(), event.y())) {
            if (this.inspectorHost != null) {
                this.inspectorHost.focus(null);
            }
            this.statusBarHost.mouseClicked(event, doubled);
            return true;
        }

        if (this.statusBarHost != null) {
            this.statusBarHost.focus(null);
        }
        if (!this.collapsed && this.inspectorHost != null
            && (this.inspectorHost.hasOverlays() || this.inspectorBounds.contains(event.x(), event.y()))) {
            this.inspectorHost.mouseClicked(event, doubled);
            return true;
        }

        if (this.inspectorHost != null) {
            this.inspectorHost.focus(null);
        }
        if (InputCompat.isPrimaryClick(event)) {
            var hit = this.hitResult(event.x(), event.y());
            if (hit != null) {
                var id = hit.definition().getId();
                if (!id.equals(this.selectedWidget)) {
                    this.resetArmed = false;
                    this.selectedWidget = id;
                    this.rebuildInspector();
                }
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

        if (this.activeDrag != null && this.activeDrag.button() == event.button()) {
            if (this.dragGesture.update(event.x(), event.y())) {
                this.activeDrag.apply(this.stateStore, event.x(), event.y(), false);
                this.markDirty();
            }
            return true;
        }

        if (this.statusBarHost != null && this.statusBarHost.isCapturingMouse()) {
            this.statusBarHost.mouseDragged(event, deltaX, deltaY);
            return true;
        }

        if (!this.collapsed && this.inspectorHost != null && this.inspectorHost.isCapturingMouse()) {
            this.inspectorHost.mouseDragged(event, deltaX, deltaY);
            return true;
        }

        return this.modalInPlace;
    }

    public boolean mouseReleased(MouseButtonEvent event) {
        boolean pressedWhileOpen = this.swallowedReleaseButtons.remove(event.button());
        if (!this.open) {
            return pressedWhileOpen;
        }

        if (this.activeDrag != null && this.activeDrag.button() == event.button()) {
            boolean moved = this.dragGesture.end();
            if (moved) {
                this.activeDrag.apply(this.stateStore, event.x(), event.y(), false);
                this.markDirty();
            }
            this.activeDrag = null;
            return true;
        }

        if (this.statusBarHost != null && this.statusBarHost.isCapturingMouse()) {
            this.statusBarHost.mouseReleased(event);
            return true;
        }

        if (!this.collapsed && this.inspectorHost != null && this.inspectorHost.isCapturingMouse()) {
            this.inspectorHost.mouseReleased(event);
            return true;
        }

        return pressedWhileOpen || this.modalInPlace;
    }

    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (!this.open) {
            return false;
        }

        if (!this.collapsed && this.inspectorHost != null && this.inspectorBounds.contains(mouseX, mouseY)) {
            this.inspectorHost.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
            return true;
        }

        return this.modalInPlace;
    }

    void clearFocus() {
        if (this.inspectorHost != null) {
            this.inspectorHost.focus(null);
        }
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

        if (this.inspectorHost != null && this.inspectorHost.hasOverlays()) {
            return this.inspectorHost.keyPressed(event);
        }
        if (InputCompat.isEscapeKey(event)) {
            this.close();
            return true;
        }
        if (InputCompat.isTabKey(event)) {
            return UiHost.cycleFocus(event.hasShiftDown(), this.statusBarHost, topBar, this.inspectorHost)
                || this.modalInPlace;
        }

        return (topBar != null && topBar.keyPressed(event))
            || (this.statusBarHost != null && this.statusBarHost.keyPressed(event))
            || (this.inspectorHost != null && this.inspectorHost.keyPressed(event))
            || this.modalInPlace;
    }

    public boolean keyReleased(KeyEvent event) {
        return this.open && this.modalInPlace;
    }

    public boolean charTyped(CharacterEvent event) {
        if (!this.open) {
            return false;
        }
        if (!this.collapsed && this.inspectorHost != null && this.inspectorHost.charTyped(event)) {
            return true;
        }
        return this.modalInPlace;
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

    private void ensureStatusBar() {
        if (this.statusBarHost == null) {
            this.rebuildStatusBar();
        }
    }

    private void rebuildStatusBar() {
        if (this.statusBarHost != null) {
            this.statusBarHost.dispose();
            this.statusBarHost = null;
            this.statusBarHint = null;
        }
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
                Component.literal("Drag to move, Esc to finish"),
                UiTokens.colors().textMuted());
            bar.child(this.statusBarHint);
        }

        var toggleInspector = UiKitButton.subtle(
            this.collapsed ? "Show Inspector" : "Hide Inspector",
            () -> {
                this.collapsed = !this.collapsed;
                this.rebuildStatusBar();
                this.rebuildInspector();
            });
        bar.child(toggleInspector);

        if (this.modalInPlace) {
            bar.child(UiKitButton.primary("Done", this::close));
        }

        this.statusBarPreferredWidth = bar.measure(UiSize.of(Integer.MAX_VALUE, 40)).width();
        this.statusBarHost = new UiHost<>(bar, 0, 0, 1, 1);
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

    private void ensureInspector() {
        if (this.inspectorHost == null) {
            this.rebuildInspector();
        }
    }

    private void rebuildInspector() {
        if (this.inspectorScroll != null) {
            this.inspectorScrollOffset = this.inspectorScroll.scrollOffset();
        }
        if (this.inspectorHost != null) {
            this.inspectorHost.dispose();
            this.inspectorHost = null;
            this.inspectorScroll = null;
        }
        if (!this.open || this.collapsed) {
            return;
        }

        var colors = UiTokens.colors();
        var root = UiFlow.vertical(UiSizing.fill(100), UiSizing.fill(100))
            .padding(UiInsets.of(6))
            .gap(4);
        root.surface(UiKitSurfaces.borderedCard(
            colors.surface(), colors.border(), UiTokens.density().panelRadius()));

        var header = new InspectorHeader()
            .verticalAlignment(UiAlign.Vertical.CENTER)
            .gap(4);
        header.child(new UiLabel(
            Component.literal("Widgets").withStyle(UiStyles.heading()),
            colors.textPrimary()));
        header.child(BazaarUi.spacer());
        header.child(UiKitButton.compactIcon(UiIcons.MINUS, 8, Component.literal("Collapse inspector"), () -> {
            this.collapsed = true;
            this.rebuildInspector();
            this.rebuildStatusBar();
        }));
        root.child(header);
        root.child(new UiDivider());

        var body = UiFlow.vertical(UiSizing.fill(100), UiSizing.content())
            .padding(UiInsets.of(0, 8, 0, 10))
            .gap(5);

        var widgetList = UiFlow.vertical(UiSizing.fill(100), UiSizing.content()).gap(2);
        for (var widget : this.editableWidgets) {
            var row = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
                .verticalAlignment(UiAlign.Vertical.CENTER)
                .gap(4);
            var id = widget.getId();
            boolean visible = this.canvasVisibleWidgets.contains(id);
            boolean active = this.stateStore.isActive(widget);
            var dot = Component.literal(UiGlyphs.DOT + " ")
                .withStyle(UiStyles.color(active ? colors.success() : colors.textDisabled()));
            var label = Component.empty().append(dot).append(Component.literal(widget.getDisplayName())
                .withStyle(UiStyles.color(visible ? colors.textPrimary() : colors.textMuted())));
            var button = UiKitButton.text(label, _ -> {
                if (!id.equals(this.selectedWidget)) {
                    this.resetArmed = false;
                    this.selectedWidget = id;
                    this.rebuildInspector();
                }
            });
            button.horizontalSizing(UiSizing.expand(100));
            button.leftAligned(true);
            button.selected(id.equals(this.selectedWidget));
            row.child(button);
            row.child(UiKitButton.compactIcon(
                visible ? UiIcons.EYE : UiIcons.EYE_OFF, 12,
                Component.literal(visible ? "Hide from preview" : "Show in preview"),
                () -> {
                    if (visible) {
                        this.canvasVisibleWidgets.remove(id);
                    } else {
                        this.canvasVisibleWidgets.add(id);
                    }
                    this.rebuildInspector();
                }));
            widgetList.child(row);
        }
        body.child(widgetList);

        var selected = this.findSelected();
        if (selected != null) {
            body.child(new UiDivider());
            this.appendSelectedControls(body, selected);
        }

        body.child(new UiDivider());
        this.appendGlobalControls(body);

        this.inspectorScroll = new UiScrollView(UiSizing.fill(100), UiSizing.expand(100), body)
            .restoreScrollOffset(this.inspectorScrollOffset);
        root.child(this.inspectorScroll);

        this.inspectorHost = new UiHost<>(root, 0, 0, INSPECTOR_WIDTH, 200);
    }

    private void appendSelectedControls(UiFlow body, WidgetDefinition<?, ?, ?> selected) {
        var colors = UiTokens.colors();
        body.child(new UiLabel(
            Component.literal(selected.getDisplayName()).withStyle(UiStyles.heading()),
            colors.textPrimary()));

        var enabledToggle = new UiCheckbox(
            Component.literal("Enabled"),
            this.stateStore.isActive(selected),
            checked -> {
                this.stateStore.setActive(selected, checked, false);
                this.markDirty();
                this.rebuildInspector();
            });
        enabledToggle.tooltip(WidgetTooltips.wrapped("Enable or disable this widget on supported screens."));
        body.child(enabledToggle);

        var profileKeys = selected.placementProfileKeys();
        String currentProfile = this.currentProfile(selected);
        if (profileKeys.size() > 1) {
            var profileBtn = UiKitButton.text(
                Component.literal("Profile: " + selected.placementProfileLabel(currentProfile)),
                _ -> {
                    int idx = profileKeys.indexOf(currentProfile);
                    String next = profileKeys.get((idx + 1) % profileKeys.size());
                    this.profileOverrides.put(selected.getId(), next);
                    this.rebuildInspector();
                });
            profileBtn.horizontalSizing(UiSizing.fill(100));
            profileBtn.tooltip(WidgetTooltips.wrapped("Switch which screen placement profile is being edited."));
            body.child(profileBtn);
        }

        boolean customScale = this.stateStore.hasWidgetScaleOverride(selected);
        var overrideToggle = new UiCheckbox(
            Component.literal("Custom scale"),
            customScale,
            checked -> {
                this.stateStore.setWidgetScaleOverride(selected, checked, false);
                this.markDirty();
                this.rebuildInspector();
            });
        body.child(overrideToggle);

        if (customScale) {
            var scaleSlider = new UiSlider(
                WidgetScaleResolver.MIN_SCALE,
                WidgetScaleResolver.MAX_SCALE,
                0.05,
                this.stateStore.widgetScale(selected),
                value -> Component.literal(String.format(Locale.ROOT, "Scale %.2fx", value)),
                value -> {
                    this.stateStore.setWidgetScale(selected, value, false);
                    this.markDirty();
                });
            body.child(scaleSlider);
        }

        this.appendBackgroundControls(
            body,
            "Custom background",
            this.stateStore.hasBackgroundOverride(selected),
            () -> this.stateStore.backgroundColor(selected),
            enabled -> {
                this.stateStore.setBackgroundOverride(selected, enabled, false);
                this.markDirty();
                this.rebuildInspector();
            },
            argb -> {
                this.stateStore.setBackgroundColor(selected, argb, false);
                this.markDirty();
            });

        var settingsPanel = this.stateStore.isIsolated() ? null : selected.settingsPanel(this::markDirty);
        if (settingsPanel != null) {
            body.child(new UiDivider());
            body.child(new UiLabel(Component.literal("Settings"), colors.textMuted()));
            body.child(settingsPanel);
        }

        var resetRow = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content()).gap(4);
        var resetPos = UiKitButton.text("Reset pos", () -> {
            this.stateStore.resetPlacement(selected, currentProfile, false);
            this.markDirty();
        });
        resetPos.horizontalSizing(UiSizing.expand(50));
        var resetAll = UiKitButton.text(
            this.resetArmed
                ? Component.literal("Confirm reset").withStyle(UiStyles.color(colors.error()))
                : Component.literal("Reset all"),
            _ -> {
                if (this.resetArmed) {
                    this.stateStore.resetAll(selected, false);
                    this.markDirty();
                }
                this.resetArmed = !this.resetArmed;
                this.rebuildInspector();
            });
        resetAll.horizontalSizing(UiSizing.expand(50));
        resetRow.child(resetPos);
        resetRow.child(resetAll);
        body.child(resetRow);
    }

    private void appendGlobalControls(UiFlow body) {
        var colors = UiTokens.colors();
        body.child(new UiLabel(Component.literal("Global"), colors.textMuted()));

        var globalScale = new UiSlider(
            WidgetScaleResolver.MIN_SCALE,
            WidgetScaleResolver.MAX_SCALE,
            0.05,
            this.stateStore.globalFineTuneScale(),
            value -> Component.literal(String.format(Locale.ROOT, "Global scale %.2fx", value)),
            value -> {
                this.stateStore.setGlobalFineTuneScale(value, false);
                this.markDirty();
            });
        body.child(globalScale);

        var altDrag = new UiCheckbox(
            Component.literal("Alt-drag in Bazaar"),
            this.stateStore.runtimeDragging(),
            checked -> {
                this.stateStore.setRuntimeDragging(checked, false);
                this.markDirty();
            });
        body.child(altDrag);

        var showLauncher = new UiCheckbox(
            Component.literal("Show edit launcher"),
            this.stateStore.managerLauncherVisible(),
            checked -> {
                this.stateStore.setManagerLauncherVisible(checked, false);
                this.markDirty();
            });
        body.child(showLauncher);

        this.appendBackgroundControls(
            body,
            "Global background",
            this.stateStore.hasGlobalBackgroundOverride(),
            this.stateStore::globalBackgroundColor,
            enabled -> {
                this.stateStore.setGlobalBackgroundOverride(enabled, false);
                this.markDirty();
                this.rebuildInspector();
            },
            argb -> {
                this.stateStore.setGlobalBackgroundColor(argb, false);
                this.markDirty();
            });
    }

    private void appendBackgroundControls(
        UiFlow body,
        String label,
        boolean customEnabled,
        IntSupplier currentArgb,
        Consumer<Boolean> onToggle,
        IntConsumer onColorChanged
    ) {
        var toggle = new UiCheckbox(Component.literal(label), customEnabled, onToggle);
        body.child(toggle);
        if (!customEnabled) {
            return;
        }

        int initial = currentArgb.getAsInt();
        int initialOpacity = (int) Math.round(ARGB.alpha(initial) / 255.0 * 100.0);

        var hexRow = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
            .verticalAlignment(UiAlign.Vertical.CENTER)
            .gap(4);
        var swatch = new ColorSwatch(currentArgb, 16, null);
        var hexBox = new UiTextBox("#18181A")
            .maxLength(7)
            .value(formatHexRgb(initial));
        hexBox.horizontalSizing(UiSizing.expand(100));
        hexBox.onChanged(text -> {
            int parsed = parseHexRgb(text);
            if (parsed >= 0) {
                int alpha = ARGB.alpha(currentArgb.getAsInt());
                onColorChanged.accept((alpha << 24) | parsed);
            }
        });
        hexRow.child(swatch);
        hexRow.child(hexBox);
        body.child(hexRow);

        var opacitySlider = new UiSlider(
            0.0,
            100.0,
            5.0,
            initialOpacity,
            value -> Component.literal("Opacity " + Math.round(value) + "%"),
            value -> {
                int rgb = currentArgb.getAsInt() & 0x00FFFFFF;
                int alpha = (int) Math.round(Math.clamp(value, 0.0, 100.0) / 100.0 * 255.0);
                onColorChanged.accept((alpha << 24) | rgb);
            });
        body.child(opacitySlider);

        int[] presets = {
            0x00000000,
            0xF018181A,
            0xE60C0C0E,
            0xE61A1E28,
            0xE6121622,
            0xE61F1B18
        };
        String[] presetLabels = {
            "Transparent",
            "Charcoal",
            "Black",
            "Slate",
            "Midnight",
            "Warm dark"
        };
        var presetsRow = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
            .verticalAlignment(UiAlign.Vertical.CENTER)
            .gap(4);
        for (int index = 0; index < presets.length; index++) {
            int preset = presets[index];
            var chip = new ColorSwatch(() -> preset, 14, () -> {
                onColorChanged.accept(preset);
                hexBox.value(formatHexRgb(preset));
                opacitySlider.value(Math.round(ARGB.alpha(preset) / 255.0 * 100.0));
            });
            chip.tooltip(Component.literal(presetLabels[index]));
            presetsRow.child(chip);
        }
        body.child(presetsRow);
    }

    private static String formatHexRgb(int argb) {
        return String.format(Locale.ROOT, "#%06X", argb & 0x00FFFFFF);
    }

    private static int parseHexRgb(String raw) {
        if (raw == null) {
            return -1;
        }
        String trimmed = raw.trim();
        if (trimmed.startsWith("#")) {
            trimmed = trimmed.substring(1);
        }
        if (trimmed.length() != 6) {
            return -1;
        }
        int value = 0;
        for (int index = 0; index < 6; index++) {
            int digit = Character.digit(trimmed.charAt(index), 16);
            if (digit < 0) {
                return -1;
            }
            value = (value << 4) | digit;
        }
        return value;
    }

    private static final class ColorSwatch extends UiNode {
        private final IntSupplier color;
        private final @Nullable Runnable onClick;

        private ColorSwatch(IntSupplier color, int size, @Nullable Runnable onClick) {
            this.color = color;
            this.onClick = onClick;
            this.sizing(UiSizing.fixed(size), UiSizing.fixed(size));
            if (onClick != null) {
                this.cursor(CursorTypes.POINTING_HAND);
            }
        }

        @Override
        public boolean onMouseDown(MouseButtonEvent event, boolean doubled) {
            if (this.onClick != null && InputCompat.isPrimaryClick(event)) {
                this.onClick.run();
                return true;
            }
            return false;
        }

        @Override
        public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
            if (!this.visible) {
                return;
            }
            super.draw(graphics, mouseX, mouseY, partialTick, delta);
            var colors = UiTokens.colors();
            boolean hovered = this.onClick != null && this.isInBoundingBox(mouseX, mouseY);
            int argb = this.color.getAsInt();
            // Checkerboard backdrop for transparent/translucent previews.
            int half = Math.max(1, this.width / 2);
            graphics.fill(this.x + 1, this.y + 1, this.x + this.width - 1, this.y + this.height - 1, 0xFF2B2B30);
            graphics.fill(this.x + 1, this.y + 1, this.x + half, this.y + half, 0xFF42424A);
            graphics.fill(this.x + half, this.y + half, this.x + this.width - 1, this.y + this.height - 1, 0xFF42424A);
            if (ARGB.alpha(argb) > 0) {
                graphics.fill(this.x + 1, this.y + 1, this.x + this.width - 1, this.y + this.height - 1, argb);
            }
            graphics.outline(this.x, this.y, this.width, this.height,
                hovered ? colors.borderHover() : colors.border());
        }
    }

    private String currentProfile(WidgetDefinition<?, ?, ?> definition) {
        String override = this.profileOverrides.get(definition.getId());
        if (override != null) {
            return override;
        }
        return definition.placementProfileKeys().isEmpty() ? "default" : definition.placementProfileKeys().getFirst();
    }

    private void layoutAndRenderInspector(
        GuiGraphicsExtractor graphics,
        int mouseX,
        int mouseY,
        float partialTick,
        WidgetCanvas canvas,
        int topInset
    ) {
        if (this.inspectorHost == null) {
            return;
        }
        int width = Math.min(INSPECTOR_WIDTH, canvas.width());
        int right = canvas.x() + canvas.width() - width;
        int bottom = canvas.y() + canvas.height();
        int top = Math.min(bottom - 1, canvas.y() + Math.max(MARGIN, topInset + (this.modalInPlace ? 32 : 0)));
        int availableHeight = bottom - top;
        int height = Math.min(340, availableHeight - availableHeight / 6);
        int x = this.inspectorPosition == null ? right - MARGIN : this.inspectorPosition.x();
        int y = this.inspectorPosition == null ? top : this.inspectorPosition.y();
        x = Math.clamp(x, canvas.x(), right);
        y = Math.clamp(y, top, bottom - height);

        this.inspectorBounds = new WidgetBounds(x, y, width, height);
        this.inspectorHost.moveAndResize(x, y, width, height);
        this.inspectorHost.render(graphics, mouseX, mouseY, partialTick);
    }

    private record InspectorPosition(int x, int y) {}

    private final class InspectorHeader extends UiFlow {
        private double grabX;
        private double grabY;

        private InspectorHeader() {
            super(Axis.HORIZONTAL, UiSizing.fill(100), UiSizing.content());
        }

        @Override
        public boolean onMouseDown(MouseButtonEvent event, boolean doubled) {
            if (!InputCompat.isPrimaryClick(event)) {
                return false;
            }
            this.grabX = event.x() - WidgetEditor.this.inspectorBounds.x();
            this.grabY = event.y() - WidgetEditor.this.inspectorBounds.y();
            return true;
        }

        @Override
        public boolean onMouseDrag(MouseButtonEvent event, double deltaX, double deltaY) {
            WidgetEditor.this.inspectorPosition = new InspectorPosition(
                (int) Math.round(event.x() - this.grabX),
                (int) Math.round(event.y() - this.grabY));
            return true;
        }

        @Override
        public boolean onMouseUp(MouseButtonEvent event) {
            return true;
        }
    }

    private void disposeHosts() {
        if (this.inspectorHost != null) {
            this.inspectorHost.dispose();
            this.inspectorHost = null;
            this.inspectorScroll = null;
        }
        if (this.statusBarHost != null) {
            this.statusBarHost.dispose();
            this.statusBarHost = null;
            this.statusBarHint = null;
        }
    }
}
