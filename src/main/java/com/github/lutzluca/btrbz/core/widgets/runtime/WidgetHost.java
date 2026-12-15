package com.github.lutzluca.btrbz.core.widgets.runtime;

import com.github.lutzluca.btrbz.cache.CacheDependencies;
import com.github.lutzluca.btrbz.cache.CacheRevisions;
import com.github.lutzluca.btrbz.core.runtime.FeatureRuntime;
import com.github.lutzluca.btrbz.core.ui.TextRenderRevision;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.kit.UiHost;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiSize;
import com.github.lutzluca.btrbz.core.widgets.ScrollOffsetView;
import com.github.lutzluca.btrbz.core.widgets.WidgetActionHandler;
import com.github.lutzluca.btrbz.core.widgets.WidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.WidgetId;
import com.github.lutzluca.btrbz.core.widgets.WidgetPreview;
import com.github.lutzluca.btrbz.core.widgets.WidgetView;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetStateStore;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetBounds;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetCanvas;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetPlacement;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetScaleResolver;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSessionProvider;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetCanvasComponent;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetChrome;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetSlotComponent;
import com.github.lutzluca.btrbz.utils.GameUtils;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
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

    private final @Nullable WidgetSessionProvider sessionProvider;
    private @Nullable Map<WidgetId, WidgetPreview<?>> capturedPreviews;
    private final @Nullable Map<WidgetId, Double> scrollOffsets;

    private final Map<WidgetId, MountedWidget> mounted = new LinkedHashMap<>();
    private long textRevision = TextRenderRevision.current();

    private final Set<Integer> capturedMouseButtons = new HashSet<>();

    private @Nullable UiHost<WidgetCanvasComponent> uiHost;
    private List<RuntimeWidgetHit> runtimeWidgetHits = List.of();
    private @Nullable RuntimePlacementDrag runtimePlacementDrag;

    private WidgetHost(
        List<WidgetDefinition<?, ?, ?>> definitions,
        WidgetStateStore stateStore,
        boolean runtime,
        boolean runtimePlacementDragging,
        @Nullable WidgetSessionProvider sessionProvider,
        @Nullable Map<WidgetId, WidgetPreview<?>> capturedPreviews,
        @Nullable Map<WidgetId, Double> scrollOffsets,
        FeatureRuntime features
    ) {
        this.definitions = List.copyOf(definitions);
        this.stateStore = stateStore;
        this.runtime = runtime;
        this.runtimePlacementDragging = runtimePlacementDragging;
        this.features = Objects.requireNonNull(features, "features");

        this.sessionProvider = sessionProvider;
        this.capturedPreviews = capturedPreviews == null ? null : Map.copyOf(capturedPreviews);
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
        return new WidgetHost(
            definitions, stateStore, true, placementDragging, sessionProvider, null, scrollOffsets, features);
    }

    public static WidgetHost preview(
        List<WidgetDefinition<?, ?, ?>> definitions,
        WidgetStateStore stateStore,
        FeatureRuntime features
    ) {
        return new WidgetHost(definitions, stateStore, false, false, null, null, null, features);
    }

    public static WidgetHost preview(
        List<WidgetDefinition<?, ?, ?>> definitions,
        WidgetStateStore stateStore,
        Map<WidgetId, WidgetPreview<?>> capturedPreviews,
        FeatureRuntime features
    ) {
        return new WidgetHost(definitions, stateStore, false, false, null, capturedPreviews, null, features);
    }

    public void discardCapturedPreviews() {
        this.capturedPreviews = null;
        this.dispose();
    }

    public List<WidgetRenderResult> render(
        GuiGraphicsExtractor graphics,
        int mouseX,
        int mouseY,
        float partialTicks,
        WidgetCanvas canvas,
        WidgetHostOptions options,
        @Nullable Screen screen
    ) {
        if (this.runtime && !this.features.isActive()) {
            return List.of();
        }
        // Retained labels and wrapped tooltips must also be recreated when font resources change.
        if (this.textRevision != TextRenderRevision.current()) {
            this.dispose();
            this.textRevision = TextRenderRevision.current();
        }
        this.ensureHost();

        WidgetSession runtimeSession = this.runtime ? this.currentSession(screen) : null;

        var attached = new HashSet<WidgetId>();
        var orderedSlots = new ArrayList<WidgetSlotComponent>();
        var results = new ArrayList<WidgetRenderResult>();
        var hits = new ArrayList<RuntimeWidgetHit>();
        boolean geometryChanged = false;

        for (var definition : this.definitions) {
            boolean requested = options.shouldRender(definition.getId(), definition.frame().enabled);

            if (!requested || this.runtime && !definition.supports(runtimeSession)) {
                continue;
            }

            var prepared = this.prepare(definition, canvas, options, runtimeSession);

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
        this.runtimeWidgetHits = List.copyOf(hits);

        this.uiHost.root().synchronizeSlots(orderedSlots, geometryChanged);
        this.uiHost.moveAndResize(canvas.x(), canvas.y(), canvas.width(), canvas.height());
        this.uiHost.render(graphics, mouseX, mouseY, partialTicks);

        if (options.allowTooltips() && this.runtimePlacementDrag == null) {
            this.uiHost.renderTooltip(graphics, mouseX, mouseY);
        }

        return List.copyOf(results);
    }

    public void dispose() {
        this.detachMissing(Set.of());
        this.capturedMouseButtons.clear();
        this.runtimeWidgetHits = List.of();
        this.runtimePlacementDrag = null;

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
        if (!this.acceptsInput()) {
            return false;
        }

        if (this.canBeginRuntimePlacementDrag(click)) {
            var hit = this.runtimeHitAt(click.x(), click.y());

            if (hit != null) {
                var result = hit.result();

                this.runtimePlacementDrag = new RuntimePlacementDrag(
                    result.definition(), result.placementProfile(), hit.anchorCanvas(),
                    click.x() - result.bounds().x(), click.y() - result.bounds().y(),
                    result.bounds().width(), result.bounds().height(), click.button());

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
            return false;
        }
        if (this.runtimePlacementDrag != null && this.runtimePlacementDrag.button() == click.button()) {
            this.updateRuntimePlacement(click.x(), click.y());
            this.runtimePlacementDrag = null;
            this.capturedMouseButtons.remove(click.button());
            this.stateStore.save();
            return true;
        }

        boolean captured = this.capturedMouseButtons.remove(click.button());

        return this.uiHost == null ? captured : this.uiHost.mouseReleased(click) || captured;
    }

    public boolean mouseDragged(MouseButtonEvent click, double deltaX, double deltaY) {
        if (!this.acceptsInput()) {
            return false;
        }
        if (this.runtimePlacementDrag != null && this.runtimePlacementDrag.button() == click.button()) {
            this.updateRuntimePlacement(click.x(), click.y());
            return true;
        }

        boolean captured = this.capturedMouseButtons.contains(click.button());

        return this.uiHost == null ? captured : this.uiHost.mouseDragged(click, deltaX, deltaY) || captured;
    }

    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        return this.acceptsInput() && this.uiHost.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    public boolean keyPressed(KeyEvent input) {
        return this.acceptsInput() && this.uiHost.keyPressed(input);
    }

    private boolean acceptsInput() {
        return this.uiHost != null && (!this.runtime || this.features.isActive());
    }

    private void ensureHost() {
        if (this.uiHost == null) {
            this.uiHost = new UiHost<>(new WidgetCanvasComponent(), 0, 0, 1, 1)
                .tooltipDelayMillis(TOOLTIP_DELAY_MILLIS);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private @Nullable PreparedWidget prepare(
        WidgetDefinition definition,
        WidgetCanvas screenCanvas,
        WidgetHostOptions options,
        @Nullable WidgetSession runtimeSession
    ) {
        try {
            var mountedWidget = this.mounted.computeIfAbsent(
                definition.getId(), _ -> this.mount(definition));

            WidgetPreview preview = null;

            if (!this.runtime) {
                var cachedPreview = mountedWidget.previewCache;

                if (cachedPreview != null
                    && CacheRevisions.match(cachedPreview.revisions(), mountedWidget.dependencies)) {
                    preview = cachedPreview.preview();
                } else {
                    preview = this.preview(definition);
                    mountedWidget.previewCache = new PreviewCacheEntry(
                        CacheRevisions.capture(mountedWidget.dependencies), preview);
                }
            }

            WidgetSession session = this.runtime ? runtimeSession : preview.session();

            String initialProfile = this.runtime
                ? definition.placementProfile(session)
                : preview.placementProfile();
            String profile = options.placementProfile(definition, initialProfile);

            var cached = mountedWidget.preparedCache;
            boolean preparedCaching = definition.isPreparedCacheEnabled();

            if (preparedCaching && cached != null
                && cached.stamp().matches(
                    session, screenCanvas, options, profile, mountedWidget.dependencies)) {
                return cached.prepared().withoutGeometryChange();
            }

            if (preparedCaching && log.isTraceEnabled()) {
                log.trace("Widget {} prepared-cache miss: {}", definition.getId(), cached == null
                    ? List.of(WidgetCacheMissCause.direct("cold cache"))
                    : cached.stamp().missCauses(session, screenCanvas, options, profile, mountedWidget.dependencies));
            }

            Object data = this.runtime ? definition.getDataSource().snapshot(session) : preview.data();
            Object config = definition.config();
            long generation = mountedWidget.generation + 1;

            Consumer actions = this.runtime
                ? action -> this.dispatch(mountedWidget, generation, action)
                : _ -> {};

            ((WidgetView) mountedWidget.view()).update(data, config, session, actions);

            boolean visible = !this.runtime || definition.getVisibility().test(data, config, session);
            var anchorCanvas = screenCanvas;

            if (!visible) {
                boolean changed = mountedWidget.slot().update(
                    this.stateStore.backgroundColor(definition),
                    mountedWidget.slot().localBounds(), 1, 1, 1,
                    options.isSelected(definition), options.drawManagementOverlay(), false);

                var prepared = new PreparedWidget(mountedWidget, null, anchorCanvas, changed);

                this.publishPreparation(
                    mountedWidget, preparedCaching, session, screenCanvas, options,
                    profile, generation, prepared);
                return prepared;
            }

            double minimumScale = WidgetScaleResolver.MIN_SCALE;
            double requestedScale = Math.max(this.stateStore.requestedScale(definition), minimumScale);
            double scale = WidgetScaleResolver.fitToCanvas(
                requestedScale, minimumScale, anchorCanvas.width(), anchorCanvas.height(),
                definition.getMinWidth(), definition.getMinHeight());

            var component = mountedWidget.component();

            var availableSpace = UiSize.of(
                Math.max(1, (int) Math.floor(anchorCanvas.width() / scale)),
                Math.max(1, (int) Math.floor(anchorCanvas.height() / scale)));
            ((WidgetView) mountedWidget.view()).updateLayout(WidgetChrome.contentSpace(availableSpace));
            var measured = component.measure(availableSpace);

            int logicalWidth = Math.max(definition.getMinWidth(), measured.width());
            int logicalHeight = Math.max(definition.getMinHeight(), measured.height());

            scale = WidgetScaleResolver.fitToCanvas(
                requestedScale, minimumScale, anchorCanvas.width(), anchorCanvas.height(),
                logicalWidth, logicalHeight);

            if (!WidgetScaleResolver.fitsCanvas(
                scale, anchorCanvas.width(), anchorCanvas.height(), logicalWidth, logicalHeight)) {
                mountedWidget.clearPreparation();
                return null;
            }

            int scaledWidth = Math.max(1, (int) Math.ceil(logicalWidth * scale));
            int scaledHeight = Math.max(1, (int) Math.ceil(logicalHeight * scale));

            var resolved = this.stateStore.placement(definition, profile).resolve(
                anchorCanvas.width(), anchorCanvas.height(), scaledWidth, scaledHeight);

            var localBounds = new WidgetBounds(
                anchorCanvas.x() - screenCanvas.x() + resolved.x(),
                anchorCanvas.y() - screenCanvas.y() + resolved.y(),
                resolved.width(), resolved.height());

            boolean changed = mountedWidget.slot().update(
                this.stateStore.backgroundColor(definition),
                localBounds, logicalWidth, logicalHeight, scale,
                options.isSelected(definition), options.drawManagementOverlay(), true);

            var result = new WidgetRenderResult(
                definition, profile,
                new WidgetBounds(
                    screenCanvas.x() + localBounds.x(), screenCanvas.y() + localBounds.y(),
                    localBounds.width(), localBounds.height()),
                logicalWidth, logicalHeight, scale);

            var prepared = new PreparedWidget(mountedWidget, result, anchorCanvas, changed);

            this.publishPreparation(
                mountedWidget, preparedCaching, session, screenCanvas, options,
                profile, generation, prepared);
            return prepared;
        } catch (Exception exception) {
            log.warn("Widget {} failed during retained update", definition.getId(), exception);
            this.detach(definition.getId());
            return null;
        }
    }

    private void publishPreparation(
        MountedWidget mountedWidget,
        boolean preparedCaching,
        WidgetSession session,
        WidgetCanvas canvas,
        WidgetHostOptions options,
        String placementProfile,
        long generation,
        PreparedWidget prepared
    ) {
        CacheRevisions.Snapshot revisions = CacheRevisions.capture(mountedWidget.dependencies);

        mountedWidget.generation = generation;
        mountedWidget.preparedSessionId = session.id();
        mountedWidget.preparedSessionContextRevision = session.contextRevision();
        mountedWidget.preparedDependencyRevisions = revisions;

        mountedWidget.preparedCache = preparedCaching
            ? new PreparedCacheEntry(
                new PreparedCacheStamp(
                    session.id(), session.contextRevision(),
                    canvas.x(), canvas.y(), canvas.width(), canvas.height(), options,
                    placementProfile, revisions, TextRenderRevision.current()),
                prepared)
            : null;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private WidgetPreview preview(WidgetDefinition definition) {
        return (WidgetPreview) WidgetPreviewResolver.resolve(
            definition.getId(), this.capturedPreviews, definition.getPreview());
    }

    @SuppressWarnings({"rawtypes"})
    private MountedWidget mount(WidgetDefinition definition) {
        WidgetView view = (WidgetView) definition.getViewFactory().get();

        if (this.scrollOffsets != null && view instanceof ScrollOffsetView scrollView) {
            scrollView.scrollOffset(this.scrollOffsets.getOrDefault(definition.getId(), 0.0));
        }

        var component = WidgetChrome.wrap(view.root());
        var slot = new WidgetSlotComponent(
            definition.getId(), component, this.stateStore.backgroundColor(definition),
            new WidgetBounds(0, 0, 1, 1), 1, 1, 1, false, false);

        CacheDependencies frameDependencies = CacheDependencies.of(
            UiStyles.appearanceChanges(),
            this.stateStore.frameChanges(definition.getId()),
            this.stateStore.globalFrameChanges(),
            definition.getConfigHandle().contentChanges());

        CacheDependencies dependencies = this.runtime
            ? definition.getCacheDependencies().and(frameDependencies)
            : frameDependencies;

        return new MountedWidget(definition, view, component, slot, dependencies);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void dispatch(MountedWidget mountedWidget, long generation, Object action) {
        if (!this.features.isActive() || generation != mountedWidget.generation
            || !CacheRevisions.match(
                mountedWidget.preparedDependencyRevisions, mountedWidget.dependencies)) {
            return;
        }

        var current = this.currentSession(GameUtils.screen());

        if (mountedWidget.preparedSessionId != current.id()
            || mountedWidget.preparedSessionContextRevision != current.contextRevision()) {
            return;
        }

        try {
            ((WidgetActionHandler) mountedWidget.definition.getActionHandler())
                .handle(action, current);
        } catch (Exception exception) {
            log.warn("Widget action failed for {}", mountedWidget.definition.getId(), exception);
        }
    }

    private void detachMissing(Set<WidgetId> attached) {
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

    private boolean canBeginRuntimePlacementDrag(MouseButtonEvent click) {
        return this.runtimePlacementDragging
            && this.stateStore.runtimeDragging()
            && click.button() == InputConstants.MOUSE_BUTTON_LEFT
            && click.hasAltDown();
    }

    private void updateRuntimePlacement(double mouseX, double mouseY) {
        var drag = this.runtimePlacementDrag;

        if (drag == null) {
            return;
        }

        int x = (int) Math.round(mouseX - drag.pointerOffsetX() - drag.anchorCanvas().x());
        int y = (int) Math.round(mouseY - drag.pointerOffsetY() - drag.anchorCanvas().y());

        this.stateStore.setPlacement(
            drag.definition(), drag.placementProfile(),
            WidgetPlacement.fromAbsolute(
                x, y, drag.anchorCanvas().width(), drag.anchorCanvas().height(),
                drag.scaledWidth(), drag.scaledHeight()),
            false);
    }

    private static final class MountedWidget {
        private final WidgetDefinition<?, ?, ?> definition;
        private final WidgetView<?, ?, ?> view;
        private final UiNode component;
        private final WidgetSlotComponent slot;

        private final CacheDependencies dependencies;
        private @Nullable PreparedCacheEntry preparedCache;
        private @Nullable PreviewCacheEntry previewCache;

        private CacheRevisions.Snapshot preparedDependencyRevisions = CacheRevisions.capture(CacheDependencies.none());
        private long preparedSessionId = Long.MIN_VALUE;
        private long preparedSessionContextRevision = Long.MIN_VALUE;
        private long generation;

        private MountedWidget(
            WidgetDefinition<?, ?, ?> definition,
            WidgetView<?, ?, ?> view,
            UiNode component,
            WidgetSlotComponent slot,
            CacheDependencies dependencies
        ) {
            this.definition = definition;
            this.view = view;
            this.component = component;
            this.slot = slot;

            this.dependencies = dependencies;
        }

        private WidgetView<?, ?, ?> view() {
            return this.view;
        }

        private UiNode component() {
            return this.component;
        }

        private WidgetSlotComponent slot() {
            return this.slot;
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

    private record PreviewCacheEntry(CacheRevisions.Snapshot revisions, WidgetPreview<?> preview) {}

    private record PreparedWidget(
        MountedWidget mounted,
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

    private record RuntimePlacementDrag(
        WidgetDefinition<?, ?, ?> definition,
        String placementProfile,
        WidgetCanvas anchorCanvas,
        double pointerOffsetX,
        double pointerOffsetY,
        int scaledWidth,
        int scaledHeight,
        int button
    ) {}
}
