package com.github.lutzluca.btrbz.core.widgets.config;

import com.github.lutzluca.btrbz.core.widgets.WidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.WidgetId;
import com.github.lutzluca.btrbz.cache.CacheToken;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetPlacement;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetScaleResolver;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.DoubleSupplier;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import lombok.Getter;
import lombok.experimental.Accessors;
import org.jetbrains.annotations.Nullable;

/** Shared root-scale persistence plus generic access to definition-owned frame config. */
public final class WidgetStateStore {
    private final Supplier<WidgetsConfig> configSupplier;
    private final Runnable saveAction;
    private final IntSupplier themeBackground;
    private final DoubleSupplier automaticScale;
    private final @Nullable Map<WidgetId, WidgetFrameConfig> isolatedFrames;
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
        copy.placements = new LinkedHashMap<>(source.placements);
        copy.overrideScale = source.overrideScale;
        copy.scale = source.scale;
        copy.backgroundOverride = source.backgroundOverride;
        return copy;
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
        this.setGlobalFineTuneScale(value, true);
    }

    public void setGlobalFineTuneScale(double value, boolean persist) {
        this.config().globalFineTuneScale = WidgetScaleResolver.clampScale(value);
        this.globalFrameChanges.invalidate("global widget scale changed");

        if (persist) {
            this.saveAction.run();
        }
    }

    public int globalBackgroundColor() {
        var override = this.config().globalBackgroundOverride;
        return override == null ? this.themeBackground.getAsInt() : override;
    }

    public boolean hasGlobalBackgroundOverride() {
        return this.config().globalBackgroundOverride != null;
    }

    public void setGlobalBackgroundOverride(boolean enabled, boolean persist) {
        this.config().globalBackgroundOverride = enabled ? this.globalBackgroundColor() : null;
        this.globalFrameChanges.invalidate("global background inheritance changed");
        if (persist) {
            this.saveAction.run();
        }
    }

    public void setGlobalBackgroundColor(int color) {
        this.setGlobalBackgroundColor(color, true);
    }

    public void setGlobalBackgroundColor(int color, boolean persist) {
        this.config().globalBackgroundOverride = color;
        this.globalFrameChanges.invalidate("global widget background changed");

        if (persist) {
            this.saveAction.run();
        }
    }

    public int managerPanelWidth() {
        return this.config().managerPanelWidth;
    }

    public void setManagerPanelWidth(int value, boolean persist) {
        this.config().managerPanelWidth = value;

        if (persist) {
            this.saveAction.run();
        }
    }

    public int managerPanelHeightPercent() {
        return this.config().managerPanelHeightPercent;
    }

    public void setManagerPanelHeightPercent(int value, boolean persist) {
        this.config().managerPanelHeightPercent = value;

        if (persist) {
            this.saveAction.run();
        }
    }

    public boolean runtimeDragging() {
        return this.config().runtimeDragging;
    }

    public void setRuntimeDragging(boolean enabled, boolean persist) {
        this.config().runtimeDragging = enabled;

        if (persist) {
            this.saveAction.run();
        }
    }

    public boolean managerLauncherVisible() {
        return this.config().managerLauncherVisible;
    }

    public void setManagerLauncherVisible(boolean visible, boolean persist) {
        this.config().managerLauncherVisible = visible;

        if (persist) {
            this.saveAction.run();
        }
    }

    public double managerLauncherScale() {
        return WidgetScaleResolver.clampScale(this.config().managerLauncherScale);
    }

    public void setManagerLauncherScale(double value, boolean persist) {
        this.config().managerLauncherScale = WidgetScaleResolver.clampScale(value);

        if (persist) {
            this.saveAction.run();
        }
    }

    public double requestedLauncherScale() {
        return this.managerLauncherScale() * this.automaticScale.getAsDouble();
    }

    public WidgetPlacement managerLauncherPosition() {
        var placement = this.config().managerLauncherPosition;

        return placement == null ? WidgetsConfig.DEFAULT_MANAGER_LAUNCHER_POSITION : placement;
    }

    public void setManagerLauncherPosition(WidgetPlacement placement, boolean persist) {
        this.config().managerLauncherPosition = Objects.requireNonNull(placement, "placement");

        if (persist) {
            this.saveAction.run();
        }
    }

    public void resetManagerLauncherPosition(boolean persist) {
        this.setManagerLauncherPosition(WidgetsConfig.DEFAULT_MANAGER_LAUNCHER_POSITION, persist);
    }

    public WidgetPlacement placement(WidgetDefinition<?, ?, ?> definition, String profile) {
        var frame = this.frameFor(definition);

        return frame.placements.getOrDefault(profile, frame.placements.getOrDefault(
            "default", definition.defaultFrame().placements.get("default")));
    }

    public boolean isActive(WidgetDefinition<?, ?, ?> definition) {
        return this.frameFor(definition).enabled;
    }

    public void setActive(WidgetDefinition<?, ?, ?> definition, boolean active) {
        this.setActive(definition, active, true);
    }

    public void setActive(WidgetDefinition<?, ?, ?> definition, boolean active, boolean persist) {
        this.frameFor(definition).enabled = active;
        this.invalidate(definition, "widget enablement changed");

        if (persist) {
            this.saveAction.run();
        }
    }

    public void setPlacement(
        WidgetDefinition<?, ?, ?> definition,
        String profile,
        WidgetPlacement placement,
        boolean persist
    ) {
        this.frameFor(definition).placements.put(profile, placement);
        this.invalidate(definition, "widget placement changed");

        if (persist) {
            this.saveAction.run();
        }
    }

    public void resetPlacement(WidgetDefinition<?, ?, ?> definition, String profile) {
        this.resetPlacement(definition, profile, true);
    }

    public void resetPlacement(WidgetDefinition<?, ?, ?> definition, String profile, boolean persist) {
        var fallback = definition.defaultFrame().placements.getOrDefault(
            profile, definition.defaultFrame().placements.get("default"));

        this.setPlacement(definition, profile, fallback, persist);
    }

    public double widgetScale(WidgetDefinition<?, ?, ?> definition) {
        return WidgetScaleResolver.clampScale(this.frameFor(definition).scale);
    }

    public boolean hasWidgetScaleOverride(WidgetDefinition<?, ?, ?> definition) {
        return this.frameFor(definition).overrideScale;
    }

    public void setWidgetScaleOverride(WidgetDefinition<?, ?, ?> definition, boolean enabled) {
        this.setWidgetScaleOverride(definition, enabled, true);
    }

    public void setWidgetScaleOverride(
        WidgetDefinition<?, ?, ?> definition,
        boolean enabled,
        boolean persist
    ) {
        this.frameFor(definition).overrideScale = enabled;
        this.invalidate(definition, "widget scale override changed");

        if (persist) {
            this.saveAction.run();
        }
    }

    public void setWidgetScale(WidgetDefinition<?, ?, ?> definition, double value) {
        this.setWidgetScale(definition, value, true);
    }

    public void setWidgetScale(WidgetDefinition<?, ?, ?> definition, double value, boolean persist) {
        this.frameFor(definition).scale = WidgetScaleResolver.clampScale(value);
        this.invalidate(definition, "widget scale changed");

        if (persist) {
            this.saveAction.run();
        }
    }

    public void resetWidgetScale(WidgetDefinition<?, ?, ?> definition) {
        this.resetWidgetScale(definition, true);
    }

    public void resetWidgetScale(WidgetDefinition<?, ?, ?> definition, boolean persist) {
        var frame = this.frameFor(definition);
        var defaults = definition.defaultFrame();

        frame.overrideScale = defaults.overrideScale;
        frame.scale = defaults.scale;
        this.invalidate(definition, "widget scale reset");

        if (persist) {
            this.saveAction.run();
        }
    }

    public double requestedScale(WidgetDefinition<?, ?, ?> definition) {
        double base = this.hasWidgetScaleOverride(definition)
            ? this.widgetScale(definition)
            : this.globalFineTuneScale();

        return base * this.automaticScale.getAsDouble();
    }

    public double requestedGlobalScale() {
        return this.globalFineTuneScale() * this.automaticScale.getAsDouble();
    }

    public boolean hasBackgroundOverride(WidgetDefinition<?, ?, ?> definition) {
        return this.frameFor(definition).backgroundOverride != null;
    }

    public void setBackgroundOverride(WidgetDefinition<?, ?, ?> definition, boolean enabled) {
        this.setBackgroundOverride(definition, enabled, true);
    }

    public void setBackgroundOverride(
        WidgetDefinition<?, ?, ?> definition,
        boolean enabled,
        boolean persist
    ) {
        this.frameFor(definition).backgroundOverride = enabled ? this.backgroundColor(definition) : null;
        this.invalidate(definition, "widget background override changed");

        if (persist) {
            this.saveAction.run();
        }
    }

    public int backgroundColor(WidgetDefinition<?, ?, ?> definition) {
        var override = this.frameFor(definition).backgroundOverride;
        return override == null ? this.globalBackgroundColor() : override;
    }

    public void setBackgroundColor(WidgetDefinition<?, ?, ?> definition, int color) {
        this.setBackgroundColor(definition, color, true);
    }

    public void setBackgroundColor(WidgetDefinition<?, ?, ?> definition, int color, boolean persist) {
        this.frameFor(definition).backgroundOverride = color;
        this.invalidate(definition, "widget background changed");

        if (persist) {
            this.saveAction.run();
        }
    }

    public void resetBackgroundColor(WidgetDefinition<?, ?, ?> definition) {
        this.resetBackgroundColor(definition, true);
    }

    public void resetBackgroundColor(WidgetDefinition<?, ?, ?> definition, boolean persist) {
        var frame = this.frameFor(definition);
        var defaults = definition.defaultFrame();

        frame.backgroundOverride = defaults.backgroundOverride;
        this.invalidate(definition, "widget background reset");

        if (persist) {
            this.saveAction.run();
        }
    }

    public void save() {
        this.saveAction.run();
    }

    public void resetFrame(WidgetDefinition<?, ?, ?> definition, boolean persist) {
        var source = definition.defaultFrame();
        var target = this.frameFor(definition);

        target.enabled = source.enabled;
        target.placements.clear();
        target.placements.putAll(source.placements);
        target.overrideScale = source.overrideScale;
        target.scale = source.scale;
        target.backgroundOverride = source.backgroundOverride;
        this.invalidate(definition, "widget frame reset");

        if (persist) {
            this.saveAction.run();
        }
    }

    public void resetAll(WidgetDefinition<?, ?, ?> definition, boolean persist) {
        this.resetConfig(definition, false);
        this.resetFrame(definition, persist);
    }

    public void resetConfig(WidgetDefinition<?, ?, ?> definition, boolean persist) {
        if (this.isIsolated()) {
            return;
        }
        definition.getConfigHandle().resetPreferences("all widget preferences reset");

        if (persist) {
            this.saveAction.run();
        }
    }

    private void invalidate(WidgetDefinition<?, ?, ?> definition, String reason) {
        this.frameChanges(definition.getId()).invalidate(reason);
    }

    private WidgetsConfig config() {
        return this.configSupplier.get();
    }
}
