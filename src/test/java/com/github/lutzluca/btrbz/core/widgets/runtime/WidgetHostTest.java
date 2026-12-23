package com.github.lutzluca.btrbz.core.widgets.runtime;

import com.github.lutzluca.btrbz.cache.CacheDependencies;
import com.github.lutzluca.btrbz.cache.CacheToken;
import com.github.lutzluca.btrbz.core.runtime.Activation;
import com.github.lutzluca.btrbz.core.runtime.FeatureRuntime;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.widgets.WidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.WidgetId;
import com.github.lutzluca.btrbz.core.widgets.WidgetPreview;
import com.github.lutzluca.btrbz.core.widgets.WidgetView;
import com.github.lutzluca.btrbz.core.widgets.cache.WidgetDataSource;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetConfigHandle;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetFrameConfig;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetStateStore;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetsConfig;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetCanvas;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetPlacement;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("WidgetHost preparation and action dispatch")
final class WidgetHostTest {

    @Test
    void preparedCacheHitSkipsSnapshotUpdateAndLayoutUntilInvalidated() {
        var harness = new Harness();
        var canvas = new WidgetCanvas(0, 0, 400, 300);
        var options = WidgetHostOptions.runtime(true);

        var first = harness.host.prepareFrame(canvas, options, null);
        Assertions.assertEquals(1, first.size());
        Assertions.assertEquals(1, harness.snapshotCalls.get());
        Assertions.assertEquals(1, harness.updateCalls.get());
        Assertions.assertEquals(1, harness.layoutCalls.get());

        // Identical frame hits prepared cache without invoking source, update, or layout again.
        var second = harness.host.prepareFrame(canvas, options, null);
        Assertions.assertEquals(1, second.size());
        Assertions.assertEquals(1, harness.snapshotCalls.get());
        Assertions.assertEquals(1, harness.updateCalls.get());
        Assertions.assertEquals(1, harness.layoutCalls.get());

        // Dependency token invalidation misses and re-prepares once.
        harness.dataToken.invalidate("market updated");
        harness.host.prepareFrame(canvas, options, null);
        Assertions.assertEquals(2, harness.snapshotCalls.get());
        Assertions.assertEquals(2, harness.updateCalls.get());
        Assertions.assertEquals(2, harness.layoutCalls.get());

        // Hidden-to-visible transition invalidates cleanly and produces results again.
        harness.visible.set(false);
        harness.dataToken.invalidate("became hidden");
        Assertions.assertTrue(harness.host.prepareFrame(canvas, options, null).isEmpty());
        Assertions.assertEquals(3, harness.snapshotCalls.get());

        harness.visible.set(true);
        harness.dataToken.invalidate("became visible");
        Assertions.assertEquals(1, harness.host.prepareFrame(canvas, options, null).size());
        Assertions.assertEquals(4, harness.snapshotCalls.get());
    }

    @Test
    void actionDispatchRejectsStaleGenerationDependencySessionAndInactiveState() {
        var harness = new Harness();
        var canvas = new WidgetCanvas(0, 0, 400, 300);
        var options = WidgetHostOptions.runtime(true);

        harness.host.prepareFrame(canvas, options, null);
        var firstCallback = harness.lastActions.get();
        Assertions.assertNotNull(firstCallback);

        // Fresh action succeeds.
        firstCallback.accept("valid");
        Assertions.assertEquals(List.of("valid"), harness.handledActions);

        // Changing a dependency invalidates the previously prepared action callback.
        harness.dataToken.invalidate("stale dependency");
        firstCallback.accept("stale-dep");
        Assertions.assertEquals(List.of("valid"), harness.handledActions);

        // Re-preparing mints a new generation; old callback remains rejected, new one works.
        harness.host.prepareFrame(canvas, options, null);
        var secondCallback = harness.lastActions.get();
        firstCallback.accept("stale-gen");
        secondCallback.accept("fresh-gen");
        Assertions.assertEquals(List.of("valid", "fresh-gen"), harness.handledActions);

        // Session change rejects actions prepared for the earlier session.
        harness.session.set(session(2, 1, false));
        secondCallback.accept("stale-session");
        Assertions.assertEquals(List.of("valid", "fresh-gen"), harness.handledActions);

        // Re-prepare for session 2, then deactivate runtime: inactive runtime blocks actions.
        harness.host.prepareFrame(canvas, options, null);
        var thirdCallback = harness.lastActions.get();
        harness.runtime.deactivate();
        thirdCallback.accept("inactive");
        Assertions.assertEquals(List.of("valid", "fresh-gen"), harness.handledActions);
    }

    @Test
    void detachedAndPreviewActionsRemainInert() {
        var harness = new Harness();
        var canvas = new WidgetCanvas(0, 0, 400, 300);

        harness.host.prepareFrame(canvas, WidgetHostOptions.runtime(true), null);
        var liveCallback = harness.lastActions.get();
        harness.host.dispose();
        Assertions.assertEquals(1, harness.closeCalls.get());
        liveCallback.accept("after-dispose");
        Assertions.assertTrue(harness.handledActions.isEmpty());

        harness.lastActions.set(null);
        var previewHost = WidgetHost.preview(List.of(harness.definition), harness.stateStore, harness.runtime);
        var previewResults = previewHost.prepareFrame(
            canvas, WidgetHostOptions.management(harness.id, Set.of(harness.id), Map.of()), null);
        Assertions.assertEquals(1, previewResults.size());
        var previewCallback = harness.lastActions.get();
        Assertions.assertNotNull(previewCallback);
        Assertions.assertNotSame(liveCallback, previewCallback);
        previewCallback.accept("preview-click");
        Assertions.assertTrue(harness.handledActions.isEmpty());
    }

    @Test
    void resolvesDistinctMultiProfilePlacementsForDefaultAndSignSessions() {
        var harness = new Harness();
        var canvas = new WidgetCanvas(0, 0, 400, 300);
        var options = WidgetHostOptions.runtime(true);
        harness.stateStore.setPlacement(harness.definition, "default", WidgetPlacement.topLeft(0.1, 0.1), false);
        harness.stateStore.setPlacement(harness.definition, "sign", WidgetPlacement.topLeft(0.6, 0.5), false);

        harness.session.set(session(1, 1, false));
        var containerResult = harness.host.prepareFrame(canvas, options, null).getFirst();
        Assertions.assertEquals("default", containerResult.placementProfile());

        harness.session.set(session(2, 1, true));
        var signResult = harness.host.prepareFrame(canvas, options, null).getFirst();
        Assertions.assertEquals("sign", signResult.placementProfile());
        Assertions.assertNotEquals(containerResult.bounds(), signResult.bounds());
    }

    private static WidgetSession session(long id, long contextRevision, boolean sign) {
        return new WidgetSession(
            id, false, sign,
            Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), contextRevision);
    }

    private static final class Harness {
        private final WidgetId id = WidgetId.parse("btrbz:test_host_widget");
        private final CacheToken dataToken = CacheToken.named("test.widget.data");
        private final AtomicBoolean visible = new AtomicBoolean(true);
        private final AtomicInteger snapshotCalls = new AtomicInteger();
        private final AtomicInteger updateCalls = new AtomicInteger();
        private final AtomicInteger layoutCalls = new AtomicInteger();
        private final AtomicInteger closeCalls = new AtomicInteger();
        private final AtomicReference<Consumer<String>> lastActions = new AtomicReference<>();
        private final List<String> handledActions = new ArrayList<>();
        private final AtomicReference<WidgetSession> session = new AtomicReference<>(session(1, 1, false));
        private final FeatureRuntime runtime;
        private final WidgetStateStore stateStore;
        private final WidgetDefinition<String, WidgetFrameConfig, String> definition;
        private final WidgetHost host;

        private Harness() {
            var activation = new Activation(() -> true, () -> true, _ -> {});
            this.runtime = new FeatureRuntime(
                activation,
                new com.github.lutzluca.btrbz.data.BazaarData(),
                () -> {}, () -> {}, () -> {}, () -> {});
            this.runtime.activate();

            var frame = new WidgetFrameConfig(WidgetPlacement.topLeft(0, 0));
            this.stateStore = new WidgetStateStore(WidgetsConfig::new, () -> {}, () -> 0xAA000000, () -> 1.0);
            var handle = new WidgetConfigHandle<>(
                this.id,
                () -> frame,
                () -> new WidgetFrameConfig(WidgetPlacement.topLeft(0, 0)),
                value -> value,
                (_, _) -> {});

            this.definition = WidgetDefinition.<String, WidgetFrameConfig, String>builder(this.id, "Test Host Widget")
                .config(handle)
                .supports(_ -> true)
                .visibility((_, _, _) -> this.visible.get())
                .data(new WidgetDataSource<>() {
                    @Override
                    public CacheDependencies cacheDependencies() {
                        return CacheDependencies.of(Harness.this.dataToken);
                    }

                    @Override
                    public String snapshot(WidgetSession current) {
                        Harness.this.snapshotCalls.incrementAndGet();
                        return "snapshot-" + current.id();
                    }
                })
                .cachePrepared()
                .preview(() -> new WidgetPreview<>("preview", session(99, 1, false), "default"))
                .viewFactory(() -> new WidgetView<>() {
                    private final UiFlow root = UiFlow.vertical(UiSizing.fixed(80), UiSizing.fixed(24));

                    @Override
                    public UiNode root() {
                        return this.root;
                    }

                    @Override
                    public void update(
                        String data,
                        WidgetFrameConfig config,
                        WidgetSession current,
                        Consumer<String> actions
                    ) {
                        Harness.this.updateCalls.incrementAndGet();
                        Harness.this.lastActions.set(actions);
                    }

                    @Override
                    public void updateLayout(com.github.lutzluca.btrbz.core.ui.kit.UiSize available) {
                        Harness.this.layoutCalls.incrementAndGet();
                    }

                    @Override
                    public void close() {
                        Harness.this.closeCalls.incrementAndGet();
                    }
                })
                .actionHandler((action, _) -> this.handledActions.add(action))
                .placementProfile("sign", "Sign")
                .minSize(40, 20)
                .build();

            this.host = WidgetHost.runtime(
                List.of(this.definition),
                this.stateStore,
                _ -> this.session.get(),
                new HashMap<>(),
                false,
                this.runtime);
        }
    }
}
