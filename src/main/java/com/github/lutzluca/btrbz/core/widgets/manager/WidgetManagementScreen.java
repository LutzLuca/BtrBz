package com.github.lutzluca.btrbz.core.widgets.manager;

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
import com.github.lutzluca.btrbz.core.widgets.WidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.WidgetId;
import com.github.lutzluca.btrbz.core.widgets.WidgetRegistry;
import com.github.lutzluca.btrbz.core.widgets.alerts.AlertsWidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.bookmarks.BookmarksWidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetStateStore;
import com.github.lutzluca.btrbz.core.widgets.dailylimit.DailyLimitWidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.hud.BazaarOrdersWidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetCanvas;
import com.github.lutzluca.btrbz.core.widgets.orderbook.OrderBookPriceWidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.ordervalue.OrderValueWidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.presets.OrderPresetsWidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.productcontext.ProductContextWidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.runtime.WidgetHost;
import com.github.lutzluca.btrbz.core.widgets.trackedorders.TrackedOrdersWidgetDefinition;
import com.github.lutzluca.btrbz.utils.GameUtils;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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

    private static final List<Scenario> SPECIFIC_SCENARIOS = List.of(
        new Scenario("main", "Main", List.of(TrackedOrdersWidgetDefinition.ID, BookmarksWidgetDefinition.ID,
            DailyLimitWidgetDefinition.ID, AlertsWidgetDefinition.ID), Map.of(), true),
        new Scenario("item", "Item", List.of(TrackedOrdersWidgetDefinition.ID, BookmarksWidgetDefinition.ID,
            ProductContextWidgetDefinition.ID, AlertsWidgetDefinition.ID), Map.of(), true),
        new Scenario("orders", "Orders", List.of(OrderValueWidgetDefinition.ID, BookmarksWidgetDefinition.ID,
            AlertsWidgetDefinition.ID), Map.of(), true),
        new Scenario("sign_qty", "Qty Sign", List.of(OrderPresetsWidgetDefinition.ID),
            Map.of(OrderPresetsWidgetDefinition.ID, "sign"), false),
        new Scenario("sign_price", "Price Sign",
            List.of(OrderBookPriceWidgetDefinition.ID, OrderPresetsWidgetDefinition.ID),
            Map.of(OrderPresetsWidgetDefinition.ID, "sign"), false),
        new Scenario("hud", "HUD", List.of(BazaarOrdersWidgetDefinition.ID), Map.of(), false));

    private final List<Scenario> scenarios;
    private final @Nullable Screen parent;
    private final WidgetRegistry registry;
    private final WidgetHost previewHost;
    private final WidgetEditor editor;

    private Scenario activeScenario;
    private @Nullable UiHost<UiFlow> topBarHost;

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
        var definitions = this.registry.all();
        this.scenarios = scenarios(definitions.stream().map(WidgetDefinition::getId).toList());
        this.previewHost = WidgetHost.preview(definitions, stateStore, runtime);
        this.editor = new WidgetEditor(registry, stateStore, false, this::closeScreen);
        this.activeScenario = resolveInitialScenario(initialWidget);
        this.applyScenario(this.activeScenario, initialWidget);
    }

    public void invalidateMarketPreview() {
        this.previewHost.discardCapturedPreviews();
    }

    @Override
    protected void init() {
        this.rebuildTopBar();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, this.width, this.height, UiTokens.colors().scrim());

        var canvas = new WidgetCanvas(0, 0, this.width, this.height);
        if (this.activeScenario.containerGuide()) {
            drawContainerGuide(graphics, canvas);
        }

        var results = this.previewHost.render(
            graphics, mouseX, mouseY, partialTick, canvas, this.editor.hostOptions(), this);

        this.editor.renderOverlay(graphics, mouseX, mouseY, partialTick, canvas, results, TOP_BAR_HEIGHT + 6);

        if (this.topBarHost != null) {
            this.topBarHost.moveAndResize(8, 6, Math.max(120, this.width - 16), TOP_BAR_HEIGHT - 4);
            this.topBarHost.render(graphics, mouseX, mouseY, partialTick);
            this.topBarHost.renderTooltip(graphics, mouseX, mouseY);
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubled) {
        if (this.topBarHost != null) {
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
        }).horizontalSizing(UiSizing.expand()));
        var doneButton = UiKitButton.primary("Done", this::onClose);
        doneButton.verticalSizing(UiSizing.fixed(18));
        bar.child(doneButton);

        this.topBarHost = new UiHost<>(bar, 8, 4, Math.max(120, this.width - 16), TOP_BAR_HEIGHT - 4);
    }

    private void applyScenario(Scenario scenario, @Nullable WidgetId initialSelection) {
        var widgets = new ArrayList<WidgetDefinition<?, ?, ?>>();
        for (var id : scenario.widgetIds()) {
            this.registry.find(id).ifPresent(widgets::add);
        }
        this.editor.open(widgets, scenario.profiles(), initialSelection, scenario.initiallyVisible());
    }

    static List<Scenario> scenarios(List<WidgetId> registeredIds) {
        var scenarios = new ArrayList<>(SPECIFIC_SCENARIOS);
        scenarios.add(new Scenario("all", "All", List.copyOf(registeredIds), Map.of(), false, true));
        return List.copyOf(scenarios);
    }

    static Scenario resolveInitialScenario(@Nullable WidgetId initialWidget) {
        if (initialWidget != null) {
            for (var scenario : SPECIFIC_SCENARIOS) {
                if (scenario.widgetIds().contains(initialWidget)) {
                    return scenario;
                }
            }
        }
        return SPECIFIC_SCENARIOS.getFirst();
    }

    private static void drawContainerGuide(GuiGraphicsExtractor graphics, WidgetCanvas canvas) {
        int boxW = Math.min(176, Math.max(0, canvas.width() - 24));
        int boxH = Math.min(222, Math.max(0, canvas.height() - 24));
        if (boxW < 80 || boxH < 80) {
            return;
        }
        int left = canvas.x() + (canvas.width() - boxW) / 2;
        int top = canvas.y() + (canvas.height() - boxH) / 2;
        int fill = (UiTokens.colors().surface() & 0x00FFFFFF) | 0x48000000;
        int border = (UiTokens.colors().border() & 0x00FFFFFF) | 0x80000000;
        graphics.fill(left, top, left + boxW, top + boxH, fill);
        graphics.outline(left, top, boxW, boxH, border);
    }

    record Scenario(
        String id,
        String label,
        List<WidgetId> widgetIds,
        Map<WidgetId, String> profiles,
        boolean containerGuide,
        boolean startHidden
    ) {
        List<WidgetId> initiallyVisible() {
            return this.startHidden ? List.of() : this.widgetIds;
        }

        private Scenario(
            String id,
            String label,
            List<WidgetId> widgetIds,
            Map<WidgetId, String> profiles,
            boolean containerGuide
        ) {
            this(id, label, widgetIds, profiles, containerGuide, false);
        }
    }
}
