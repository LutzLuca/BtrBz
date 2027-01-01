package com.github.lutzluca.btrbz.core.widgets.runtime;

import com.github.lutzluca.btrbz.cache.CacheDependencies;
import com.github.lutzluca.btrbz.cache.CacheRevisions;
import com.github.lutzluca.btrbz.compat.mc.InputCompat;
import com.github.lutzluca.btrbz.core.runtime.FeatureRuntime;
import com.github.lutzluca.btrbz.core.ui.TextRenderRevision;
import com.github.lutzluca.btrbz.core.ui.kit.UiHost;
import com.github.lutzluca.btrbz.core.ui.kit.UiSize;
import com.github.lutzluca.btrbz.core.widgets.ScrollOffsetView;
import com.github.lutzluca.btrbz.core.widgets.WidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.WidgetId;
import com.github.lutzluca.btrbz.core.widgets.WidgetPreview;
import com.github.lutzluca.btrbz.core.widgets.WidgetView;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetStateStore;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetBounds;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetCanvas;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetPlacementDrag;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetScaleResolver;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSessionProvider;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetCanvasComponent;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetChrome;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetSlotComponent;
import com.github.lutzluca.btrbz.utils.GameUtils;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import lombok.extern.slf4j.Slf4j;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import org.jetbrains.annotations.Nullable;

/** Retained runtime/preview host for the single ordered widget registry. */
@Slf4j
public final class WidgetHost {
    private static final long TOOLTIP_DELAY_MILLIS = 200L;

    private final List<WidgetDefinition<?, ?, ?>> definitions;
    private final WidgetStateStore stateStore;
    private final boolean runtime;
    private final boolean runtimePlacementDragging;
    private final FeatureRuntime features;
    private final BooleanSupplier windowActive;

    private final @Nullable WidgetSessionProvider sessionProvider;
    private final @Nullable Map<WidgetId, Double> scrollOffsets;

    private final Map<WidgetId, MountedWidget<?, ?, ?>> mounted = new LinkedHashMap<>();
    private long textRevision = TextRenderRevision.current();

    private final Set<Integer> capturedMouseButtons = new HashSet<>();
    private final Set<Integer> cancelledDragButtons = new HashSet<>();
    private final Set<WidgetId> scratchAttached = new HashSet<>();
    private final List<WidgetSlotComponent> scratchOrderedSlots = new ArrayList<>();
    private final List<WidgetRenderResult> scratchResults = new ArrayList<>();
    private final List<WidgetRenderResult> resultsView = Collections.unmodifiableList(this.scratchResults);
    private final List<RuntimeWidgetHit> runtimeWidgetHits = new ArrayList<>();

    private @Nullable UiHost<WidgetCanvasComponent> uiHost;
    private @Nullable WidgetPlacementDrag runtimePlacementDrag;

    private WidgetHost(
        List<WidgetDefinition<?, ?, ?>> definitions,
        WidgetStateStore stateStore,
        boolean runtime,
        boolean runtimePlacementDragging,
        @Nullable WidgetSessionProvider sessionProvider,
        @Nullable Map<WidgetId, Double> scrollOffsets,
        FeatureRuntime features,
        BooleanSupplier windowActive
    ) {
        this.definitions = List.copyOf(definitions);
        this.stateStore = stateStore;
        this.runtime = runtime;
        this.runtimePlacementDragging = runtimePlacementDragging;
        this.features = Objects.requireNonNull(features, "features");
        this.windowActive = Objects.requireNonNull(windowActive, "windowActive");

        this.sessionProvider = sessionProvider;
        this.scrollOffsets = scrollOffsets;
    }

    public static WidgetHost runtime(
        List<WidgetDefinition<?, ?, ?>> definitions,
        WidgetStateStore stateStore,
        WidgetSessionProvider sessionProvider,
        Map<WidgetId, Double> scrollOffsets,
        boolean placementDragging,
        FeatureRuntime features
    ) {
        return runtime(
            definitions, stateStore, sessionProvider, scrollOffsets, placementDragging, features,
            GameUtils::isWindowActive);
    }

    static WidgetHost runtime(
        List<WidgetDefinition<?, ?, ?>> definitions,
        WidgetStateStore stateStore,
        WidgetSessionProvider sessionProvider,
        Map<WidgetId, Double> scrollOffsets,
        boolean placementDragging,
        FeatureRuntime features,
        BooleanSupplier windowActive
    ) {
        return new WidgetHost(
            definitions, stateStore, true, placementDragging, sessionProvider, scrollOffsets, features, windowActive);
    }

    public static WidgetHost preview(
        List<WidgetDefinition<?, ?, ?>> definitions,
        WidgetStateStore stateStore,
        FeatureRuntime features
    ) {
        return new WidgetHost(definitions, stateStore, false, false, null, null, features, () -> true);
    }

    /**
     * Renders all visible widgets for the current frame.
     *
     * <p>The returned list is a live unmodifiable view valid until the next {@code render} or
     * {@code prepareFrame} call on this host.
     */
    public List<WidgetRenderResult> render(
        GuiGraphicsExtractor graphics,
        int mouseX,
        int mouseY,
        float partialTicks,
        WidgetCanvas canvas,
        WidgetHostOptions options,
        @Nullable Screen screen
    ) {
        if (this.runtime && !this.features.isMarketActive()) {
            return List.of();
        }
        var results = this.prepareFrame(canvas, options, screen);
        this.uiHost.render(graphics, mouseX, mouseY, partialTicks);

        if (options.allowTooltips() && this.runtimePlacementDrag == null) {
            this.uiHost.renderTooltip(graphics, mouseX, mouseY);
        }

        return results;
    }

    List<WidgetRenderResult> prepareFrame(
        WidgetCanvas canvas,
        WidgetHostOptions options,
        @Nullable Screen screen
    ) {
        if (this.runtime && !this.features.isMarketActive()) {
            this.cancelPlacementDrag();
            return List.of();
        }
        if (this.runtimePlacementDrag != null && !this.windowActive.getAsBoolean()) {
            this.cancelPlacementDrag();
        }
        // Retained labels and wrapped tooltips must also be recreated when font resources change.
        if (this.textRevision != TextRenderRevision.current()) {
            this.dispose();
            this.textRevision = TextRenderRevision.current();
        }
        this.ensureHost();

        WidgetSession runtimeSession = this.runtime ? this.currentSession(screen) : null;

        var attached = this.scratchAttached;
        var orderedSlots = this.scratchOrderedSlots;
        var results = this.scratchResults;
        var hits = this.runtimeWidgetHits;
        attached.clear();
        orderedSlots.clear();
        results.clear();
        hits.clear();
        boolean geometryChanged = false;

        for (int i = 0, size = this.definitions.size(); i < size; i++) {
            var definition = this.definitions.get(i);
            boolean useLiveData = this.runtime && definition.supports(runtimeSession);
            if (this.runtime && !useLiveData && !options.drawManagementOverlay()) {
                continue;
            }

            boolean enabled = this.stateStore.isActive(definition);
            if (!options.shouldRender(definition.getId(), enabled)) {
                continue;
            }

            var prepared = this.prepareDefinition(definition, canvas, options, useLiveData ? runtimeSession : null);

            if (prepared == null) {
                continue;
            }

            attached.add(definition.getId());
            orderedSlots.add(prepared.mounted().slot());
            geometryChanged |= prepared.geometryChanged();

            if (prepared.result() != null) {
                results.add(prepared.result());

                if (this.runtimePlacementDragging) {
                    hits.add(new RuntimeWidgetHit(prepared.result(), prepared.anchorCanvas()));
                }
            }
        }

        this.detachMissing(attached);
        if (this.runtimePlacementDrag != null
            && (!this.stateStore.runtimeDragging()
                || options.drawManagementOverlay()
                || !this.hasMatchingRuntimeHit(this.runtimePlacementDrag))) {
            this.cancelPlacementDrag();
        }

        this.uiHost.root().synchronizeSlots(orderedSlots, geometryChanged);
        this.uiHost.moveAndResize(canvas.x(), canvas.y(), canvas.width(), canvas.height());
        return results.isEmpty() ? List.of() : this.resultsView;
    }

    public boolean cancelPlacementDrag() {
        var drag = this.runtimePlacementDrag;
        if (drag == null) {
            return false;
        }
        this.runtimePlacementDrag = null;
        this.capturedMouseButtons.remove(drag.button());
        this.cancelledDragButtons.add(drag.button());
        drag.cancel(this.stateStore);
        return true;
    }

    public void onFocusLost() {
        this.cancelPlacementDrag();
    }

    public void dispose() {
        this.cancelPlacementDrag();
        this.detachMissing(Set.of());
        this.capturedMouseButtons.clear();
        this.scratchAttached.clear();
        this.scratchOrderedSlots.clear();
        this.scratchResults.clear();
        this.runtimeWidgetHits.clear();

        var current = this.uiHost;
        this.uiHost = null;

        if (current != null) {
            try {
                current.dispose();
            } catch (RuntimeException exception) {
                log.warn("Failed to dispose widget host", exception);
            }
        }
    }

    public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
        if (this.runtimePlacementDrag != null) {
            if (!this.acceptsInput() || !this.windowActive.getAsBoolean() || !this.stateStore.runtimeDragging()) {
                this.cancelPlacementDrag();
                return false;
            }
            if (InputCompat.isSecondaryClick(click)) {
                this.cancelPlacementDrag();
                this.cancelledDragButtons.add(click.button());
                return true;
            }
            this.cancelledDragButtons.add(click.button());
            return true;
        }

        this.cancelledDragButtons.remove(click.button());
        if (!this.acceptsInput()) {
            return false;
        }

        if (this.canBeginRuntimePlacementDrag(click) && this.windowActive.getAsBoolean()) {
            var hit = this.runtimeHitAt(click.x(), click.y());

            if (hit != null) {
                var result = hit.result();

                this.runtimePlacementDrag = WidgetPlacementDrag.begin(
                    result, hit.anchorCanvas(), click.x(), click.y(), click.button());

                this.capturedMouseButtons.add(click.button());

                return true;
            }
        }

        boolean handled = this.uiHost.mouseClicked(click, doubled);

        if (handled) {
            this.capturedMouseButtons.add(click.button());
            return true;
        }

        return false;
    }

    public boolean mouseReleased(MouseButtonEvent click) {
        if (!this.acceptsInput()) {
            this.cancelPlacementDrag();
            return this.cancelledDragButtons.remove(click.button())
                || this.capturedMouseButtons.remove(click.button());
        }
        if (this.runtimePlacementDrag != null && this.runtimePlacementDrag.button() == click.button()) {
            if (!this.windowActive.getAsBoolean() || !this.stateStore.runtimeDragging()) {
                this.cancelPlacementDrag();
                this.cancelledDragButtons.remove(click.button());
                return true;
            }
            boolean moved = this.runtimePlacementDrag.hasMovedTo(click.x(), click.y());
            if (moved) {
                this.commitRuntimePlacement(click.x(), click.y());
            } else {
                this.runtimePlacementDrag.cancel(this.stateStore);
            }
            this.runtimePlacementDrag = null;
            this.capturedMouseButtons.remove(click.button());
            if (moved) {
                this.stateStore.save();
            }
            return true;
        }
        if (this.cancelledDragButtons.remove(click.button())) {
            return true;
        }

        boolean captured = this.capturedMouseButtons.remove(click.button());

        return this.uiHost == null ? captured : this.uiHost.mouseReleased(click) || captured;
    }

    public boolean mouseDragged(MouseButtonEvent click, double deltaX, double deltaY) {
        if (this.runtimePlacementDrag != null) {
            if (!this.acceptsInput() || !this.windowActive.getAsBoolean() || !this.stateStore.runtimeDragging()) {
                this.cancelPlacementDrag();
                return true;
            }
            if (this.runtimePlacementDrag.button() == click.button()) {
                this.previewRuntimePlacement(click.x(), click.y());
                return true;
            }
        }
        if (this.cancelledDragButtons.contains(click.button())) {
            return true;
        }
        if (!this.acceptsInput()) {
            return false;
        }

        boolean captured = this.capturedMouseButtons.contains(click.button());

        return this.uiHost == null ? captured : this.uiHost.mouseDragged(click, deltaX, deltaY) || captured;
    }

    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        return this.acceptsInput() && this.uiHost.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    public boolean keyPressed(KeyEvent input) {
        if (this.runtimePlacementDrag != null) {
            if (InputCompat.isEscapeKey(input)) {
                this.cancelPlacementDrag();
                return true;
            }
            return false;
        }
        return this.acceptsInput() && this.uiHost.keyPressed(input);
    }

    public boolean containsPoint(double mouseX, double mouseY) {
        if (!this.acceptsInput()) {
            return false;
        }
        var hit = this.uiHost.root().childAt(mouseX, mouseY);
        return hit != null && hit != this.uiHost.root();
    }

    private boolean acceptsInput() {
        return this.uiHost != null && (!this.runtime || this.features.isMarketActive());
    }

    private void ensureHost() {
        if (this.uiHost == null) {
            this.uiHost = new UiHost<>(new WidgetCanvasComponent(), 0, 0, 1, 1)
                .tooltipDelayMillis(TOOLTIP_DELAY_MILLIS);
        }
    }

    private @Nullable PreparedWidget prepareDefinition(
        WidgetDefinition<?, ?, ?> definition,
        WidgetCanvas screenCanvas,
        WidgetHostOptions options,
        @Nullable WidgetSession runtimeSession
    ) {
        try {
            var mountedWidget = this.mounted.computeIfAbsent(
                definition.getId(), _ -> this.mount(definition));
            return mountedWidget.prepare(this, screenCanvas, options, runtimeSession);
        } catch (Exception exception) {
            log.warn("Widget {} failed during retained update", definition.getId(), exception);
            this.detach(definition.getId());
            return null;
        }
    }

    private <D, C, A> MountedWidget<D, C, A> mount(WidgetDefinition<D, C, A> definition) {
        WidgetView<D, C, A> view = definition.getViewFactory().get();

        if (this.scrollOffsets != null && view instanceof ScrollOffsetView scrollView) {
            scrollView.scrollOffset(this.scrollOffsets.getOrDefault(definition.getId(), 0.0));
        }

        var component = WidgetChrome.wrap(view.root());
        var slot = new WidgetSlotComponent(
            definition.getId(), component, this.stateStore.backgroundColor(definition),
            new WidgetBounds(0, 0, 1, 1), 1, 1, 1, false, false);

        CacheDependencies frameDependencies = CacheDependencies.of(
            this.stateStore.frameChanges(definition.getId()),
            this.stateStore.globalFrameChanges(),
            definition.getConfigHandle().contentChanges());

        CacheDependencies dependencies = this.runtime
            ? definition.getCacheDependencies().and(frameDependencies)
            : frameDependencies;

        return new MountedWidget<>(definition, view, component, slot, dependencies);
    }

    private void detachMissing(Set<WidgetId> attached) {
        if (this.mounted.isEmpty() || this.mounted.size() == attached.size()) {
            return;
        }
        for (var id : List.copyOf(this.mounted.keySet())) {
            if (!attached.contains(id)) {
                this.detach(id);
            }
        }
    }

    private void detach(WidgetId id) {
        var removed = this.mounted.remove(id);

        if (removed == null) {
            return;
        }

        removed.clearPreparation();

        if (this.scrollOffsets != null && removed.view() instanceof ScrollOffsetView scrollView) {
            this.scrollOffsets.put(id, scrollView.scrollOffset());
        }

        try {
            removed.view().close();
        } catch (RuntimeException exception) {
            log.warn("Failed to close widget view {}", id, exception);
        }
    }

    private WidgetSession currentSession(@Nullable Screen screen) {
        return Objects.requireNonNull(this.sessionProvider, "runtime session provider").current(screen);
    }

    private @Nullable RuntimeWidgetHit runtimeHitAt(double x, double y) {
        for (int index = this.runtimeWidgetHits.size() - 1; index >= 0; index--) {
            var hit = this.runtimeWidgetHits.get(index);

            if (hit.result().bounds().contains(x, y)) {
                return hit;
            }
        }

        return null;
    }

    private boolean hasMatchingRuntimeHit(WidgetPlacementDrag drag) {
        for (int index = 0, size = this.runtimeWidgetHits.size(); index < size; index++) {
            var result = this.runtimeWidgetHits.get(index).result();
            if (result.definition().getId().equals(drag.definition().getId())
                && result.placementProfile().equals(drag.placementProfile())) {
                return true;
            }
        }
        return false;
    }

    private boolean canBeginRuntimePlacementDrag(MouseButtonEvent click) {
        return this.runtimePlacementDragging
            && this.stateStore.runtimeDragging()
            && click.button() == InputConstants.MOUSE_BUTTON_LEFT
            && click.hasAltDown()
            && !click.hasControlDown()
            && !click.hasShiftDown()
            && (click.modifiers() & InputConstants.MOD_SUPER) == 0;
    }

    private void previewRuntimePlacement(double mouseX, double mouseY) {
        if (this.runtimePlacementDrag != null) {
            this.runtimePlacementDrag.preview(this.stateStore, mouseX, mouseY);
        }
    }

    private void commitRuntimePlacement(double mouseX, double mouseY) {
        if (this.runtimePlacementDrag != null) {
            this.runtimePlacementDrag.commit(this.stateStore, mouseX, mouseY);
        }
    }

    private static final class MountedWidget<D, C, A> {
        private final WidgetDefinition<D, C, A> definition;
        private final WidgetView<D, C, A> view;
        private final WidgetChrome.WidgetFrameRoot component;
        private final WidgetSlotComponent slot;

        private final CacheDependencies dependencies;
        private @Nullable PreparedCacheEntry preparedCache;
        private @Nullable PreviewCacheEntry<D> previewCache;

        private CacheRevisions.Snapshot preparedDependencyRevisions = CacheRevisions.capture(CacheDependencies.none());
        private long preparedSessionId = Long.MIN_VALUE;
        private long preparedSessionContextRevision = Long.MIN_VALUE;
        private long generation;

        private MountedWidget(
            WidgetDefinition<D, C, A> definition,
            WidgetView<D, C, A> view,
            WidgetChrome.WidgetFrameRoot component,
            WidgetSlotComponent slot,
            CacheDependencies dependencies
        ) {
            this.definition = definition;
            this.view = view;
            this.component = component;
            this.slot = slot;
            this.dependencies = dependencies;
        }

        private WidgetView<D, C, A> view() {
            return this.view;
        }

        private WidgetSlotComponent slot() {
            return this.slot;
        }

        private @Nullable PreparedWidget prepare(
            WidgetHost host,
            WidgetCanvas screenCanvas,
            WidgetHostOptions options,
            @Nullable WidgetSession runtimeSession
        ) {
            WidgetPreview<D> preview = null;
            if (runtimeSession == null) {
                var cachedPreview = this.previewCache;
                if (cachedPreview != null
                    && CacheRevisions.match(cachedPreview.revisions(), this.dependencies)) {
                    preview = cachedPreview.preview();
                } else {
                    preview = this.preview();
                    this.previewCache = new PreviewCacheEntry<>(
                        CacheRevisions.capture(this.dependencies), preview);
                }
            }

            WidgetSession session = preview == null ? runtimeSession : preview.session();
            String initialProfile = preview == null
                ? this.definition.placementProfile(session)
                : preview.placementProfile();
            String profile = options.placementProfile(this.definition, initialProfile);

            var cached = this.preparedCache;
            boolean preparedCaching = this.definition.isPreparedCacheEnabled();

            if (preparedCaching && cached != null
                && cached.stamp().matches(session, screenCanvas, options, profile, this.dependencies)) {
                return cached.prepared();
            }

            if (preparedCaching && log.isTraceEnabled()) {
                log.trace("Widget {} prepared-cache miss: {}", this.definition.getId(), cached == null
                    ? List.of(WidgetCacheMissCause.direct("cold cache"))
                    : cached.stamp().missCauses(session, screenCanvas, options, profile, this.dependencies));
            }

            D data = preview == null ? this.definition.getDataSource().snapshot(session) : preview.data();
            C config = this.definition.config();
            long nextGeneration = this.generation + 1;

            boolean visible = preview != null
                || (data != null && this.definition.getVisibility().test(data, config, session));

            // Samples supply view data only. Cache publication must match the session used for lookup.
            WidgetSession viewSession = session;
            if (options.drawManagementOverlay() && !visible) {
                var sample = this.preview();
                data = sample.data();
                viewSession = sample.session();
                visible = true;
            }

            Consumer<A> actions = host.runtime && !options.drawManagementOverlay()
                ? action -> this.dispatch(host, nextGeneration, action)
                : _ -> {};

            boolean collapsed = host.stateStore.isCollapsed(this.definition);
            Runnable toggleCollapse = !this.definition.isCollapsible() || options.drawManagementOverlay()
                ? null
                : () -> this.toggleCollapsed(host, nextGeneration);

            this.view.update(data, config, viewSession, actions);
            if (this.definition.isCollapsible()) {
                this.view.updateCollapsed(collapsed, toggleCollapse != null ? toggleCollapse : () -> {});
            }
            this.component.refreshTooltip();

            var anchorCanvas = screenCanvas;

            if (!visible) {
                boolean changed = this.slot.update(
                    host.stateStore.backgroundColor(this.definition),
                    this.slot.localBounds(), 1, 1, 1,
                    options.isSelected(this.definition), options.drawManagementOverlay(), false);

                var prepared = new PreparedWidget(this, null, anchorCanvas, changed);
                this.publishPreparation(
                    preparedCaching, session, screenCanvas, options, profile, nextGeneration, prepared);
                return prepared;
            }

            double minimumScale = WidgetScaleResolver.MIN_SCALE;
            double requestedScale = Math.max(host.stateStore.requestedScale(this.definition), minimumScale);
            int minWidth = this.definition.getMinWidth();
            int minHeight = collapsed
                ? Math.min(this.definition.getMinHeight(), WidgetChrome.COLLAPSED_MIN_HEIGHT)
                : this.definition.getMinHeight();
            double scale = WidgetScaleResolver.fitToCanvas(
                requestedScale, minimumScale, anchorCanvas.width(), anchorCanvas.height(),
                minWidth, minHeight);

            var availableSpace = UiSize.of(
                Math.max(1, (int) Math.floor(anchorCanvas.width() / scale)),
                Math.max(1, (int) Math.floor(anchorCanvas.height() / scale)));
            this.view.updateLayout(WidgetChrome.contentSpace(availableSpace));
            var measured = this.component.measure(availableSpace);

            int logicalWidth = Math.max(minWidth, measured.width());
            int logicalHeight = Math.max(minHeight, measured.height());

            scale = WidgetScaleResolver.fitToCanvas(
                requestedScale, minimumScale, anchorCanvas.width(), anchorCanvas.height(),
                logicalWidth, logicalHeight);

            if (!WidgetScaleResolver.fitsCanvas(
                scale, anchorCanvas.width(), anchorCanvas.height(), logicalWidth, logicalHeight)) {
                this.clearPreparation();
                return null;
            }

            int scaledWidth = Math.max(1, (int) Math.ceil(logicalWidth * scale));
            int scaledHeight = Math.max(1, (int) Math.ceil(logicalHeight * scale));

            var resolved = host.stateStore.placement(this.definition, profile).resolve(
                anchorCanvas.width(), anchorCanvas.height(), scaledWidth, scaledHeight);

            var localBounds = new WidgetBounds(
                anchorCanvas.x() - screenCanvas.x() + resolved.x(),
                anchorCanvas.y() - screenCanvas.y() + resolved.y(),
                resolved.width(), resolved.height());

            boolean changed = this.slot.update(
                host.stateStore.backgroundColor(this.definition),
                localBounds, logicalWidth, logicalHeight, scale,
                options.isSelected(this.definition), options.drawManagementOverlay(), true);

            var result = new WidgetRenderResult(
                this.definition, profile,
                new WidgetBounds(
                    screenCanvas.x() + localBounds.x(), screenCanvas.y() + localBounds.y(),
                    localBounds.width(), localBounds.height()),
                logicalWidth, logicalHeight, scale);

            var prepared = new PreparedWidget(this, result, anchorCanvas, changed);
            this.publishPreparation(
                preparedCaching, session, screenCanvas, options, profile, nextGeneration, prepared);
            return prepared;
        }

        private void publishPreparation(
            boolean preparedCaching,
            WidgetSession session,
            WidgetCanvas canvas,
            WidgetHostOptions options,
            String placementProfile,
            long nextGeneration,
            PreparedWidget prepared
        ) {
            CacheRevisions.Snapshot revisions = CacheRevisions.capture(this.dependencies);

            this.generation = nextGeneration;
            this.preparedSessionId = session.id();
            this.preparedSessionContextRevision = session.contextRevision();
            this.preparedDependencyRevisions = revisions;

            this.preparedCache = preparedCaching
                ? new PreparedCacheEntry(
                    new PreparedCacheStamp(
                        session.id(), session.contextRevision(),
                        canvas.x(), canvas.y(), canvas.width(), canvas.height(), options,
                        placementProfile, revisions, TextRenderRevision.current()),
                    prepared.withoutGeometryChange())
                : null;
        }

        private WidgetPreview<D> preview() {
            return Objects.requireNonNull(this.definition.getPreview().get(), "widget preview");
        }

        private void dispatch(WidgetHost host, long expectedGeneration, A action) {
            if (!host.features.isMarketActive() || expectedGeneration != this.generation
                || !CacheRevisions.match(this.preparedDependencyRevisions, this.dependencies)) {
                return;
            }

            var current = host.currentSession(GameUtils.screen());
            if (this.preparedSessionId != current.id()
                || this.preparedSessionContextRevision != current.contextRevision()) {
                return;
            }

            try {
                this.definition.getActionHandler().handle(action, current);
            } catch (Exception exception) {
                log.warn("Widget action failed for {}", this.definition.getId(), exception);
            }
        }

        private void toggleCollapsed(WidgetHost host, long expectedGeneration) {
            if (expectedGeneration != this.generation
                || !CacheRevisions.match(this.preparedDependencyRevisions, this.dependencies)) {
                return;
            }

            if (host.runtime) {
                if (!host.features.isMarketActive()) {
                    return;
                }
                var current = host.currentSession(GameUtils.screen());
                if (this.preparedSessionId != current.id()
                    || this.preparedSessionContextRevision != current.contextRevision()) {
                    return;
                }
                host.stateStore.commit(store -> store.toggleCollapsed(this.definition));
                return;
            }

            host.stateStore.toggleCollapsed(this.definition);
        }

        private void clearPreparation() {
            this.preparedCache = null;
            this.preparedDependencyRevisions = CacheRevisions.capture(CacheDependencies.none());
            this.preparedSessionId = Long.MIN_VALUE;
            this.preparedSessionContextRevision = Long.MIN_VALUE;
            this.generation++;
        }
    }

    private record PreparedCacheEntry(PreparedCacheStamp stamp, PreparedWidget prepared) {}

    private record PreviewCacheEntry<D>(CacheRevisions.Snapshot revisions, WidgetPreview<D> preview) {}

    private record PreparedWidget(
        MountedWidget<?, ?, ?> mounted,
        @Nullable WidgetRenderResult result,
        WidgetCanvas anchorCanvas,
        boolean geometryChanged
    ) {
        private PreparedWidget withoutGeometryChange() {
            return this.geometryChanged
                ? new PreparedWidget(this.mounted, this.result, this.anchorCanvas, false)
                : this;
        }
    }

    private record RuntimeWidgetHit(WidgetRenderResult result, WidgetCanvas anchorCanvas) {}
}
