package com.github.lutzluca.btrbz.uipreview;

import com.github.lutzluca.btrbz.BtrBz;
import com.github.lutzluca.btrbz.compat.mc.InputCompat;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.kit.UiAlign;
import com.github.lutzluca.btrbz.core.ui.kit.UiDragGesture;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiInsets;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitButton;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitSurfaces;
import com.github.lutzluca.btrbz.core.ui.kit.UiLabel;
import com.github.lutzluca.btrbz.core.ui.kit.UiScreen;
import com.github.lutzluca.btrbz.core.ui.kit.UiScrollView;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.kit.UiSurface;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.WidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetStateStore;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetsConfig;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetCanvas;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetPlacement;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetPlacementDrag;
import com.github.lutzluca.btrbz.core.widgets.manager.WidgetEditor;
import com.github.lutzluca.btrbz.core.widgets.runtime.WidgetHost;
import com.github.lutzluca.btrbz.core.widgets.runtime.WidgetHostOptions;
import com.github.lutzluca.btrbz.core.widgets.runtime.WidgetRenderResult;
import com.github.lutzluca.btrbz.utils.GameUtils;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/** Interactive dev-only Storybook for browsing widgets, settings panels, editor mode, and screens live. */
public final class UiStorybookScreen extends UiScreen {
    private static final int SIDEBAR_WIDTH = 200;

    private final @Nullable Screen parent;
    private final int originalGuiScale;
    private final UiStoryRegistry.ConfigBackup configBackup;
    private final Map<String, UiKitButton> storyButtons = new LinkedHashMap<>();
    private final UiDragGesture stageDragGesture = new UiDragGesture(2.0);

    private @Nullable String selectedStoryId;
    private boolean openingNativeStory;
    private boolean sessionClosed;
    private @Nullable UiStory.Surface activeNativeSurface;

    private @Nullable UiKitButton scaleButton;
    private @Nullable UiKitButton editModeButton;
    private @Nullable UiFlow stage;
    private @Nullable WidgetStateStore stageState;
    private @Nullable WidgetHost stageHost;
    private @Nullable WidgetEditor stageEditor;
    private @Nullable WidgetHostOptions stageOptions;
    private List<WidgetRenderResult> stageResults = List.of();
    private @Nullable WidgetPlacementDrag stagePlacementDrag;
    private boolean stageCentered;
    private boolean stageCenterSingleWidget;
    private boolean stageShowContainerGuide;
    private boolean stageEditMode;
    private boolean stageMouseCaptured;

    public UiStorybookScreen(@Nullable Screen parent) {
        super(Component.literal("BtrBz UI Storybook"));
        this.parent = parent;
        this.originalGuiScale = currentGuiScale();
        this.configBackup = UiStoryRegistry.applyPreviewConfig(true);
    }

    @Override
    protected void init() {
        this.disposeNativeSurface();
        super.init();
        if (this.scaleButton != null) {
            this.scaleButton.message(Component.literal(scaleLabel()));
        }
        this.stageCentered = false;
    }

    @Override
    protected void build(UiFlow root) {
        this.disposeStageHost();
        this.storyButtons.clear();
        UiStoryRegistry.applyPreviewConfig(false);

        var stories = UiStoryRegistry.all();
        if (this.selectedStoryId == null && !stories.isEmpty()) {
            this.selectedStoryId = stories.getFirst().id();
        }

        root.padding(UiInsets.of(10)).gap(8);
        root.surface(UiSurface.flat(StorySurfaces.BACKDROP));

        root.child(this.buildHeader(stories));

        var body = UiFlow.horizontal(UiSizing.fill(100), UiSizing.expand(100)).gap(8);
        body.child(this.buildSidebar(stories));

        this.stage = UiFlow.vertical(UiSizing.expand(100), UiSizing.fill(100))
            .alignment(UiAlign.Horizontal.CENTER, UiAlign.Vertical.CENTER)
            .padding(UiInsets.of(12))
            .gap(8);
        this.stage.surface(UiKitSurfaces.defaultPanel());
        this.populateStage(stories);
        body.child(this.stage);

        root.child(body);
    }

    private UiFlow buildHeader(List<UiStory> stories) {
        var header = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
            .verticalAlignment(UiAlign.Vertical.CENTER)
            .padding(UiInsets.both(10, 6))
            .gap(6);
        header.surface(UiKitSurfaces.defaultPanel());

        header.child(new UiLabel(
            Component.literal("BtrBz UI Storybook").withStyle(UiStyles.heading()),
            UiTokens.colors().textPrimary()));
        header.child(UiFlow.spacer());

        this.editModeButton = UiKitButton.subtle("Edit Mode", () -> {
            this.stageEditMode = !this.stageEditMode;
            this.updateEditModeButton();
            this.selectStoryInPlace(stories);
        });
        this.updateEditModeButton();
        header.child(this.editModeButton);

        this.scaleButton = UiKitButton.subtle(scaleLabel(), () -> {
            int current = currentGuiScale();
            int nextScale = current >= 3 ? 0 : current + 1;
            var client = Minecraft.getInstance();
            client.options.guiScale().set(nextScale);
            client.resizeGui();
            if (this.scaleButton != null) {
                this.scaleButton.message(Component.literal(scaleLabel()));
            }
        });
        header.child(this.scaleButton);

        header.child(UiKitButton.subtle("Reload", () -> this.selectStoryInPlace(stories)));

        if (this.parent != null) {
            header.child(UiKitButton.subtle("Close", this::onClose));
        }
        return header;
    }

    private void updateEditModeButton() {
        if (this.editModeButton != null) {
            this.editModeButton.selected(this.stageEditMode);
        }
    }

    private UiScrollView buildSidebar(List<UiStory> stories) {
        var list = UiFlow.vertical(UiSizing.fill(100), UiSizing.content())
            .padding(UiInsets.of(6))
            .gap(3);

        UiStory.Category lastCategory = null;
        for (var story : stories) {
            if (story.category() != lastCategory) {
                lastCategory = story.category();
                var heading = new UiLabel(
                    Component.literal(lastCategory.label()).withStyle(UiStyles.heading()),
                    UiTokens.colors().accent());
                heading.margins(UiInsets.of(list.children().isEmpty() ? 2 : 8, 2, 2, 2));
                list.child(heading);
            }
            var button = UiKitButton.text(story.title(), () -> {
                this.selectedStoryId = story.id();
                this.updateSelectedButtons();
                if (story.category() == UiStory.Category.Screens) {
                    this.openNativeStory(story);
                } else {
                    this.selectStoryInPlace(stories);
                }
            });
            button.selected(story.id().equals(this.selectedStoryId));
            button.horizontalSizing(UiSizing.fill(100));
            this.storyButtons.put(story.id(), button);
            list.child(button);
        }

        var sidebar = new UiScrollView(UiSizing.fixed(SIDEBAR_WIDTH), UiSizing.fill(100), list);
        sidebar.surface(UiKitSurfaces.defaultPanel());
        return sidebar;
    }

    private void updateSelectedButtons() {
        for (var entry : this.storyButtons.entrySet()) {
            entry.getValue().selected(entry.getKey().equals(this.selectedStoryId));
        }
    }

    private void selectStoryInPlace(List<UiStory> stories) {
        if (this.stage == null) {
            return;
        }
        this.disposeStageHost();
        this.stage.clearChildren();
        this.populateStage(stories);
    }

    private void populateStage(List<UiStory> stories) {
        var selected = stories.stream()
            .filter(story -> story.id().equals(this.selectedStoryId))
            .findFirst()
            .orElse(null);
        if (selected == null || this.stage == null) {
            return;
        }

        switch (selected.category()) {
            case Widgets -> {
                boolean startCollapsed = selected.id().startsWith("widget-collapsed/");
                String slug = startCollapsed
                    ? selected.id().substring("widget-collapsed/".length())
                    : selected.id().substring("widget/".length());
                var widget = findWidget(slug);
                if (widget != null) {
                    this.stageState = WidgetStateStore.isolated(new WidgetsConfig());
                    this.stageState.setCollapsed(widget, startCollapsed);
                    this.stageHost = WidgetHost.preview(
                        List.of(widget), this.stageState, UiStoryRegistry.previewRuntime());
                    this.stageOptions = new WidgetHostOptions(
                        null, false, true, Set.of(widget.getId()), Map.of());
                    this.stageCentered = false;
                    this.stageCenterSingleWidget = true;
                    this.stageShowContainerGuide = false;
                    if (this.stageEditMode) {
                        this.stageEditor = new WidgetEditor(
                            BtrBz.widgetRuntime().registry(), this.stageState, false, () -> {});
                        this.stageEditor.open(List.of(widget), Map.of(), widget.getId());
                    }
                }
            }
            case Scenes -> {
                var scene = UiStoryRegistry.resolveScene(selected.id());
                if (scene != null && !scene.widgets().isEmpty()) {
                    this.stageState = WidgetStateStore.isolated(new WidgetsConfig());
                    this.stageHost = WidgetHost.preview(
                        scene.widgets(), this.stageState, UiStoryRegistry.previewRuntime());
                    var ids = scene.widgets().stream().map(WidgetDefinition::getId).collect(Collectors.toSet());
                    this.stageOptions = new WidgetHostOptions(null, false, true, ids, scene.profileOverrides());
                    this.stageCentered = true;
                    this.stageCenterSingleWidget = false;
                    this.stageShowContainerGuide = scene.showContainerGuide();
                    if (this.stageEditMode) {
                        this.stageEditor = new WidgetEditor(
                            BtrBz.widgetRuntime().registry(), this.stageState, false, () -> {});
                        this.stageEditor.open(scene.widgets(), scene.profileOverrides(), null);
                    }
                }
            }
            case Settings -> {
                var widget = findWidget(selected.id().substring("settings/".length()));
                if (widget != null) {
                    int stageWidth = this.stage.width() > 0
                        ? this.stage.width()
                        : Math.max(120, this.width - SIDEBAR_WIDTH - 34);
                    int scrollerWidth = Math.min(348, Math.max(110, stageWidth - 24));
                    var card = UiFlow.vertical(UiSizing.fill(100), UiSizing.content())
                        .padding(UiInsets.of(12))
                        .gap(8);
                    card.surface(UiKitSurfaces.raisedCard());
                    card.child(new UiLabel(
                        Component.literal(widget.getDisplayName()).withStyle(UiStyles.heading()),
                        UiTokens.colors().textPrimary()));
                    var panel = widget.isolatedSettingsPanel();
                    card.child(panel == null
                        ? new UiLabel(Component.literal("No content settings"), UiTokens.colors().textSecondary())
                        : panel);
                    this.stage.child(new UiScrollView(UiSizing.fixed(scrollerWidth), UiSizing.fill(90), card));
                }
            }
            case Screens -> {
                this.stage.child(new UiLabel(
                    Component.literal(selected.title()).withStyle(UiStyles.heading()),
                    UiTokens.colors().textPrimary()));
                this.stage.child(new UiLabel(
                    Component.literal("Full screen preview. Press Esc inside it to return here."),
                    UiTokens.colors().textSecondary()));
                this.stage.child(UiKitButton.primary("Open " + selected.title(), () -> this.openNativeStory(selected)));
            }
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        if (this.stageHost == null || this.stageOptions == null || this.stage == null || this.stageState == null) {
            return;
        }
        int stageWidth = this.stage.width();
        int stageHeight = this.stage.height();
        if (stageWidth <= 0 || stageHeight <= 0) {
            return;
        }
        if (this.stageShowContainerGuide) {
            StorySurfaces.drawContainerGuide(graphics, this.stage.x(), this.stage.y(), stageWidth, stageHeight);
        }
        var stageCanvas = new WidgetCanvas(this.stage.x(), this.stage.y(), stageWidth, stageHeight);
        int stageMouseX = this.isOverStage(mouseX, mouseY) ? mouseX : -1000;
        int stageMouseY = this.isOverStage(mouseX, mouseY) ? mouseY : -1000;
        var options = this.stageEditor != null ? this.stageEditor.hostOptions() : this.stageOptions;
        this.stageResults = this.stageHost.render(
            graphics, stageMouseX, stageMouseY, partialTick, stageCanvas, options, this);
        if (this.stageCenterSingleWidget && !this.stageCentered && this.stageResults.size() == 1) {
            var result = this.stageResults.getFirst();
            this.stageState.setPlacement(
                result.definition(),
                result.placementProfile(),
                WidgetPlacement.fromAbsolute(
                    (stageWidth - result.bounds().width()) / 2,
                    (stageHeight - result.bounds().height()) / 2,
                    stageWidth, stageHeight,
                    result.bounds().width(), result.bounds().height()));
            this.stageCentered = true;
        }
        if (this.stageEditor != null) {
            this.stageEditor.renderOverlay(graphics, mouseX, mouseY, partialTick, stageCanvas, this.stageResults, 8);
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
        if (this.stageEditor != null && this.isOverStage(click.x(), click.y())
            && this.stageEditor.mouseClicked(click, doubled)) {
            this.stageMouseCaptured = true;
            return true;
        }
        if (this.stageHost != null && this.isOverStage(click.x(), click.y())) {
            if (InputCompat.isPrimaryClick(click) && click.hasAltDown()
                && this.stage != null
                && this.stageState != null) {
                var hit = this.stageHitAt(click.x(), click.y());
                if (hit != null) {
                    var canvas = new WidgetCanvas(
                        this.stage.x(), this.stage.y(), this.stage.width(), this.stage.height());
                    this.stageDragGesture.begin(click.x(), click.y());
                    this.stagePlacementDrag = WidgetPlacementDrag.begin(
                        hit, canvas, click.x(), click.y(), click.button());
                    this.stageMouseCaptured = true;
                    return true;
                }
            }
            if (this.stageHost.mouseClicked(click, doubled)) {
                this.stageMouseCaptured = true;
                return true;
            }
            if (InputCompat.isPrimaryClick(click) && this.stage != null && this.stageState != null) {
                var hit = this.stageHitAt(click.x(), click.y());
                if (hit != null) {
                    var canvas = new WidgetCanvas(
                        this.stage.x(), this.stage.y(), this.stage.width(), this.stage.height());
                    this.stageDragGesture.begin(click.x(), click.y());
                    this.stagePlacementDrag = WidgetPlacementDrag.begin(
                        hit, canvas, click.x(), click.y(), click.button());
                    this.stageMouseCaptured = true;
                    return true;
                }
            }
        }
        return super.mouseClicked(click, doubled);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent click) {
        if (this.stagePlacementDrag != null && this.stagePlacementDrag.button() == click.button()) {
            boolean moved = this.stageDragGesture.end();
            if (this.stageState != null) {
                if (moved) {
                    this.stagePlacementDrag.commit(this.stageState, click.x(), click.y());
                } else {
                    this.stagePlacementDrag.cancel(this.stageState);
                }
            }
            this.stagePlacementDrag = null;
            this.stageMouseCaptured = false;
            return true;
        }
        if (this.stageMouseCaptured) {
            this.stageMouseCaptured = false;
            if (this.stageEditor != null && this.stageEditor.mouseReleased(click)) {
                return true;
            }
            if (this.stageHost != null && this.stageHost.mouseReleased(click)) {
                return true;
            }
        }
        return super.mouseReleased(click);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent click, double deltaX, double deltaY) {
        if (this.stagePlacementDrag != null && this.stagePlacementDrag.button() == click.button()) {
            if (this.stageDragGesture.update(click.x(), click.y()) && this.stageState != null) {
                this.stagePlacementDrag.preview(this.stageState, click.x(), click.y());
            }
            return true;
        }
        if (this.stageMouseCaptured) {
            if (this.stageEditor != null && this.stageEditor.mouseDragged(click, deltaX, deltaY)) {
                return true;
            }
            if (this.stageHost != null && this.stageHost.mouseDragged(click, deltaX, deltaY)) {
                return true;
            }
        }
        return super.mouseDragged(click, deltaX, deltaY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (this.stageEditor != null && this.isOverStage(mouseX, mouseY)
            && this.stageEditor.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount)) {
            return true;
        }
        if (this.stageHost != null && this.isOverStage(mouseX, mouseY)
            && this.stageHost.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount)) {
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (this.stageEditor != null && !InputCompat.isEscapeKey(event) && this.stageEditor.keyPressed(event)) {
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (this.stageEditor != null && this.stageEditor.charTyped(event)) {
            return true;
        }
        return super.charTyped(event);
    }

    private @Nullable WidgetRenderResult stageHitAt(double x, double y) {
        for (int index = this.stageResults.size() - 1; index >= 0; index--) {
            var result = this.stageResults.get(index);
            if (result.bounds().contains(x, y)) {
                return result;
            }
        }
        return null;
    }

    private boolean isOverStage(double mouseX, double mouseY) {
        return this.stage != null
            && mouseX >= this.stage.x()
            && mouseX <= this.stage.x() + this.stage.width()
            && mouseY >= this.stage.y()
            && mouseY <= this.stage.y() + this.stage.height();
    }

    private void openNativeStory(UiStory story) {
        this.disposeNativeSurface();
        this.openingNativeStory = true;
        try {
            var surface = story.factory().apply(this);
            this.activeNativeSurface = surface;
            var target = surface.screen();
            GameUtils.setScreen(target);
            ScreenEvents.afterTick(target).register(_ -> surface.afterTick());
        } finally {
            this.openingNativeStory = false;
        }
    }

    private void disposeStageHost() {
        this.stageMouseCaptured = false;
        this.stagePlacementDrag = null;
        this.stageDragGesture.cancel();
        this.stageResults = List.of();
        if (this.stageEditor != null) {
            this.stageEditor.close();
            this.stageEditor = null;
        }
        if (this.stageHost != null) {
            this.stageHost.dispose();
            this.stageHost = null;
        }
        this.stageState = null;
        this.stageOptions = null;
    }

    private void disposeNativeSurface() {
        if (this.activeNativeSurface != null) {
            this.activeNativeSurface.close();
            this.activeNativeSurface = null;
        }
    }

    private void endSession() {
        if (this.sessionClosed) {
            return;
        }
        this.sessionClosed = true;
        this.disposeNativeSurface();
        var client = Minecraft.getInstance();
        if (client.options.guiScale().get() != this.originalGuiScale) {
            client.options.guiScale().set(this.originalGuiScale);
            client.resizeGui();
        }
        UiStoryRegistry.restoreConfig(this.configBackup);
    }

    @Override
    public void onClose() {
        this.endSession();
        if (this.parent != null) {
            GameUtils.setScreen(this.parent);
        } else {
            GameUtils.setScreen(new TitleScreen());
        }
    }

    @Override
    public void removed() {
        this.disposeStageHost();
        if (!this.openingNativeStory) {
            this.endSession();
        }
        super.removed();
    }

    private static @Nullable WidgetDefinition<?, ?, ?> findWidget(String path) {
        for (var widget : BtrBz.widgetRuntime().registry().all()) {
            if (widget.getId().identifier().getPath().equals(path)) {
                return widget;
            }
        }
        return null;
    }

    private static int currentGuiScale() {
        return Minecraft.getInstance().options.guiScale().get();
    }

    private static String scaleLabel() {
        int scale = currentGuiScale();
        return "GUI Scale: " + (scale == 0 ? "Auto" : scale + "x");
    }
}
