package com.github.lutzluca.btrbz.data.conversions;

import com.github.lutzluca.btrbz.ManualScheduledExecutor;
import com.github.lutzluca.btrbz.data.ConversionEvent;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class ConversionIndexServiceTest {

    @Nested
    @DisplayName("apply boundary")
    class ApplyBoundary {

        @Test
        void appliesDerivedEntriesWithoutRewritingThem() {
            var rawIndex = new ConversionIndex(
                ConversionIndex.SCHEMA_VERSION,
                "now",
                null,
                Map.of(
                    "ENCHANTMENT_HECATOMB_10", new ConversionProductEntry(
                        "Custom Fallback",
                        new ProductNameSource.Derived())));

            var service = new ConversionIndexService(rawIndex);

            var index = service.currentIndex();
            Assertions.assertEquals("Custom Fallback",
                index.product("ENCHANTMENT_HECATOMB_10").orElseThrow().strippedName());
        }

        @Test
        void initialLoadDoesNotOverwriteActiveRemoteRefresh() {
            var service = new ConversionIndexService();
            var remoteIndex = new ConversionIndex(
                ConversionIndex.SCHEMA_VERSION,
                "remote",
                "commit-remote",
                Map.of("REMOTE_ITEM",
                    new ConversionProductEntry("Remote Item", new ProductNameSource.Neu("REMOTE_ITEM"))));
            var bundledIndex = new ConversionIndex(
                ConversionIndex.SCHEMA_VERSION,
                "bundled",
                "commit-bundled",
                Map.of("BUNDLED_ITEM",
                    new ConversionProductEntry("Bundled Item", new ProductNameSource.Neu("BUNDLED_ITEM"))));

            service.applyRemoteRefresh(
                new ConversionIndexService.RemoteRefreshResult(remoteIndex, true, Optional.empty()),
                false);
            Assertions.assertEquals(ConversionStatus.IndexLoadSource.RemoteRefresh,
                service.status().activeLoadSource());
            Assertions.assertSame(remoteIndex, service.currentIndex());

            service.applyInitialLoadResult(new ConversionIndexService.InitialLoadOutcome.Loaded(
                new ConversionLoader.LoadResult(bundledIndex, ConversionStatus.IndexLoadSource.BundledSeed)));
            Assertions.assertEquals(ConversionStatus.IndexLoadSource.RemoteRefresh,
                service.status().activeLoadSource());
            Assertions.assertSame(remoteIndex, service.currentIndex());

            service.applyInitialLoadResult(
                new ConversionIndexService.InitialLoadOutcome.Failed(new IOException("seed missing")));
            Assertions.assertEquals(ConversionStatus.IndexLoadSource.RemoteRefresh,
                service.status().activeLoadSource());
            Assertions.assertSame(remoteIndex, service.currentIndex());
        }

        @Test
        void loadsBundledSeedFromClasspathWithoutMinecraftClient() throws IOException {
            var loaded = ConversionLoader.loadFromBundledSeed();
            Assertions.assertFalse(loaded.isEmpty());
        }

        @Test
        void persistFailureKeepsRefreshedIndexActiveAndEmitsPersistFailureEvent() {
            var service = new ConversionIndexService();
            var events = new ArrayList<ConversionEvent>();
            service.addConversionEventListener(events::add);
            var refreshed = new ConversionIndex(
                ConversionIndex.SCHEMA_VERSION,
                "now",
                "commit-1",
                Map.of("TEST_ITEM", new ConversionProductEntry("Test Item", new ProductNameSource.Neu("TEST_ITEM"))));
            var persistFailure = new ConversionRefreshException(
                ConversionRefreshException.Phase.Persist,
                "disk full");

            service.applyRemoteRefresh(
                new ConversionIndexService.RemoteRefreshResult(refreshed, true, Optional.of(persistFailure)),
                true);

            Assertions.assertSame(refreshed, service.currentIndex());
            Assertions.assertEquals(ConversionStatus.IndexLoadSource.RemoteRefresh,
                service.status().activeLoadSource());
            Assertions.assertEquals(Optional.of(persistFailure), service.status().lastFailure());
            Assertions.assertEquals(1, events.size());
            Assertions.assertEquals(ConversionEvent.Kind.PersistFailure, events.getFirst().kind());
            Assertions.assertTrue(events.getFirst().manual());
        }

        @Test
        void partialAndUnchangedRemoteRefreshesEmitExpectedEventsAndPreserveRevision() {
            var initial = new ConversionIndex(
                ConversionIndex.SCHEMA_VERSION,
                "initial",
                "commit-0",
                Map.of("ITEM_A", new ConversionProductEntry("Item A", new ProductNameSource.Neu("ITEM_A"))));
            var service = new ConversionIndexService(initial);
            var events = new ArrayList<ConversionEvent>();
            service.addConversionEventListener(events::add);

            long revisionBefore = service.changes().revision();
            service.applyRemoteRefresh(
                new ConversionIndexService.RemoteRefreshResult(initial, false, Optional.empty()),
                false);
            Assertions.assertSame(initial, service.currentIndex());
            Assertions.assertEquals(revisionBefore, service.changes().revision());
            Assertions.assertEquals(ConversionEvent.Kind.RefreshSuccess, events.getLast().kind());
            Assertions.assertFalse(events.getLast().manual());
            Assertions.assertFalse(events.getLast().changed());
            Assertions.assertEquals("", events.getLast().message());

            service.applyRemoteRefresh(
                new ConversionIndexService.RemoteRefreshResult(initial, false, Optional.empty()),
                true);
            Assertions.assertSame(initial, service.currentIndex());
            Assertions.assertEquals(revisionBefore, service.changes().revision());
            Assertions.assertEquals(ConversionEvent.Kind.RefreshSuccess, events.getLast().kind());
            Assertions.assertTrue(events.getLast().manual());
            Assertions.assertFalse(events.getLast().changed());
            Assertions.assertEquals("", events.getLast().message());

            var updated = new ConversionIndex(
                ConversionIndex.SCHEMA_VERSION,
                "updated",
                "commit-1",
                Map.of("ITEM_A", new ConversionProductEntry("Item A", new ProductNameSource.Neu("ITEM_A"))));
            service.applyRemoteRefresh(
                new ConversionIndexService.RemoteRefreshResult(updated, true, Optional.empty()),
                true);
            Assertions.assertSame(updated, service.currentIndex());
            Assertions.assertTrue(service.changes().revision() > revisionBefore);
            Assertions.assertEquals(ConversionEvent.Kind.RefreshSuccess, events.getLast().kind());
            Assertions.assertTrue(events.getLast().manual());
            Assertions.assertTrue(events.getLast().changed());
            Assertions.assertEquals("", events.getLast().message());

            var partial = new ConversionIndex(
                ConversionIndex.SCHEMA_VERSION,
                RemoteNeuConversionIndexBuilder.BUILDER_VERSION,
                "partial",
                "commit-2",
                Map.of("ITEM_A", new ConversionProductEntry("Item A", new ProductNameSource.Neu("ITEM_A"))),
                Set.of("MISSING_ONE", "MISSING_TWO"),
                Set.of());
            service.applyRemoteRefresh(
                new ConversionIndexService.RemoteRefreshResult(partial, true, Optional.empty()),
                true);
            Assertions.assertSame(partial, service.currentIndex());
            Assertions.assertTrue(service.changes().revision() > revisionBefore);
            Assertions.assertEquals(ConversionEvent.Kind.RefreshSuccess, events.getLast().kind());
            Assertions.assertTrue(events.getLast().changed());
            Assertions.assertTrue(events.getLast().message().contains("2 missing products"));
        }

        @Test
        void refreshFailurePreservesActiveIndexRevisionAndEmitsFailureEvent() {
            var initial = new ConversionIndex(
                ConversionIndex.SCHEMA_VERSION,
                "initial",
                "commit-0",
                Map.of("ITEM_A", new ConversionProductEntry("Item A", new ProductNameSource.Neu("ITEM_A"))));
            var service = new ConversionIndexService(initial);
            var events = new ArrayList<ConversionEvent>();
            service.addConversionEventListener(events::add);
            long revisionBefore = service.changes().revision();
            var failure = new ConversionRefreshException(ConversionRefreshException.Phase.NeuZip, "network error");

            service.handleRefreshFailure(failure, true);

            Assertions.assertSame(initial, service.currentIndex());
            Assertions.assertEquals(revisionBefore, service.changes().revision());
            Assertions.assertEquals(Optional.of(failure), service.status().lastFailure());
            Assertions.assertEquals(1, events.size());
            Assertions.assertEquals(ConversionEvent.Kind.RefreshFailure, events.getFirst().kind());
            Assertions.assertTrue(events.getFirst().manual());
        }

        @Test
        void recoversFromDroppedClientCallbackOnDisconnectWithoutStrandingRefreshes() {
            var ioExecutor = new ManualScheduledExecutor();
            var clientQueue = new ArrayDeque<Runnable>();
            var refreshCalls = new AtomicInteger();
            var loadedIndex = new ConversionIndex(
                ConversionIndex.SCHEMA_VERSION,
                "loaded",
                "commit-0",
                Map.of("ITEM_A", new ConversionProductEntry("Item A", new ProductNameSource.Neu("ITEM_A"))));
            var refreshedIndex = new ConversionIndex(
                ConversionIndex.SCHEMA_VERSION,
                "refreshed",
                "commit-1",
                Map.of("ITEM_B", new ConversionProductEntry("Item B", new ProductNameSource.Neu("ITEM_B"))));

            try (
                var service = new ConversionIndexService(
                    ConversionIndex.empty(),
                    ioExecutor,
                    clientQueue::add,
                    () -> new ConversionLoader.LoadResult(loadedIndex, ConversionStatus.IndexLoadSource.LocalCache),
                    (_, _) -> {
                        refreshCalls.incrementAndGet();
                        return new ConversionIndexService.RemoteRefreshResult(refreshedIndex, true, Optional.empty());
                    })
            ) {
                // Initial load completes on IO, then disconnect drops its queued client runnable.
                service.loadConversionIndex();
                ioExecutor.recordedTasks().get(0).run();
                Assertions.assertEquals(1, clientQueue.size());
                clientQueue.clear();
                Assertions.assertTrue(service.currentIndex().isEmpty());

                // Refresh drains stranded initial load and starts remote refresh.
                Assertions.assertTrue(service.refreshConversionIndex(true, false));
                Assertions.assertSame(loadedIndex, service.currentIndex());
                Assertions.assertTrue(service.status().refreshInFlight());

                // Remote refresh finishes on IO, then disconnect drops its queued client runnable.
                ioExecutor.recordedTasks().get(1).run();
                Assertions.assertEquals(1, clientQueue.size());
                Runnable staleCallback = clientQueue.remove();

                // Subsequent manual refresh drains the completed refresh first and is not rejected as stuck.
                Assertions.assertTrue(service.refreshConversionIndex(true, false));
                Assertions.assertSame(refreshedIndex, service.currentIndex());
                Assertions.assertTrue(service.status().refreshInFlight());

                // Older dropped callback must not clear the newly started in-flight refresh.
                staleCallback.run();
                Assertions.assertTrue(service.status().refreshInFlight());

                ioExecutor.recordedTasks().get(2).run();
                while (!clientQueue.isEmpty()) {
                    clientQueue.remove().run();
                }
                Assertions.assertFalse(service.status().refreshInFlight());
                Assertions.assertEquals(2, refreshCalls.get());
            }
        }
    }

    @Nested
    @DisplayName("product stack compatibility")
    class ProductStackCompatibility {

        @Test
        void acceptsStacksFromTheCurrentOrAnOlderDataVersion() {
            var stackData = new ProductStackData(4671, "{count:1,id:\"minecraft:diamond\"}");

            Assertions.assertTrue(ProductStackResolver.isCompatible(stackData, 4671));
            Assertions.assertTrue(ProductStackResolver.isCompatible(stackData, 4790));
        }

        @Test
        void rejectsStacksFromANewerDataVersion() {
            var stackData = new ProductStackData(4790, "{count:1,id:\"minecraft:diamond\"}");

            Assertions.assertFalse(ProductStackResolver.isCompatible(stackData, 4786));
        }
    }
}
