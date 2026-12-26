package com.github.lutzluca.btrbz.core.widgets.config;

import com.github.lutzluca.btrbz.cache.CacheToken;
import com.github.lutzluca.btrbz.core.widgets.WidgetId;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import lombok.Getter;
import lombok.experimental.Accessors;

/** Owns one widget's replacement-aware content configuration, change token, and optional change callback. */
public final class WidgetConfigHandle<C> {
    @Getter
    @Accessors(fluent = true)
    private final WidgetId id;

    private final Supplier<C> currentConfig;
    private final Supplier<C> freshDefaults;
    private final Function<C, WidgetFrameConfig> frameConfig;
    private final WidgetPreferenceReset<C> preferenceReset;

    @Getter
    @Accessors(fluent = true)
    private final CacheToken contentChanges;
    private final Runnable onChanged;
    private final boolean isolated;

    public WidgetConfigHandle(
        WidgetId id,
        Supplier<C> currentConfig,
        Supplier<C> freshDefaults,
        Function<C, WidgetFrameConfig> frameConfig,
        WidgetPreferenceReset<C> preferenceReset
    ) {
        this(
            id,
            currentConfig,
            freshDefaults,
            frameConfig,
            preferenceReset,
            CacheToken.named("config.widget." + Objects.requireNonNull(id, "id")),
            () -> {},
            false);
    }

    private WidgetConfigHandle(
        WidgetId id,
        Supplier<C> currentConfig,
        Supplier<C> freshDefaults,
        Function<C, WidgetFrameConfig> frameConfig,
        WidgetPreferenceReset<C> preferenceReset,
        CacheToken contentChanges,
        Runnable onChanged,
        boolean isolated
    ) {
        this.id = Objects.requireNonNull(id, "id");
        this.currentConfig = Objects.requireNonNull(currentConfig, "currentConfig");
        this.freshDefaults = Objects.requireNonNull(freshDefaults, "freshDefaults");
        this.frameConfig = Objects.requireNonNull(frameConfig, "frameConfig");
        this.preferenceReset = Objects.requireNonNull(preferenceReset, "preferenceReset");
        this.contentChanges = Objects.requireNonNull(contentChanges, "contentChanges");
        this.onChanged = Objects.requireNonNull(onChanged, "onChanged");
        this.isolated = isolated;
    }

    public boolean isIsolated() {
        return this.isolated;
    }

    /** Returns a handle backed by the same live config and change token that also invokes {@code changed}. */
    public WidgetConfigHandle<C> bound(Runnable changed) {
        Objects.requireNonNull(changed, "changed");
        Runnable combined = () -> {
            this.onChanged.run();
            changed.run();
        };
        return new WidgetConfigHandle<>(
            this.id,
            this.currentConfig,
            this.freshDefaults,
            this.frameConfig,
            this.preferenceReset,
            this.contentChanges,
            combined,
            this.isolated);
    }

    /** Returns an isolated handle backed by a fresh default config copy for previews and Storybook. */
    public WidgetConfigHandle<C> isolated() {
        C copy = this.defaults();
        return new WidgetConfigHandle<>(
            this.id,
            () -> copy,
            this.freshDefaults,
            this.frameConfig,
            this.preferenceReset,
            CacheToken.named("config.widget.isolated." + this.id),
            () -> {},
            true);
    }

    public C current() {
        return Objects.requireNonNull(this.currentConfig.get(), "current widget config");
    }

    public C defaults() {
        return Objects.requireNonNull(this.freshDefaults.get(), "fresh widget defaults");
    }

    public WidgetFrameConfig frame() {
        return this.frameConfig.apply(this.current());
    }

    public WidgetFrameConfig defaultFrame() {
        return this.frameConfig.apply(this.defaults());
    }

    public void mutate(Consumer<C> mutation) {
        this.mutate("widget setting changed", mutation);
    }

    public void mutate(String reason, Consumer<C> mutation) {
        Objects.requireNonNull(mutation, "mutation").accept(this.current());
        this.invalidate(reason);
        this.onChanged.run();
    }

    public void invalidate(String reason) {
        this.contentChanges.invalidate(reason);
    }

    public void resetPreferences() {
        this.resetPreferences("widget preferences reset");
    }

    public void resetPreferences(String reason) {
        this.preferenceReset.reset(this.current(), this.defaults());
        this.contentChanges.invalidate(reason);
        this.onChanged.run();
    }
}
