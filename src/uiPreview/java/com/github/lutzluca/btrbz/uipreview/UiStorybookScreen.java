package com.github.lutzluca.btrbz.uipreview;

import com.github.lutzluca.btrbz.BtrBz;
import com.github.lutzluca.btrbz.core.appearance.ThemePreset;
import com.github.lutzluca.btrbz.core.config.ConfigStore;
import com.github.lutzluca.btrbz.core.ui.UiButton;
import com.github.lutzluca.btrbz.core.ui.UiComponents;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.UiSurfaces;
import com.github.lutzluca.btrbz.core.widgets.WidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetStateStore;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetsConfig;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetCanvas;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetPlacement;
import com.github.lutzluca.btrbz.core.widgets.runtime.WidgetHost;
import com.github.lutzluca.btrbz.core.widgets.runtime.WidgetHostOptions;
import com.github.lutzluca.btrbz.utils.GameUtils;
import io.wispforest.owo.ui.base.BaseOwoScreen;
import io.wispforest.owo.ui.component.LabelComponent;
import io.wispforest.owo.ui.container.FlowLayout;
import io.wispforest.owo.ui.container.ScrollContainer;
import io.wispforest.owo.ui.container.UIContainers;
import io.wispforest.owo.ui.core.Color;
import io.wispforest.owo.ui.core.HorizontalAlignment;
import io.wispforest.owo.ui.core.Insets;
import io.wispforest.owo.ui.core.OwoUIAdapter;
import io.wispforest.owo.ui.core.Sizing;
import io.wispforest.owo.ui.core.Surface;
import io.wispforest.owo.ui.core.VerticalAlignment;
import java.util.ArrayList;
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
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** Interactive dev-only Storybook for browsing widgets, settings panels, and screens live. */
public final class UiStorybookScreen extends BaseOwoScreen<FlowLayout> {
    private static final int SIDEBAR_WIDTH = 200;

    private final @Nullable Screen parent;
    private final int originalGuiScale;
    private final UiStoryRegistry.ConfigBackup configBackup;
    private final Map<String, UiButton> storyButtons = new LinkedHashMap<>();
    private final List<LabelComponent> categoryHeadings = new ArrayList<>();

    private ThemePreset theme = ThemePreset.BtrBzDark;
    private @Nullable String selectedStoryId;
    private boolean openingNativeStory;
    private boolean sessionClosed;
    private @Nullable UiStory.Surface activeNativeSurface;

    private @Nullable LabelComponent titleLabel;
    private @Nullable UiButton themeButton;
    private @Nullable UiButton scaleButton;
    private @Nullable FlowLayout stage;
    private @Nullable WidgetStateStore stageState;
    private @Nullable WidgetHost stageHost;
    private @Nullable WidgetHostOptions stageOptions;
    private boolean stageCentered;
    private boolean stageCenterSingleWidget;
    private boolean stageShowContainerGuide;
    private boolean stageMouseCaptured;

    public UiStorybookScreen(@Nullable Screen parent) {
        super(Component.literal("BtrBz UI Storybook"));
        this.parent = parent;
        this.originalGuiScale = currentGuiScale();
        this.configBackup = UiStoryRegistry.applyPreviewConfig(this.theme.theme(), true);
    }

    @Override
    protected void init() {
        this.disposeNativeSurface();
        super.init();
        if (this.scaleButton != null) {
            this.scaleButton.setMessage(Component.literal(scaleLabel()));
        }
        this.stageCentered = false;
        if (this.stage != null && this.selectedStoryId != null && this.selectedStoryId.startsWith("settings/")) {
            this.selectStoryInPlace(UiStoryRegistry.all());
        }
    }

    @Override
    protected @NotNull OwoUIAdapter<FlowLayout> createAdapter() {
        return OwoUIAdapter.create(this, UIContainers::verticalFlow);
    }

    @Override
    protected void build(FlowLayout root) {
        this.disposeStageHost();
        this.storyButtons.clear();
        this.categoryHeadings.clear();
        UiStoryRegistry.applyPreviewConfig(this.theme.theme(), false);

        var stories = UiStoryRegistry.all();
        if (this.selectedStoryId == null && !stories.isEmpty()) {
            this.selectedStoryId = stories.getFirst().id();
        }

        root.surface(Surface.flat(StorySurfaces.BACKDROP));
        root.padding(Insets.of(12));
        root.gap(10);

        root.child(this.buildHeader(stories));

        var body = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.expand(100));
        body.gap(10);
        body.child(this.buildSidebar(stories));

        this.stage = UIContainers.verticalFlow(Sizing.expand(100), Sizing.fill(100));
        this.stage.alignment(HorizontalAlignment.CENTER, VerticalAlignment.CENTER);
        this.stage.padding(Insets.of(12));
        this.stage.gap(8);
        this.stage.surface(dynamicPanelSurface());
        this.populateStage(stories);
        body.child(this.stage);

        root.child(body);
    }

    private FlowLayout buildHeader(List<UiStory> stories) {
        var header = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.content());
        header.verticalAlignment(VerticalAlignment.CENTER);
        header.gap(8);
        header.padding(Insets.of(8, 8, 10, 10));
        header.surface(dynamicPanelSurface());

        this.titleLabel = UiComponents.boldLabel("BtrBz UI Storybook", UiStyles.palette().textPrimary());
        header.child(this.titleLabel);
        header.child(UIContainers.horizontalFlow(Sizing.expand(100), Sizing.fixed(1)));

        this.themeButton = UiButton.text("Theme: " + this.theme.theme().name(), () -> {
            var values = ThemePreset.values();
            this.theme = values[(this.theme.ordinal() + 1) % values.length];
            this.applyCurrentTheme(stories);
        });
        header.child(this.themeButton);

        this.scaleButton = UiButton.text(scaleLabel(), () -> {
            int current = currentGuiScale();
            int nextScale = current >= 3 ? 0 : current + 1;
            var client = Minecraft.getInstance();
            client.options.guiScale().set(nextScale);
            client.resizeGui();
            if (this.scaleButton != null) {
                this.scaleButton.setMessage(Component.literal(scaleLabel()));
            }
        });
        header.child(this.scaleButton);

        header.child(UiButton.text("Reload", () -> this.selectStoryInPlace(stories)));

        if (this.parent != null) {
            header.child(UiButton.text("Close", this::onClose));
        }
        return header;
    }

    private ScrollContainer<FlowLayout> buildSidebar(List<UiStory> stories) {
        var list = UIContainers.verticalFlow(Sizing.fill(100), Sizing.content());
        list.gap(4);
        list.padding(Insets.of(6));

        UiStory.Category lastCategory = null;
        for (var story : stories) {
            if (story.category() != lastCategory) {
                lastCategory = story.category();
                var heading = UiComponents.boldLabel(lastCategory.label(), UiStyles.palette().accent());
                heading.margins(Insets.of(list.children().isEmpty() ? 2 : 8, 2, 2, 2));
                this.categoryHeadings.add(heading);
                list.child(heading);
            }
            var button = UiButton.text(story.title(), () -> {
                this.selectedStoryId = story.id();
                this.updateSelectedButtons();
                if (story.category() == UiStory.Category.Screens) {
                    this.openNativeStory(story);
                } else {
                    this.selectStoryInPlace(stories);
                }
            });
            button.selected(story.id().equals(this.selectedStoryId));
            button.horizontalSizing(Sizing.fill(100));
            this.storyButtons.put(story.id(), button);
            list.child(button);
        }

        var sidebar = UIContainers.verticalScroll(Sizing.fixed(SIDEBAR_WIDTH), Sizing.fill(100), list);
        sidebar.surface(dynamicPanelSurface());
        return sidebar;
    }

    private void applyCurrentTheme(List<UiStory> stories) {
        UiStoryRegistry.applyPreviewConfig(this.theme.theme(), false);
        if (this.themeButton != null) {
            this.themeButton.setMessage(Component.literal("Theme: " + this.theme.theme().name()));
        }
        if (this.titleLabel != null) {
            this.titleLabel.color(Color.ofArgb(UiStyles.palette().textPrimary()));
        }
        var accent = Color.ofArgb(UiStyles.palette().accent());
        for (var heading : this.categoryHeadings) {
            heading.color(accent);
        }
        this.selectStoryInPlace(stories);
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
                var widget = findWidget(selected.id().substring("widget/".length()));
                if (widget != null) {
                    var placementConfig = new WidgetsConfig();
                    this.stageState = new WidgetStateStore(() -> placementConfig, () -> {});
                    this.stageHost = WidgetHost.preview(
                        List.of(widget), this.stageState, UiStoryRegistry.previewRuntime());
                    this.stageOptions = new WidgetHostOptions(
                        null, false, false, Set.of(widget.getId()), Map.of());
                    this.stageCentered = false;
                    this.stageCenterSingleWidget = true;
                    this.stageShowContainerGuide = false;
                }
            }
            case Scenes -> {
                var scene = UiStoryRegistry.resolveScene(selected.id());
                if (scene != null && !scene.widgets().isEmpty()) {
                    this.stageState = new WidgetStateStore(() -> ConfigStore.get().config().widgets, () -> {});
                    this.stageHost = WidgetHost.preview(
                        scene.widgets(), this.stageState, UiStoryRegistry.previewRuntime());
                    var ids = scene.widgets().stream().map(WidgetDefinition::getId).collect(Collectors.toSet());
                    this.stageOptions = new WidgetHostOptions(null, false, false, ids, scene.profileOverrides());
                    this.stageCentered = true;
                    this.stageCenterSingleWidget = false;
                    this.stageShowContainerGuide = scene.showContainerGuide();
                }
            }
            case Settings -> {
                var widget = findWidget(selected.id().substring("settings/".length()));
                if (widget != null) {
                    int stageWidth = this.stage.width() > 0
                        ? this.stage.width()
                        : Math.max(120, this.width - SIDEBAR_WIDTH - 34);
                    int scrollerWidth = Math.min(348, Math.max(110, stageWidth - 24));
                    int cardWidth = Math.max(100, scrollerWidth - 8);
                    var card = UIContainers.verticalFlow(Sizing.fixed(cardWidth), Sizing.content());
                    card.padding(Insets.of(12));
                    card.gap(8);
                    card.surface(dynamicRaisedSurface());
                    card.child(UiComponents.boldLabel(widget.getDisplayName(), UiStyles.palette().textPrimary()));
                    var panel = widget.settingsPanel(() -> {});
                    card.child(panel == null
                        ? UiComponents.label("No content settings", UiStyles.palette().textSecondary()) : panel);
                    this.stage.child(UIContainers.verticalScroll(Sizing.fixed(scrollerWidth), Sizing.fill(90), card));
                }
            }
            case Screens -> {
                this.stage.child(UiComponents.boldLabel(selected.title(), UiStyles.palette().textPrimary()));
                this.stage.child(UiComponents.label(
                    "Full screen preview. Press Esc inside it to return here.",
                    UiStyles.palette().textSecondary()));
                this.stage.child(UiButton.text("Open " + selected.title(), () -> this.openNativeStory(selected)));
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
        var results = this.stageHost.render(
            graphics, stageMouseX, stageMouseY, partialTick, stageCanvas, this.stageOptions, this);
        if (this.stageCenterSingleWidget && !this.stageCentered && results.size() == 1) {
            var result = results.getFirst();
            this.stageState.setPlacement(
                result.definition(),
                result.placementProfile(),
                WidgetPlacement.fromAbsolute(
                    (stageWidth - result.bounds().width()) / 2,
                    (stageHeight - result.bounds().height()) / 2,
                    stageWidth, stageHeight,
                    result.bounds().width(), result.bounds().height()),
                false);
            this.stageCentered = true;
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
        if (this.stageHost != null && this.isOverStage(click.x(), click.y())
            && this.stageHost.mouseClicked(this.toStageLocal(click), doubled)) {
            this.stageMouseCaptured = true;
            return true;
        }
        return super.mouseClicked(click, doubled);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent click) {
        if (this.stageMouseCaptured) {
            this.stageMouseCaptured = false;
            if (this.stageHost != null && this.stageHost.mouseReleased(this.toStageLocal(click))) {
                return true;
            }
        }
        return super.mouseReleased(click);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent click, double deltaX, double deltaY) {
        if (this.stageMouseCaptured && this.stageHost != null
            && this.stageHost.mouseDragged(this.toStageLocal(click), deltaX, deltaY)) {
            return true;
        }
        return super.mouseDragged(click, deltaX, deltaY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (this.stageHost != null && this.stage != null
            && this.isOverStage(mouseX, mouseY)
            && this.stageHost.mouseScrolled(
                mouseX - this.stage.x(), mouseY - this.stage.y(), horizontalAmount, verticalAmount)) {
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    private MouseButtonEvent toStageLocal(MouseButtonEvent click) {
        if (this.stage == null) {
            return click;
        }
        return new MouseButtonEvent(click.x() - this.stage.x(), click.y() - this.stage.y(), click.buttonInfo());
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
            UiStoryRegistry.applyPreviewConfig(this.theme.theme(), false);
            var surface = story.factory().apply(this);
            this.activeNativeSurface = surface;
            var target = surface.screen();
            GameUtils.setScreen(target);
            ScreenEvents.remove(target).register(_ -> Minecraft.getInstance().execute(() -> {
                var current = GameUtils.screen();
                if (current == null || current instanceof TitleScreen) {
                    this.endPreviewSession();
                }
            }));
            Minecraft.getInstance().execute(surface::afterTick);
        } finally {
            this.openingNativeStory = false;
        }
    }

    private void disposeNativeSurface() {
        if (this.activeNativeSurface != null) {
            this.activeNativeSurface.close();
            this.activeNativeSurface = null;
        }
    }

    private void disposeStageHost() {
        if (this.stageHost != null) {
            this.stageHost.dispose();
            this.stageHost = null;
        }
        this.stageState = null;
        this.stageOptions = null;
        this.stageCentered = false;
        this.stageCenterSingleWidget = false;
        this.stageShowContainerGuide = false;
        this.stageMouseCaptured = false;
    }

    private void endPreviewSession() {
        if (this.sessionClosed) {
            return;
        }
        this.sessionClosed = true;
        this.disposeNativeSurface();
        UiStoryRegistry.restoreConfig(this.configBackup);
        var client = Minecraft.getInstance();
        if (client.options.guiScale().get() != this.originalGuiScale) {
            client.options.guiScale().set(this.originalGuiScale);
            client.resizeGui();
        }
    }

    @Override
    public void removed() {
        this.disposeStageHost();
        if (!this.openingNativeStory) {
            this.endPreviewSession();
        }
        super.removed();
    }

    @Override
    public void onClose() {
        GameUtils.setScreen(this.parent);
    }

    private static Surface dynamicPanelSurface() {
        return (graphics, component) -> UiSurfaces.roundedPanel(UiStyles.palette().panelBackground(), 6)
            .draw(graphics, component);
    }

    private static Surface dynamicRaisedSurface() {
        return (graphics, component) -> UiSurfaces.roundedPanel(UiStyles.palette().surfaceRaised(), 6)
            .draw(graphics, component);
    }

    private static int currentGuiScale() {
        return Minecraft.getInstance().options.guiScale().get();
    }

    private static String scaleLabel() {
        int current = currentGuiScale();
        return current == 0 ? "Scale: Auto" : "Scale: " + current + "x";
    }

    private static @Nullable WidgetDefinition<?, ?, ?> findWidget(String path) {
        for (var widget : BtrBz.widgetRuntime().registry().all()) {
            if (widget.getId().identifier().getPath().equals(path)) {
                return widget;
            }
        }
        return null;
    }
}
