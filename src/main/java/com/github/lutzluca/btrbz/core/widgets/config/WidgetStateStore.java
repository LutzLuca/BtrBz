package com.github.lutzluca.btrbz.core.widgets.config;

import com.github.lutzluca.btrbz.cache.CacheToken;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.widgets.WidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.WidgetId;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetPlacement;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetScaleResolver;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.DoubleSupplier;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import lombok.Getter;
import lombok.experimental.Accessors;
import org.jetbrains.annotations.Nullable;

/**
 * Shared root-scale persistence plus generic access to definition-owned frame config.
 *
 * <p>All mutators edit in-memory state and invalidate the matching cache token without implicitly
 * writing to disk. Call {@link #save()} or {@link #commit(Consumer)} at an explicit commit point.
 */
public final class WidgetStateStore {
    private final Supplier<WidgetsConfig> configSupplier;
    private final Runnable saveAction;
    private final IntSupplier themeBackground;
    private final DoubleSupplier automaticScale;
    private final @Nullable Map<WidgetId, WidgetFrameConfig> isolatedFrames;
    private final Map<PlacementPreviewKey, WidgetPlacement> placementPreviews = new HashMap<>();
    private final Map<WidgetId, CacheToken> frameChanges = new HashMap<>();
    @Getter
    @Accessors(fluent = true)
    private final CacheToken globalFrameChanges = CacheToken.named("widget-frame.global");

    public WidgetStateStore(Supplier<WidgetsConfig> configSupplier, Runnable saveAction) {
        this(configSupplier, saveAction, () -> UiStyles.palette().panelBackground(),
            WidgetScaleResolver::automaticGuiScale, false);
    }

    public WidgetStateStore(Supplier<WidgetsConfig> configSupplier, Runnable saveAction, IntSupplier themeBackground) {
        this(configSupplier, saveAction, themeBackground, WidgetScaleResolver::automaticGuiScale, false);
    }

    public WidgetStateStore(
        Supplier<WidgetsConfig> configSupplier,
        Runnable saveAction,
        IntSupplier themeBackground,
        DoubleSupplier automaticScale
    ) {
        this(configSupplier, saveAction, themeBackground, automaticScale, false);
    }

    private WidgetStateStore(
        Supplier<WidgetsConfig> configSupplier,
        Runnable saveAction,
        IntSupplier themeBackground,
        DoubleSupplier automaticScale,
        boolean isolated
    ) {
        this.configSupplier = Objects.requireNonNull(configSupplier, "configSupplier");
        this.saveAction = Objects.requireNonNull(saveAction, "saveAction");
        this.themeBackground = Objects.requireNonNull(themeBackground, "themeBackground");
        this.automaticScale = Objects.requireNonNull(automaticScale, "automaticScale");
        this.isolatedFrames = isolated ? new HashMap<>() : null;
    }

    /** Creates an isolated store for previews and Storybook that never mutates live widget frames. */
    public static WidgetStateStore isolated(WidgetsConfig config) {
        Objects.requireNonNull(config, "config");
        return new WidgetStateStore(() -> config, () -> {}, () -> UiStyles.palette().panelBackground(),
            WidgetScaleResolver::automaticGuiScale, true);
    }

    public boolean isIsolated() {
        return this.isolatedFrames != null;
    }

    public void commit(Consumer<WidgetStateStore> edit) {
        Objects.requireNonNull(edit, "edit").accept(this);
        this.save();
    }

    public void save() {
        this.saveAction.run();
    }

    public CacheToken frameChanges(WidgetId id) {
        return this.frameChanges.computeIfAbsent(
            Objects.requireNonNull(id, "id"),
            key -> CacheToken.named("widget-frame." + key));
    }

    public double globalFineTuneScale() {
        return WidgetScaleResolver.clampScale(this.config().globalFineTuneScale);
    }

    public void setGlobalFineTuneScale(double value) {
        this.config().globalFineTuneScale = WidgetScaleResolver.clampScale(value);
        this.globalFrameChanges.invalidate("global widget scale changed");
    }

    public int globalBackgroundColor() {
        var override = this.config().globalBackgroundOverride;
        return override == null ? this.themeBackground.getAsInt() : override;
    }

    public boolean hasGlobalBackgroundOverride() {
        return this.config().globalBackgroundOverride != null;
    }

    public void setGlobalBackgroundOverride(boolean enabled) {
        this.config().globalBackgroundOverride = enabled ? this.globalBackgroundColor() : null;
        this.globalFrameChanges.invalidate("global background inheritance changed");
    }

    public void setGlobalBackgroundColor(int color) {
        this.config().globalBackgroundOverride = color;
        this.globalFrameChanges.invalidate("global widget background changed");
    }

    public int managerPanelWidth() {
        return this.config().managerPanelWidth;
    }

    public void setManagerPanelWidth(int value) {
        this.config().managerPanelWidth = value;
    }

    public int managerPanelHeightPercent() {
        return this.config().managerPanelHeightPercent;
    }

    public void setManagerPanelHeightPercent(int value) {
        this.config().managerPanelHeightPercent = value;
    }

    public boolean runtimeDragging() {
        return this.config().runtimeDragging;
    }

    public void setRuntimeDragging(boolean enabled) {
        this.config().runtimeDragging = enabled;
    }

    public boolean managerLauncherVisible() {
        return this.config().managerLauncherVisible;
    }

    public void setManagerLauncherVisible(boolean visible) {
        this.config().managerLauncherVisible = visible;
    }

    public double managerLauncherScale() {
        return WidgetScaleResolver.clampScale(this.config().managerLauncherScale);
    }

    public void setManagerLauncherScale(double value) {
        this.config().managerLauncherScale = WidgetScaleResolver.clampScale(value);
    }

    public double requestedLauncherScale() {
        return this.managerLauncherScale() * this.automaticScale.getAsDouble();
    }

    public WidgetPlacement managerLauncherPosition() {
        var placement = this.config().managerLauncherPosition;
        return placement == null ? WidgetsConfig.DEFAULT_MANAGER_LAUNCHER_POSITION : placement;
    }

    public void setManagerLauncherPosition(WidgetPlacement placement) {
        this.config().managerLauncherPosition = Objects.requireNonNull(placement, "placement");
    }

    public void resetManagerLauncherPosition() {
        this.setManagerLauncherPosition(WidgetsConfig.DEFAULT_MANAGER_LAUNCHER_POSITION);
    }

    public WidgetPlacement placement(WidgetDefinition<?, ?, ?> definition, String profile) {
        var preview = this.placementPreviews.get(new PlacementPreviewKey(definition.getId(), profile));
        if (preview != null) {
            return preview;
        }
        var frame = this.frameFor(definition);
        return frame.placements.getOrDefault(profile, frame.placements.getOrDefault(
            "default", definition.defaultFrame().placements.get("default")));
    }

    public void setPlacementPreview(
        WidgetDefinition<?, ?, ?> definition,
        String profile,
        WidgetPlacement placement
    ) {
        this.placementPreviews.put(
            new PlacementPreviewKey(definition.getId(), profile),
            Objects.requireNonNull(placement, "placement"));
        this.invalidate(definition, "widget placement preview changed");
    }

    public void clearPlacementPreview(WidgetDefinition<?, ?, ?> definition, String profile) {
        if (this.placementPreviews.remove(new PlacementPreviewKey(definition.getId(), profile)) != null) {
            this.invalidate(definition, "widget placement preview cleared");
        }
    }

    public boolean isActive(WidgetDefinition<?, ?, ?> definition) {
        return this.frameFor(definition).enabled;
    }

    public void setActive(WidgetDefinition<?, ?, ?> definition, boolean active) {
        this.frameFor(definition).enabled = active;
        this.invalidate(definition, "widget enablement changed");
    }

    public boolean isCollapsed(WidgetDefinition<?, ?, ?> definition) {
        return definition.isCollapsible() && this.frameFor(definition).collapsed;
    }

    public void setCollapsed(WidgetDefinition<?, ?, ?> definition, boolean collapsed) {
        if (!definition.isCollapsible()) {
            return;
        }
        var frame = this.frameFor(definition);
        if (frame.collapsed == collapsed) {
            return;
        }
        frame.collapsed = collapsed;
        this.invalidate(definition, "widget collapsed state changed");
    }

    public void toggleCollapsed(WidgetDefinition<?, ?, ?> definition) {
        this.setCollapsed(definition, !this.isCollapsed(definition));
    }

    public void setPlacement(
        WidgetDefinition<?, ?, ?> definition,
        String profile,
        WidgetPlacement placement
    ) {
        this.placementPreviews.remove(new PlacementPreviewKey(definition.getId(), profile));
        this.frameFor(definition).placements.put(profile, placement);
        this.invalidate(definition, "widget placement changed");
    }

    public void resetPlacement(WidgetDefinition<?, ?, ?> definition, String profile) {
        var fallback = definition.defaultFrame().placements.getOrDefault(
            profile, definition.defaultFrame().placements.get("default"));
        this.setPlacement(definition, profile, fallback);
    }

    public double widgetScale(WidgetDefinition<?, ?, ?> definition) {
        return WidgetScaleResolver.clampScale(this.frameFor(definition).scale);
    }

    public boolean hasWidgetScaleOverride(WidgetDefinition<?, ?, ?> definition) {
        return this.frameFor(definition).overrideScale;
    }

    public void setWidgetScaleOverride(WidgetDefinition<?, ?, ?> definition, boolean enabled) {
        this.frameFor(definition).overrideScale = enabled;
        this.invalidate(definition, "widget scale override changed");
    }

    public void setWidgetScale(WidgetDefinition<?, ?, ?> definition, double value) {
        this.frameFor(definition).scale = WidgetScaleResolver.clampScale(value);
        this.invalidate(definition, "widget scale changed");
    }

    public double requestedScale(WidgetDefinition<?, ?, ?> definition) {
        double base = this.hasWidgetScaleOverride(definition)
            ? this.widgetScale(definition)
            : this.globalFineTuneScale();
        return base * this.automaticScale.getAsDouble();
    }

    public boolean hasBackgroundOverride(WidgetDefinition<?, ?, ?> definition) {
        return this.frameFor(definition).backgroundOverride != null;
    }

    public void setBackgroundOverride(WidgetDefinition<?, ?, ?> definition, boolean enabled) {
        this.frameFor(definition).backgroundOverride = enabled ? this.backgroundColor(definition) : null;
        this.invalidate(definition, "widget background override changed");
    }

    public int backgroundColor(WidgetDefinition<?, ?, ?> definition) {
        var override = this.frameFor(definition).backgroundOverride;
        return override == null ? this.globalBackgroundColor() : override;
    }

    public void setBackgroundColor(WidgetDefinition<?, ?, ?> definition, int color) {
        this.frameFor(definition).backgroundOverride = color;
        this.invalidate(definition, "widget background changed");
    }

    public void resetFrame(WidgetDefinition<?, ?, ?> definition) {
        this.placementPreviews.keySet().removeIf(key -> key.widgetId().equals(definition.getId()));
        var source = definition.defaultFrame();
        var target = this.frameFor(definition);

        target.enabled = source.enabled;
        target.collapsed = source.collapsed;
        target.placements.clear();
        target.placements.putAll(source.placements);
        target.overrideScale = source.overrideScale;
        target.scale = source.scale;
        target.backgroundOverride = source.backgroundOverride;
        this.invalidate(definition, "widget frame reset");
    }

    public void resetAll(WidgetDefinition<?, ?, ?> definition) {
        this.resetConfig(definition);
        this.resetFrame(definition);
    }

    public void resetConfig(WidgetDefinition<?, ?, ?> definition) {
        if (this.isIsolated()) {
            return;
        }
        definition.getConfigHandle().resetPreferences("all widget preferences reset");
    }

    private WidgetFrameConfig frameFor(WidgetDefinition<?, ?, ?> definition) {
        if (this.isolatedFrames == null) {
            return definition.frame();
        }
        return this.isolatedFrames.computeIfAbsent(definition.getId(), _ -> copyFrame(definition.frame()));
    }

    private static WidgetFrameConfig copyFrame(WidgetFrameConfig source) {
        var defaultPlacement = source.placements.getOrDefault(
            "default", WidgetPlacement.fromAbsolute(0, 0, 1, 1, 1, 1));
        var copy = new WidgetFrameConfig(defaultPlacement);
        copy.enabled = source.enabled;
        copy.collapsed = source.collapsed;
        copy.placements = new LinkedHashMap<>(source.placements);
        copy.overrideScale = source.overrideScale;
        copy.scale = source.scale;
        copy.backgroundOverride = source.backgroundOverride;
        return copy;
    }

    private void invalidate(WidgetDefinition<?, ?, ?> definition, String reason) {
        this.frameChanges(definition.getId()).invalidate(reason);
    }

    private WidgetsConfig config() {
        return this.configSupplier.get();
    }

    private record PlacementPreviewKey(WidgetId widgetId, String profile) {}
}
