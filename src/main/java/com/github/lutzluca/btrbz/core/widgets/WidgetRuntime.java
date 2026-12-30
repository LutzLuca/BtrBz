package com.github.lutzluca.btrbz.core.widgets;

import com.github.lutzluca.btrbz.core.runtime.FeatureRuntime;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetStateStore;
import com.github.lutzluca.btrbz.core.widgets.manager.WidgetEditor;
import com.github.lutzluca.btrbz.core.widgets.manager.WidgetManagementScreen;
import com.github.lutzluca.btrbz.core.widgets.manager.WidgetManagerLauncher;
import com.github.lutzluca.btrbz.core.widgets.runtime.WidgetHost;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetPreviewSessions;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSessionProvider;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import lombok.Getter;
import lombok.experimental.Accessors;
import lombok.extern.slf4j.Slf4j;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.SignEditScreen;
import org.jetbrains.annotations.Nullable;

/** Application facade over BtrBz's finalized production widget registry. */
@Slf4j
public final class WidgetRuntime {
    @Getter
    @Accessors(fluent = true)
    private final WidgetRegistry registry;
    @Getter
    @Accessors(fluent = true)
    private final WidgetStateStore stateStore;
    private final WidgetSessionProvider sessionProvider;
    private final FeatureRuntime runtime;
    private final Map<WidgetId, Double> scrollOffsets = new HashMap<>();
    // Screens own their hosts; these sets let deactivation dispose even temporarily hidden hosts/editors.
    private final Set<WidgetHost> hosts = Collections.newSetFromMap(new WeakHashMap<>());
    private final Set<WidgetManagerLauncher> launchers = Collections.newSetFromMap(new WeakHashMap<>());
    private final Set<WidgetEditor> editors = Collections.newSetFromMap(new WeakHashMap<>());
    private final Set<WidgetManagementScreen> managementScreens = Collections.newSetFromMap(new WeakHashMap<>());

    public WidgetRuntime(
        WidgetRegistry registry,
        WidgetStateStore stateStore,
        WidgetSessionProvider sessionProvider,
        FeatureRuntime runtime
    ) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.stateStore = Objects.requireNonNull(stateStore, "stateStore");
        this.sessionProvider = Objects.requireNonNull(sessionProvider, "sessionProvider");
        this.runtime = Objects.requireNonNull(runtime, "runtime");
    }

    public void invalidateWidgetContent(WidgetId id, String reason) {
        this.registry.find(id).orElseThrow().getConfigHandle().invalidate(reason);
    }

    public WidgetHost createHudHost() {
        var hudSession = WidgetPreviewSessions.hud();
        var hudDefinitions = this.registry.all().stream()
            .filter(definition -> definition.supports(hudSession))
            .toList();
        return this.createHost(hudDefinitions, false);
    }

    public WidgetHost createScreenHost() {
        return this.createHost(this.registry.all(), true);
    }

    private WidgetHost createHost(List<WidgetDefinition<?, ?, ?>> definitions, boolean placementDragging) {
        var host = WidgetHost.runtime(
            definitions,
            this.stateStore,
            this.sessionProvider,
            this.scrollOffsets,
            placementDragging,
            this.runtime);
        this.hosts.add(host);
        return host;
    }

    public WidgetManagerLauncher createManagerLauncher() {
        var launcher = new WidgetManagerLauncher(this, this.stateStore, this.runtime);
        this.launchers.add(launcher);
        return launcher;
    }

    public WidgetEditor createInPlaceEditor() {
        var editor = new WidgetEditor(this.registry, this.stateStore, true, () -> {});
        this.editors.add(editor);
        return editor;
    }

    public void openInPlaceEditor(WidgetEditor editor, Screen screen) {
        if (!this.canOpenContextualManager(screen)) {
            return;
        }
        var session = this.sessionProvider.current(screen);
        var supported = new ArrayList<WidgetDefinition<?, ?, ?>>();
        var profiles = new LinkedHashMap<WidgetId, String>();
        for (var definition : this.registry.all()) {
            if (definition.supports(session)) {
                supported.add(definition);
                profiles.put(definition.getId(), definition.placementProfile(session));
            }
        }
        editor.open(supported, profiles, null);
    }

    public void disposeRuntimeWidgets() {
        this.editors.forEach(WidgetEditor::close);
        this.hosts.forEach(WidgetHost::dispose);
        this.launchers.forEach(WidgetManagerLauncher::dispose);
        this.managementScreens.forEach(WidgetManagementScreen::disposePreview);
    }

    public WidgetManagementScreen createManagementScreen(@Nullable Screen previousScreen) {
        var screen = new WidgetManagementScreen(previousScreen, this.registry, this.stateStore, this.runtime);
        this.managementScreens.add(screen);
        return screen;
    }

    public WidgetManagementScreen createManagementScreenForWidget(
        @Nullable Screen previousScreen,
        WidgetId widgetId
    ) {
        var screen = new WidgetManagementScreen(
            previousScreen, this.registry, this.stateStore, this.runtime, widgetId);
        this.managementScreens.add(screen);
        return screen;
    }

    public WidgetManagementScreen recreateManagementScreenForWidget(
        WidgetManagementScreen previous,
        WidgetId widgetId
    ) {
        var screen = previous.recreateForWidget(widgetId);
        if (this.managementScreens.contains(previous)) {
            this.managementScreens.add(screen);
        }
        return screen;
    }

    public boolean canOpenContextualManager(@Nullable Screen screen) {
        if (!this.runtime.isMarketActive()) {
            return false;
        }
        var session = this.sessionProvider.current(screen);
        return contextualManagerSupported(
            screen instanceof AbstractContainerScreen<?>,
            screen instanceof SignEditScreen,
            session,
            this.registry.all());
    }

    static boolean contextualManagerSupported(
        boolean containerScreen,
        boolean widgetScreen,
        WidgetSession session,
        List<WidgetDefinition<?, ?, ?>> definitions
    ) {
        if (containerScreen) {
            return session.inBazaarContainer();
        }

        return widgetScreen && definitions.stream().anyMatch(definition -> definition.supports(session));
    }
}
