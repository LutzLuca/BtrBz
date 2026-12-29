package com.github.lutzluca.btrbz.core.widgets.manager;

import com.github.lutzluca.btrbz.compat.mc.TextCompat;
import com.github.lutzluca.btrbz.core.runtime.FeatureRuntime;
import com.github.lutzluca.btrbz.core.ui.kit.UiAlign;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiHost;
import com.github.lutzluca.btrbz.core.ui.kit.UiInsets;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitButton;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitSegmentedControl;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitSegmentedControl.Segment;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitSurfaces;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.WidgetId;
import com.github.lutzluca.btrbz.core.widgets.WidgetRegistry;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetStateStore;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetBounds;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetCanvas;
import com.github.lutzluca.btrbz.core.widgets.runtime.WidgetHost;
import com.github.lutzluca.btrbz.utils.GameUtils;
import java.util.List;
import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/** Standalone widget management shell with deterministic scenarios sharing {@link WidgetEditor}. */
public final class WidgetManagementScreen extends Screen {
    private static final int TOP_BAR_HEIGHT = 28;

    private final List<WidgetScenarios.Resolved> scenarios;
    private final @Nullable Screen parent;
    private final WidgetRegistry registry;
    private final WidgetStateStore stateStore;
    private final FeatureRuntime runtime;
    private final WidgetHost previewHost;
    private final WidgetEditor editor;

    private WidgetScenarios.Resolved activeScenario;
    private @Nullable UiHost<UiFlow> topBarHost;
    private @Nullable UiKitButton reiGuideToggle;
    private boolean showReiGuide;
    private final TextCompat.RetainedRow guideText = new TextCompat.RetainedRow();

    public WidgetManagementScreen(
        @Nullable Screen parent,
        WidgetRegistry registry,
        WidgetStateStore stateStore,
        FeatureRuntime runtime
    ) {
        this(parent, registry, stateStore, runtime, null);
    }

    public WidgetManagementScreen(
        @Nullable Screen parent,
        WidgetRegistry registry,
        WidgetStateStore stateStore,
        FeatureRuntime runtime,
        @Nullable WidgetId initialWidget
    ) {
        super(Component.literal("BtrBz Widgets"));
        this.parent = parent;
        this.registry = Objects.requireNonNull(registry, "registry");
        this.stateStore = Objects.requireNonNull(stateStore, "stateStore");
        this.runtime = Objects.requireNonNull(runtime, "runtime");
        var definitions = registry.all();
        this.scenarios = WidgetScenarios.managerScenarios(definitions);
        this.previewHost = WidgetHost.preview(definitions, stateStore, runtime);
        this.editor = new WidgetEditor(registry, stateStore, false, this::closeScreen);
        this.activeScenario = WidgetScenarios.resolveInitial(this.scenarios, initialWidget);
        this.applyScenario(this.activeScenario, initialWidget);
    }

    public WidgetManagementScreen recreateForWidget(@Nullable WidgetId focusWidget) {
        return new WidgetManagementScreen(this.parent, this.registry, this.stateStore, this.runtime, focusWidget);
    }

    public void disposePreview() {
        this.previewHost.dispose();
    }

    @Override
    protected void init() {
        this.rebuildTopBar();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, this.width, this.height, UiTokens.colors().scrim());

        var canvas = new WidgetCanvas(0, 0, this.width, this.height);
        WidgetBounds containerBounds = this.activeScenario.containerGuide() ? containerGuideBounds(canvas) : null;
        this.editor.setContainerGuideBounds(containerBounds);

        this.guideText.begin();
        if (containerBounds != null) {
            this.drawContainerGuide(graphics, containerBounds);
        }
        if (this.showReiGuide) {
            this.drawReiSafeZone(graphics, canvas);
        }

        var results = this.previewHost.render(
            graphics, mouseX, mouseY, partialTick, canvas, this.editor.hostOptions(), this);

        if (this.activeScenario.startHidden() && results.isEmpty()) {
            this.drawAllScenarioHint(graphics, canvas);
        }

        this.editor.renderOverlay(graphics, mouseX, mouseY, partialTick, canvas, results, TOP_BAR_HEIGHT + 6);

        if (this.topBarHost != null) {
            this.topBarHost.moveAndResize(8, 6, Math.max(120, this.width - 16), TOP_BAR_HEIGHT - 4);
            this.topBarHost.render(graphics, mouseX, mouseY, partialTick);
            this.topBarHost.renderTooltip(graphics, mouseX, mouseY);
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubled) {
        if (!this.editor.isDragging() && this.topBarHost != null) {
            if (this.topBarHost.root().isInBoundingBox(event.x(), event.y())) {
                this.editor.clearFocus();
                this.topBarHost.mouseClicked(event, doubled);
                return true;
            }
            this.topBarHost.focus(null);
        }
        return this.editor.mouseClicked(event, doubled) || super.mouseClicked(event, doubled);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double deltaX, double deltaY) {
        if (this.topBarHost != null && this.topBarHost.isCapturingMouse()) {
            return this.topBarHost.mouseDragged(event, deltaX, deltaY);
        }
        return this.editor.mouseDragged(event, deltaX, deltaY) || super.mouseDragged(event, deltaX, deltaY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (this.topBarHost != null && this.topBarHost.isCapturingMouse()) {
            return this.topBarHost.mouseReleased(event);
        }
        return this.editor.mouseReleased(event) || super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        return this.editor.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount)
            || super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        return this.editor.keyPressed(event, this.topBarHost) || super.keyPressed(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        return this.editor.charTyped(event) || super.charTyped(event);
    }

    @Override
    public void onClose() {
        this.editor.close();
    }

    @Override
    public void removed() {
        this.editor.dispose();
        this.previewHost.dispose();
        if (this.topBarHost != null) {
            this.topBarHost.dispose();
            this.topBarHost = null;
        }
    }

    private void closeScreen() {
        if (GameUtils.screen() == this) {
            GameUtils.setScreen(this.parent);
        }
    }

    private void rebuildTopBar() {
        if (this.topBarHost != null) {
            this.topBarHost.dispose();
        }
        var bar = UiFlow.horizontal(UiSizing.fill(100), UiSizing.fill(100))
            .padding(UiInsets.both(6, 2))
            .gap(6)
            .verticalAlignment(UiAlign.Vertical.CENTER);
        bar.surface(UiKitSurfaces.defaultPanel());

        var segments = this.scenarios.stream()
            .map(scenario -> Segment.of(scenario.id(), scenario.label()))
            .toList();
        bar.child(UiKitSegmentedControl.tabs(segments, this.activeScenario.id(), id -> {
            for (var scenario : this.scenarios) {
                if (scenario.id().equals(id)) {
                    this.activeScenario = scenario;
                    this.applyScenario(scenario, null);
                    break;
                }
            }
        }).showBaseline(false).horizontalSizing(UiSizing.expand()));
        this.reiGuideToggle = UiKitButton.toggle("REI guide", this.showReiGuide, () -> {
            this.showReiGuide = !this.showReiGuide;
            if (this.reiGuideToggle != null) {
                this.reiGuideToggle.selected(this.showReiGuide);
            }
        });
        this.reiGuideToggle.verticalSizing(UiSizing.fixed(18));
        this.reiGuideToggle.tooltip(Component.literal(
            "Show a right-side REI / Skyblocker sidebar reference zone while placing widgets"));
        bar.child(this.reiGuideToggle);

        var doneButton = UiKitButton.primary("Done", this::onClose);
        doneButton.verticalSizing(UiSizing.fixed(18));
        doneButton.tooltip(Component.literal("Finish editing and save changes (Esc)"));
        bar.child(doneButton);

        this.topBarHost = new UiHost<>(bar, 8, 4, Math.max(120, this.width - 16), TOP_BAR_HEIGHT - 4);
    }

    private void applyScenario(WidgetScenarios.Resolved scenario, @Nullable WidgetId initialSelection) {
        this.editor.open(scenario.widgets(), scenario.profiles(), initialSelection, scenario.initiallyVisible());
    }

    private static @Nullable WidgetBounds containerGuideBounds(WidgetCanvas canvas) {
        int boxW = Math.min(176, Math.max(0, canvas.width() - 24));
        int boxH = Math.min(222, Math.max(0, canvas.height() - 24));
        if (boxW < 80 || boxH < 80) {
            return null;
        }
        int left = canvas.x() + (canvas.width() - boxW) / 2;
        int top = canvas.y() + (canvas.height() - boxH) / 2;
        return new WidgetBounds(left, top, boxW, boxH);
    }

    private void drawContainerGuide(GuiGraphicsExtractor graphics, WidgetBounds box) {
        var colors = UiTokens.colors();
        int fill = (colors.surface() & 0x00FFFFFF) | 0x48000000;
        int border = (colors.border() & 0x00FFFFFF) | 0x90000000;
        graphics.fill(box.x(), box.y(), box.x() + box.width(), box.y() + box.height(), fill);
        graphics.outline(box.x(), box.y(), box.width(), box.height(), border);

        var font = Minecraft.getInstance().font;
        var label = Component.literal("Bazaar Menu").getVisualOrderText();
        int labelX = box.x() + (box.width() - font.width(label)) / 2;
        this.guideText.draw(graphics, font, label, labelX, box.y() + 6, colors.textMuted(), false);
    }

    private void drawReiSafeZone(GuiGraphicsExtractor graphics, WidgetCanvas canvas) {
        int zoneW = Math.max(96, (int) Math.round(canvas.width() * 0.28));
        int left = canvas.x() + canvas.width() - zoneW;
        int top = canvas.y() + TOP_BAR_HEIGHT + 6;
        int height = Math.max(0, canvas.height() - TOP_BAR_HEIGHT - 12);
        if (height < 40) {
            return;
        }
        var colors = UiTokens.colors();
        int fill = UiTokens.withAlpha(colors.warning(), 0.08);
        int border = UiTokens.withAlpha(colors.warning(), 0.35);
        graphics.fill(left, top, left + zoneW, top + height, fill);
        graphics.outline(left, top, zoneW, height, border);

        var font = Minecraft.getInstance().font;
        var label = Component.literal("REI / Sidebar").getVisualOrderText();
        int labelX = left + (zoneW - font.width(label)) / 2;
        this.guideText.draw(graphics, font, label, labelX, top + 6, UiTokens.withAlpha(colors.warning(), 0.75), false);
    }

    private void drawAllScenarioHint(GuiGraphicsExtractor graphics, WidgetCanvas canvas) {
        var colors = UiTokens.colors();
        var font = Minecraft.getInstance().font;
        var title = Component.literal("No widgets visible in preview").getVisualOrderText();
        var detail = Component.literal("Click the eye icon in the inspector to preview any combination together")
            .getVisualOrderText();
        int cardW = Math.min(canvas.width() - 32, Math.max(font.width(title), font.width(detail)) + 24);
        int cardH = 44;
        int x = canvas.x() + (canvas.width() - cardW) / 2;
        int y = canvas.y() + (canvas.height() - cardH) / 2;
        UiKitSurfaces.drawBorderedRoundedRect(
            graphics, x, y, cardW, cardH, colors.panelBackground(), colors.borderSubtle(),
            UiTokens.density().panelRadius());
        this.guideText.draw(
            graphics, font, title, x + (cardW - font.width(title)) / 2, y + 10, colors.textPrimary(), false);
        this.guideText.draw(
            graphics, font, detail, x + (cardW - font.width(detail)) / 2, y + 24, colors.textMuted(), false);
    }
}
