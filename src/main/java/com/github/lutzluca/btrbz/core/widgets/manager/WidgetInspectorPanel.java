package com.github.lutzluca.btrbz.core.widgets.manager;

import com.github.lutzluca.btrbz.compat.mc.InputCompat;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.kit.UiAlign;
import com.github.lutzluca.btrbz.core.ui.kit.UiCheckbox;
import com.github.lutzluca.btrbz.core.ui.kit.UiDivider;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiHost;
import com.github.lutzluca.btrbz.core.ui.kit.UiInsets;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitButton;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitSurfaces;
import com.github.lutzluca.btrbz.core.ui.kit.UiLabel;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiScrollView;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.kit.UiSlider;
import com.github.lutzluca.btrbz.core.ui.kit.UiIconView;
import com.github.lutzluca.btrbz.core.ui.style.UiIcons;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.WidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.WidgetId;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetStateStore;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetBounds;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetCanvas;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetScaleResolver;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetTooltips;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/** Floating widget inspector panel with draggable header and focus preservation across rebuilds. */
final class WidgetInspectorPanel {
    private static final int INSPECTOR_WIDTH = 236;
    private static final int MARGIN = 8;

    private final WidgetStateStore stateStore;
    private final Callbacks callbacks;

    private @Nullable UiHost<UiFlow> host;
    private @Nullable UiScrollView scroll;
    private double scrollOffset;
    private WidgetBounds bounds = new WidgetBounds(0, 0, 1, 1);
    private DockSide dockSide = DockSide.Right;
    private @Nullable Position position;
    private @Nullable Position preDragPosition;
    private boolean draggingHeader;
    private int headerDragButton = -1;
    private final Map<String, UiNode> focusTargets = new HashMap<>();

    private enum DockSide {
        Left,
        Right
    }

    WidgetInspectorPanel(WidgetStateStore stateStore, Callbacks callbacks) {
        this.stateStore = Objects.requireNonNull(stateStore, "stateStore");
        this.callbacks = Objects.requireNonNull(callbacks, "callbacks");
    }

    @Nullable
    UiHost<UiFlow> host() {
        return this.host;
    }

    boolean contains(double x, double y) {
        return this.host != null && this.bounds.contains(x, y);
    }

    boolean isCapturingMouse() {
        return this.host != null && this.host.isCapturingMouse();
    }

    boolean isDraggingHeader() {
        return this.draggingHeader;
    }

    WidgetBounds bounds() {
        return this.bounds;
    }

    @Nullable
    Position position() {
        return this.position;
    }

    void mountHeaderForTest(WidgetBounds testBounds) {
        this.dispose();
        var root = UiFlow.vertical(UiSizing.fill(100), UiSizing.fill(100));
        var header = new InspectorHeader();
        header.verticalSizing(UiSizing.fixed(20));
        root.child(header);
        this.bounds = testBounds;
        this.host = new UiHost<>(root, testBounds.x(), testBounds.y(), testBounds.width(), testBounds.height());
        this.host.ensureLayout();
    }

    int cancelHeaderDrag() {
        if (!this.draggingHeader) {
            return -1;
        }
        int button = this.headerDragButton;
        this.position = this.preDragPosition;
        this.draggingHeader = false;
        this.headerDragButton = -1;
        this.preDragPosition = null;
        if (this.host != null) {
            this.host.cancelMouseCapture();
        }
        return button;
    }

    boolean hasFocus() {
        return this.host != null && this.host.focused() != null;
    }

    void clearFocus() {
        if (this.host != null) {
            this.host.focus(null);
        }
    }

    void reset() {
        this.dockSide = DockSide.Right;
        this.position = null;
        this.preDragPosition = null;
        this.draggingHeader = false;
        this.headerDragButton = -1;
        this.scrollOffset = 0;
        this.dispose();
    }

    void dispose() {
        this.draggingHeader = false;
        this.headerDragButton = -1;
        this.preDragPosition = null;
        if (this.host != null) {
            this.host.dispose();
            this.host = null;
            this.scroll = null;
        }
        this.focusTargets.clear();
    }

    void rebuild(
        boolean open,
        boolean collapsed,
        List<WidgetDefinition<?, ?, ?>> editableWidgets,
        @Nullable WidgetDefinition<?, ?, ?> selected,
        boolean resetArmed
    ) {
        var focus = this.captureFocus();

        if (this.scroll != null) {
            this.scrollOffset = this.scroll.scrollOffset();
        }
        this.dispose();
        if (!open || collapsed) {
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
        var grip = UiIconView.tinted(UiIcons.DRAG_GRIP, 7, 7, colors::textMuted);
        grip.tooltip(WidgetTooltips.wrapped("Drag header to move inspector"));
        header.child(grip);
        header.child(new UiLabel(
            Component.literal("Widgets").withStyle(UiStyles.heading()),
            colors.textPrimary()));
        header.child(UiFlow.spacer());

        boolean dockedRight = this.dockSide == DockSide.Right;
        var dockBtn = UiKitButton.compactIcon(
            dockedRight ? UiIcons.ARROW_LEFT : UiIcons.ARROW_RIGHT,
            7,
            Component.literal(dockedRight ? "Dock inspector on left" : "Dock inspector on right"),
            () -> {
                this.dockSide = dockedRight ? DockSide.Left : DockSide.Right;
                this.position = null;
                this.rebuild(open, collapsed, editableWidgets, selected, resetArmed);
            });
        this.registerFocus("header.dock", dockBtn);
        header.child(dockBtn);

        var collapseBtn = UiKitButton.compactIcon(
            UiIcons.MINUS, 7, Component.literal("Collapse inspector"), this.callbacks::onCollapse);
        this.registerFocus("header.collapse", collapseBtn);
        header.child(collapseBtn);
        root.child(header);
        root.child(new UiDivider());

        if (selected != null) {
            this.appendPinnedSelectedHeader(root, selected);
            root.child(new UiDivider());
        }

        var body = UiFlow.vertical(UiSizing.fill(100), UiSizing.content())
            .padding(UiInsets.of(0, 8, 0, 10))
            .gap(5);

        this.appendWidgetList(body, editableWidgets, selected == null ? null : selected.getId());

        if (selected != null) {
            body.child(new UiDivider());
            this.appendSelectedDetails(body, selected, resetArmed);
        }

        body.child(new UiDivider());
        this.appendGlobalControls(body);

        this.scroll = new UiScrollView(UiSizing.fill(100), UiSizing.expand(100), body)
            .restoreScrollOffset(this.scrollOffset);
        root.child(this.scroll);

        this.host = new UiHost<>(root, 0, 0, INSPECTOR_WIDTH, 200);
        this.restoreFocus(focus);
    }

    void layout(WidgetCanvas canvas, int topInset, boolean modalInPlace) {
        if (this.host == null) {
            return;
        }
        int width = Math.min(INSPECTOR_WIDTH, canvas.width());
        int right = canvas.x() + canvas.width() - width;
        int bottom = canvas.y() + canvas.height();
        int top = Math.min(bottom - 1, canvas.y() + Math.max(MARGIN, topInset + (modalInPlace ? 32 : 0)));
        int availableHeight = bottom - top;
        int height = Math.min(340, availableHeight - availableHeight / 6);
        int defaultX = this.dockSide == DockSide.Left ? canvas.x() + MARGIN : right - MARGIN;
        int x = this.position == null ? defaultX : this.position.x();
        int y = this.position == null ? top : this.position.y();
        x = Math.clamp(x, canvas.x(), right);
        y = Math.clamp(y, top, bottom - height);

        this.bounds = new WidgetBounds(x, y, width, height);
        this.host.moveAndResize(x, y, width, height);
    }

    void render(
        GuiGraphicsExtractor graphics,
        int mouseX,
        int mouseY,
        float partialTick,
        WidgetCanvas canvas,
        int topInset,
        boolean modalInPlace
    ) {
        if (this.host == null) {
            return;
        }
        this.layout(canvas, topInset, modalInPlace);
        this.host.render(graphics, mouseX, mouseY, partialTick);
    }

    void renderTooltip(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        if (this.host != null && this.bounds.contains(mouseX, mouseY)) {
            this.host.renderTooltip(graphics, mouseX, mouseY);
        }
    }

    boolean mouseClicked(MouseButtonEvent event, boolean doubled) {
        if (this.host != null && this.bounds.contains(event.x(), event.y())) {
            this.host.mouseClicked(event, doubled);
            return true;
        }
        return false;
    }

    boolean mouseDragged(MouseButtonEvent event, double deltaX, double deltaY) {
        if (this.host != null && this.host.isCapturingMouse()) {
            this.host.mouseDragged(event, deltaX, deltaY);
            return true;
        }
        return false;
    }

    boolean mouseReleased(MouseButtonEvent event) {
        if (this.host != null && this.host.isCapturingMouse()) {
            this.host.mouseReleased(event);
            return true;
        }
        return false;
    }

    boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (this.host != null && this.bounds.contains(mouseX, mouseY)) {
            this.host.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
            return true;
        }
        return false;
    }

    boolean keyPressed(KeyEvent event) {
        return this.host != null && this.host.keyPressed(event);
    }

    boolean charTyped(CharacterEvent event) {
        return this.host != null && this.host.charTyped(event);
    }

    private void appendWidgetList(
        UiFlow body,
        List<WidgetDefinition<?, ?, ?>> editableWidgets,
        @Nullable WidgetId selectedId
    ) {
        var colors = UiTokens.colors();
        var listHeader = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
            .verticalAlignment(UiAlign.Vertical.CENTER)
            .gap(4);
        listHeader.child(new UiLabel(Component.literal("In game"), colors.textMuted()));
        listHeader.child(UiFlow.spacer());
        listHeader.child(new UiLabel(Component.literal("Preview"), colors.textMuted()));
        body.child(listHeader);

        var widgetList = UiFlow.vertical(UiSizing.fill(100), UiSizing.content()).gap(2);
        for (var widget : editableWidgets) {
            var row = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
                .verticalAlignment(UiAlign.Vertical.CENTER)
                .gap(4);
            var id = widget.getId();
            boolean visible = this.callbacks.isCanvasVisible(id);
            boolean active = this.stateStore.isActive(widget);
            var statusDot = UiIconView.tinted(
                active ? UiIcons.DOT_FILLED : UiIcons.DOT_OUTLINE,
                7,
                7,
                () -> active ? colors.success() : colors.textDisabled());
            statusDot.tooltip(WidgetTooltips.wrapped(active
                ? "Enabled in game"
                : "Disabled in game (toggle under selected widget)"));
            row.child(statusDot);

            var label = Component.literal(widget.getDisplayName())
                .withStyle(UiStyles.color(visible ? colors.textPrimary() : colors.textMuted()));
            var button = UiKitButton.text(label, _ -> this.callbacks.onSelectWidget(id));
            button.horizontalSizing(UiSizing.expand(100));
            button.leftAligned(true);
            button.selected(id.equals(selectedId));
            this.registerFocus("widget.select." + id, button);
            row.child(button);

            var eyeBtn = UiKitButton.compactIcon(
                visible ? UiIcons.EYE : UiIcons.EYE_OFF, 10,
                Component.literal(visible
                    ? "Preview visible (click to hide on canvas only)"
                    : "Preview hidden (click to show on canvas)"),
                () -> this.callbacks.onToggleCanvasVisibility(id));
            this.registerFocus("widget.vis." + id, eyeBtn);
            row.child(eyeBtn);
            widgetList.child(row);
        }
        body.child(widgetList);
    }

    private void appendPinnedSelectedHeader(UiFlow root, WidgetDefinition<?, ?, ?> selected) {
        var colors = UiTokens.colors();
        var pinned = UiFlow.vertical(UiSizing.fill(100), UiSizing.content())
            .padding(UiInsets.both(4, 3))
            .gap(4);
        pinned.surface(UiKitSurfaces.subtleCard());

        pinned.child(new UiLabel(
            Component.literal(selected.getDisplayName()).withStyle(UiStyles.heading()),
            colors.textPrimary()));

        var enabledToggle = new UiCheckbox(
            Component.literal("Enabled in game"),
            this.stateStore.isActive(selected),
            checked -> {
                this.stateStore.setActive(selected, checked);
                this.callbacks.onStateChanged(true);
            });
        enabledToggle.tooltip(WidgetTooltips.wrapped("Enable or disable this widget on supported live screens."));
        this.registerFocus("selected.enabled", enabledToggle);

        if (selected.isCollapsible()) {
            var stateRow = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content()).gap(6);
            enabledToggle.horizontalSizing(UiSizing.expand(56));
            var collapsedToggle = new UiCheckbox(
                Component.literal("Collapsed"),
                this.stateStore.isCollapsed(selected),
                checked -> {
                    this.stateStore.setCollapsed(selected, checked);
                    this.callbacks.onStateChanged(false);
                });
            collapsedToggle.horizontalSizing(UiSizing.expand(44));
            collapsedToggle.tooltip(WidgetTooltips.wrapped(
                "Collapse this widget into a compact header strip."));
            this.registerFocus("selected.collapsed", collapsedToggle);
            stateRow.child(enabledToggle);
            stateRow.child(collapsedToggle);
            pinned.child(stateRow);
        } else {
            pinned.child(enabledToggle);
        }
        root.child(pinned);
    }

    private void appendSelectedDetails(UiFlow body, WidgetDefinition<?, ?, ?> selected, boolean resetArmed) {
        var colors = UiTokens.colors();
        body.child(new UiLabel(
            Component.literal(selected.getDisplayName() + " options").withStyle(UiStyles.heading()),
            colors.textSecondary()));

        var profileKeys = selected.placementProfileKeys();
        String currentProfile = this.callbacks.currentProfile(selected);
        if (profileKeys.size() > 1) {
            var profileBtn = UiKitButton.text(
                Component.literal("Profile: " + selected.placementProfileLabel(currentProfile)),
                _ -> {
                    int idx = profileKeys.indexOf(currentProfile);
                    String next = profileKeys.get((idx + 1) % profileKeys.size());
                    this.callbacks.onSelectProfile(selected.getId(), next);
                });
            profileBtn.horizontalSizing(UiSizing.fill(100));
            profileBtn.tooltip(WidgetTooltips.wrapped("Switch which screen placement profile is being edited."));
            this.registerFocus("selected.profile", profileBtn);
            body.child(profileBtn);
        }

        boolean customScale = this.stateStore.hasWidgetScaleOverride(selected);
        var overrideToggle = new UiCheckbox(
            Component.literal("Custom scale"),
            customScale,
            checked -> {
                this.stateStore.setWidgetScaleOverride(selected, checked);
                this.callbacks.onStateChanged(true);
            });
        this.registerFocus("selected.customScale", overrideToggle);
        body.child(overrideToggle);

        if (customScale) {
            var scaleSlider = new UiSlider(
                WidgetScaleResolver.MIN_SCALE,
                WidgetScaleResolver.MAX_SCALE,
                0.05,
                this.stateStore.widgetScale(selected),
                value -> Component.literal(String.format(Locale.ROOT, "Scale %.2fx", value)),
                value -> {
                    this.stateStore.setWidgetScale(selected, value);
                    this.callbacks.onStateChanged(false);
                });
            this.registerFocus("selected.scale", scaleSlider);
            body.child(scaleSlider);
        }

        WidgetBackgroundEditor.append(
            body,
            "selected.bg",
            "Custom background",
            this.stateStore.hasBackgroundOverride(selected),
            () -> this.stateStore.backgroundColor(selected),
            enabled -> {
                this.stateStore.setBackgroundOverride(selected, enabled);
                this.callbacks.onStateChanged(true);
            },
            argb -> {
                this.stateStore.setBackgroundColor(selected, argb);
                this.callbacks.onStateChanged(false);
            },
            this::registerFocus);

        var settingsPanel = this.stateStore.isIsolated()
            ? selected.isolatedSettingsPanel()
            : selected.settingsPanel(() -> this.callbacks.onStateChanged(false));
        if (settingsPanel != null) {
            body.child(new UiDivider());
            body.child(new UiLabel(Component.literal("Settings"), colors.textMuted()));
            body.child(settingsPanel);
        }

        var resetRow = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content()).gap(4);
        var resetPos = UiKitButton.text("Reset position", () -> {
            this.stateStore.resetPlacement(selected, currentProfile);
            this.callbacks.onStateChanged(false);
        });
        resetPos.horizontalSizing(UiSizing.expand(50));
        this.registerFocus("selected.resetPos", resetPos);

        var resetAll = UiKitButton.text(
            resetArmed
                ? Component.literal("Confirm reset").withStyle(UiStyles.color(colors.error()))
                : Component.literal("Reset widget"),
            _ -> this.callbacks.onResetAllClicked(selected));
        resetAll.horizontalSizing(UiSizing.expand(50));
        this.registerFocus("selected.resetAll", resetAll);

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
                this.stateStore.setGlobalFineTuneScale(value);
                this.callbacks.onStateChanged(false);
            });
        this.registerFocus("global.scale", globalScale);
        body.child(globalScale);

        var altDrag = new UiCheckbox(
            Component.literal("Alt-drag in Bazaar"),
            this.stateStore.runtimeDragging(),
            checked -> {
                this.stateStore.setRuntimeDragging(checked);
                this.callbacks.onStateChanged(false);
            });
        this.registerFocus("global.altDrag", altDrag);
        body.child(altDrag);

        var launcherScale = new UiSlider(
            WidgetScaleResolver.MIN_SCALE,
            WidgetScaleResolver.MAX_SCALE,
            0.05,
            this.stateStore.managerLauncherScale(),
            value -> Component.literal(String.format(Locale.ROOT, "Launcher scale %.2fx", value)),
            value -> {
                this.stateStore.setManagerLauncherScale(value);
                this.callbacks.onStateChanged(false);
            });
        launcherScale.visible(this.stateStore.managerLauncherVisible());
        this.registerFocus("global.launcherScale", launcherScale);

        var showLauncher = new UiCheckbox(
            Component.literal("Show edit launcher"),
            this.stateStore.managerLauncherVisible(),
            checked -> {
                this.stateStore.setManagerLauncherVisible(checked);
                launcherScale.visible(checked);
                this.callbacks.onStateChanged(false);
            });
        this.registerFocus("global.showLauncher", showLauncher);
        body.child(showLauncher);
        body.child(launcherScale);

        WidgetBackgroundEditor.append(
            body,
            "global.bg",
            "Global background",
            this.stateStore.hasGlobalBackgroundOverride(),
            this.stateStore::globalBackgroundColor,
            enabled -> {
                this.stateStore.setGlobalBackgroundOverride(enabled);
                this.callbacks.onStateChanged(true);
            },
            argb -> {
                this.stateStore.setGlobalBackgroundColor(argb);
                this.callbacks.onStateChanged(false);
            },
            this::registerFocus);
    }

    private void registerFocus(String key, UiNode node) {
        this.focusTargets.put(key, node);
    }

    @Nullable
    UiNode focusTarget(String key) {
        return this.focusTargets.get(key);
    }

    private FocusSnapshot captureFocus() {
        if (this.host == null || this.host.focused() == null) {
            return new FocusSnapshot(null, false);
        }
        var current = this.host.focused();
        for (var entry : this.focusTargets.entrySet()) {
            if (entry.getValue() == current) {
                return new FocusSnapshot(entry.getKey(), this.host.isKeyboardFocusVisible());
            }
        }
        return new FocusSnapshot(null, false);
    }

    private void restoreFocus(FocusSnapshot snapshot) {
        if (this.host == null || snapshot.key() == null) {
            return;
        }
        var restored = this.focusTargets.get(snapshot.key());
        if (restored != null) {
            this.host.focus(restored, snapshot.keyboardVisible());
        }
    }

    private record FocusSnapshot(@Nullable String key, boolean keyboardVisible) {}

    interface Callbacks {
        boolean isCanvasVisible(WidgetId id);

        String currentProfile(WidgetDefinition<?, ?, ?> definition);

        void onCollapse();

        void onSelectWidget(WidgetId id);

        void onToggleCanvasVisibility(WidgetId id);

        void onSelectProfile(WidgetId id, String profile);

        void onResetAllClicked(WidgetDefinition<?, ?, ?> selected);

        void onStateChanged(boolean rebuildInspector);
    }

    record Position(int x, int y) {}

    private void beginHeaderDrag(int button) {
        this.preDragPosition = this.position;
        this.draggingHeader = true;
        this.headerDragButton = button;
    }

    private void endHeaderDrag() {
        this.draggingHeader = false;
        this.headerDragButton = -1;
        this.preDragPosition = null;
    }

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
            this.grabX = event.x() - WidgetInspectorPanel.this.bounds.x();
            this.grabY = event.y() - WidgetInspectorPanel.this.bounds.y();
            WidgetInspectorPanel.this.beginHeaderDrag(event.button());
            return true;
        }

        @Override
        public boolean onMouseDrag(MouseButtonEvent event, double deltaX, double deltaY) {
            if (!WidgetInspectorPanel.this.draggingHeader) {
                return false;
            }
            WidgetInspectorPanel.this.position = new Position(
                (int) Math.round(event.x() - this.grabX),
                (int) Math.round(event.y() - this.grabY));
            return true;
        }

        @Override
        public boolean onMouseUp(MouseButtonEvent event) {
            WidgetInspectorPanel.this.endHeaderDrag();
            return true;
        }
    }
}
