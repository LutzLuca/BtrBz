package com.github.lutzluca.btrbz.data.npc;

import com.github.lutzluca.btrbz.ManualScheduledExecutor;
import com.github.lutzluca.btrbz.data.BazaarTestFixtures;
import com.google.gson.stream.JsonReader;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.StringReader;
import java.net.Inet4Address;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NpcCatalogAndPricingTest {

    @TempDir
    Path tempDir;

    @Test
    void parsesHypixelItemsStreamIncludingFractionalPricesAndMuseumArmorSets() throws IOException {
        String json = """
            {
              "success": true,
              "lastUpdated": 1700000000000,
              "items": [
                {"id": "WHEAT", "name": "Wheat", "npc_sell_price": 2.5},
                {"id": "INK_SACK:3", "name": "Cocoa Beans", "npc_sell_price": 3},
                {"id": "NO_SELL_ITEM", "name": "Special Trophy", "soulbound": "SOLO"},
                {
                  "id": "LAPIS_ARMOR_HELMET",
                  "name": "Lapis Helmet",
                  "npc_sell_price": 410,
                  "museum_data": {"category": "MINING", "armor_set_donation_xp": {"LAPIS_ARMOR": 3}}
                },
                {
                  "id": "LAPIS_ARMOR_CHESTPLATE",
                  "name": "Lapis Chestplate",
                  "npc_sell_price": 620,
                  "museum_data": {"category": "MINING", "armor_set_donation_xp": {"LAPIS_ARMOR": 3}}
                },
                {
                  "id": "LAPIS_ARMOR_LEGGINGS",
                  "name": "Lapis Leggings",
                  "museum_data": {"category": "MINING", "armor_set_donation_xp": {"LAPIS_ARMOR": 3}}
                }
              ]
            }
            """;

        var fetchedAt = Instant.parse("2026-12-01T12:00:00Z");
        var catalog = HypixelItemsClient.parseStream(new JsonReader(new StringReader(json)), fetchedAt);

        Assertions.assertEquals(6, catalog.size());
        Assertions.assertEquals(2.5, catalog.itemById("WHEAT").orElseThrow().npcSellPrice());
        Assertions.assertNull(catalog.itemById("NO_SELL_ITEM").orElseThrow().npcSellPrice());
        // Safe NEU hyphen-digit normalization maps INK_SACK-3 -> INK_SACK:3.
        Assertions.assertEquals("INK_SACK:3", catalog.itemById("INK_SACK-3").orElseThrow().id());

        var set = catalog.armorSetByName("Lapis Armor").orElseThrow();
        Assertions.assertEquals("LAPIS_ARMOR", set.setId());
        Assertions.assertEquals(3, set.totalPieces());
        Assertions.assertEquals(2, set.pricedPieces());
        Assertions.assertFalse(set.hasAllPrices());
        Assertions.assertEquals(1_030.0, set.totalNpcSellPrice());
    }

    @Test
    void refreshesIndependentlyPersistsCacheAndRetriesDeterministically() {
        var now = new AtomicReference<>(Instant.parse("2026-12-01T12:00:00Z"));
        Clock fakeClock = new Clock() {
            @Override
            public ZoneOffset getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return now.get();
            }
        };
        var scheduler = new ManualScheduledExecutor();
        var clientQueue = new ArrayDeque<Runnable>();
        var running = new AtomicBoolean(true);
        var calls = new AtomicInteger();

        NpcPricingService.ItemsFetcher fetcher = instant -> {
            int attempt = calls.incrementAndGet();
            if (attempt == 1 || attempt == 3) {
                throw new IOException("temporary outage");
            }
            return new NpcItemCatalog(1234L, instant, Map.of(
                "WHEAT", new NpcItemMetadata("WHEAT", "Wheat", 2.5, null, null, null, null, Set.of())));
        };

        try (
            var service = new NpcPricingService(
                this.tempDir, fetcher, scheduler, clientQueue::add, fakeClock, running::get)
        ) {
            long rev0 = service.changes().revision();

            // First attempt fails, reports failure state, and schedules deterministic retry.
            Assertions.assertFalse(service.isRefreshInFlight());
            Assertions.assertTrue(service.refreshItemsNow());
            Assertions.assertTrue(service.isRefreshInFlight());
            Assertions.assertEquals(1, scheduler.recordedTasks().size());
            scheduler.recordedTasks().get(0).run();
            drainClient(clientQueue);
            Assertions.assertFalse(service.isRefreshInFlight());
            Assertions.assertEquals(1, calls.get());
            Assertions.assertTrue(service.items().isEmpty());
            Assertions.assertEquals(java.util.Optional.of("temporary outage"), service.lastFailure());
            Assertions.assertEquals(2, scheduler.recordedTasks().size());

            // Run retry timer -> queues second fetch -> succeeds, clears failure, publishes catalog, and writes cache.
            scheduler.recordedTasks().get(1).run();
            drainClient(clientQueue);
            Assertions.assertEquals(3, scheduler.recordedTasks().size());
            scheduler.recordedTasks().get(2).run();
            drainClient(clientQueue);
            Assertions.assertEquals(2, calls.get());
            Assertions.assertEquals(2.5, service.npcSellPrice("WHEAT").orElseThrow());
            Assertions.assertTrue(service.lastFailure().isEmpty());
            Assertions.assertTrue(service.changes().revision() > rev0);
            Assertions.assertFalse(service.isItemsStale());

            // Manual refresh failure while fresh retains the previous catalog and exposes lastFailure.
            Assertions.assertTrue(service.refreshItemsNow());
            scheduler.recordedTasks().get(4).run();
            drainClient(clientQueue);
            Assertions.assertEquals(3, calls.get());
            Assertions.assertEquals(2.5, service.npcSellPrice("WHEAT").orElseThrow());
            Assertions.assertEquals(java.util.Optional.of("temporary outage"), service.lastFailure());

            // Advances past 6-hour TTL -> becomes stale again.
            now.set(now.get().plusSeconds(6 * 3600));
            Assertions.assertTrue(service.isItemsStale());
        }

        // Reloading from disk in a fresh service during onSessionStarted restores fresh cache without network calls,
        // schedules a 6-hour freshness check, and refreshes automatically once TTL elapses.
        var reloadClock = new AtomicReference<>(Instant.parse("2026-12-01T13:00:00Z"));
        Clock reloadFakeClock = new Clock() {
            @Override
            public ZoneOffset getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return reloadClock.get();
            }
        };
        var reloadScheduler = new ManualScheduledExecutor();
        var reloadQueue = new ArrayDeque<Runnable>();
        var reloadRunning = new AtomicBoolean(true);
        var reloadFetches = new AtomicInteger();
        try (
            var reloaded = new NpcPricingService(
                this.tempDir, instant -> {
                    reloadFetches.incrementAndGet();
                    return new NpcItemCatalog(5678L, instant, Map.of(
                        "WHEAT", new NpcItemMetadata("WHEAT", "Wheat", 3.0, null, null, null, null, Set.of())));
                }, reloadScheduler, reloadQueue::add, reloadFakeClock, reloadRunning::get)
        ) {
            reloaded.onSessionStarted();
            // Only the cache-load IO task should be queued, not a network fetch.
            Assertions.assertEquals(1, reloadScheduler.recordedTasks().size());
            reloadScheduler.recordedTasks().get(0).run();
            drainClient(reloadQueue);
            Assertions.assertEquals(0, reloadFetches.get());
            Assertions.assertEquals(2.5, reloaded.npcSellPrice("WHEAT").orElseThrow());
            // Next freshness check is scheduled.
            Assertions.assertEquals(2, reloadScheduler.recordedTasks().size());

            // Advance past 6-hour expiry -> freshness check triggers network refresh.
            reloadClock.set(Instant.parse("2026-12-01T18:00:01Z"));
            reloadScheduler.recordedTasks().get(1).run();
            drainClient(reloadQueue);
            Assertions.assertEquals(3, reloadScheduler.recordedTasks().size());
            reloadScheduler.recordedTasks().get(2).run();
            drainClient(reloadQueue);
            Assertions.assertEquals(1, reloadFetches.get());
            Assertions.assertEquals(3.0, reloaded.npcSellPrice("WHEAT").orElseThrow());
        }
    }

    @Test
    void publishesFetchedCatalogEvenWhenCachePersistenceFailsAndSkipsRetryWhenSessionStops() throws IOException {
        // Use a regular file as cacheDir so persisting the cache file fails with IOException.
        Path unwritableDir = this.tempDir.resolve("not-a-dir");
        java.nio.file.Files.writeString(unwritableDir, "blocker");

        var scheduler = new ManualScheduledExecutor();
        var clientQueue = new ArrayDeque<Runnable>();
        var running = new AtomicBoolean(true);
        var calls = new AtomicInteger();

        try (
            var service = new NpcPricingService(
                unwritableDir,
                instant -> {
                    calls.incrementAndGet();
                    return new NpcItemCatalog(1L, instant, Map.of(
                        "CARROT_ITEM",
                        new NpcItemMetadata("CARROT_ITEM", "Carrot", 3.0, null, null, null, null, Set.of())));
                },
                scheduler,
                clientQueue::add,
                Clock.fixed(Instant.parse("2026-12-01T12:00:00Z"), ZoneOffset.UTC),
                running::get)
        ) {
            Assertions.assertTrue(service.refreshItemsNow());
            scheduler.recordedTasks().getFirst().run();
            drainClient(clientQueue);
            Assertions.assertEquals(1, calls.get());
            Assertions.assertEquals(3.0, service.npcSellPrice("CARROT_ITEM").orElseThrow());
        }

        // Scheduled retry must not fetch if the session has stopped before it runs.
        var retryScheduler = new ManualScheduledExecutor();
        var retryQueue = new ArrayDeque<Runnable>();
        var retryRunning = new AtomicBoolean(true);
        var retryCalls = new AtomicInteger();
        try (
            var retryService = new NpcPricingService(
                this.tempDir,
                _ -> {
                    retryCalls.incrementAndGet();
                    throw new IOException("offline");
                },
                retryScheduler,
                retryQueue::add,
                Clock.fixed(Instant.parse("2026-12-01T12:00:00Z"), ZoneOffset.UTC),
                retryRunning::get)
        ) {
            retryService.refreshItemsNow();
            retryScheduler.recordedTasks().get(0).run();
            drainClient(retryQueue);
            Assertions.assertEquals(1, retryCalls.get());
            Assertions.assertEquals(2, retryScheduler.recordedTasks().size());

            retryRunning.set(false);
            retryScheduler.recordedTasks().get(1).run();
            drainClient(retryQueue);
            Assertions.assertEquals(2, retryScheduler.recordedTasks().size());
            Assertions.assertEquals(1, retryCalls.get());
        }
    }

    @Test
    void rejectsTrailingJsonContentAndAvoidsArbitraryMultiSetArmorSelection() {
        String trailing = """
            {"success":true,"lastUpdated":1,"items":[{"id":"WHEAT","name":"Wheat","npc_sell_price":2.5}]} extra
            """;
        Assertions.assertThrows(IOException.class, () -> HypixelItemsClient.parseStream(
            new JsonReader(new StringReader(trailing)), Instant.EPOCH));

        var catalog = new NpcItemCatalog(1L, Instant.EPOCH, Map.of(
            "MULTI_HELMET", new NpcItemMetadata(
                "MULTI_HELMET", "Multi Helmet", 500.0, "HELMET", "RARE", null, "ARMOR",
                Set.of("SET_ALPHA", "SET_BETA")),
            "ALPHA_CHEST", new NpcItemMetadata(
                "ALPHA_CHEST", "Alpha Chestplate", 700.0, "CHESTPLATE", "RARE", null, "ARMOR",
                Set.of("SET_ALPHA"))));
        var scheduler = new ManualScheduledExecutor();
        try (
            var service = new NpcPricingService(
                this.tempDir, _ -> catalog, scheduler, Runnable::run,
                Clock.fixed(Instant.EPOCH, ZoneOffset.UTC), () -> true)
        ) {
            service.refreshItemsNow();
            scheduler.recordedTasks().getFirst().run();
            Assertions.assertTrue(service.museumArmorSetForItem("MULTI_HELMET").isEmpty());
            Assertions.assertEquals("SET_ALPHA", service.museumArmorSetForItem("ALPHA_CHEST").orElseThrow().setId());
            Assertions.assertEquals("SET_ALPHA", service.museumArmorSetByName("Set Alpha").orElseThrow().setId());
        }
    }

    @Test
    void abortsStalledResponseBodyWhenBodyReadDeadlineFires() throws Exception {
        var bodyStarted = new CountDownLatch(1);
        var releaseServer = new CountDownLatch(1);
        var serverExecutor = Executors.newCachedThreadPool(runnable -> {
            var thread = new Thread(runnable, "npc-timeout-test-http");
            thread.setDaemon(true);
            return thread;
        });
        var fetchExecutor = Executors.newSingleThreadExecutor(runnable -> {
            var thread = new Thread(runnable, "npc-timeout-test-client");
            thread.setDaemon(true);
            return thread;
        });

        var server = HttpServer.create(new InetSocketAddress(Inet4Address.ofLiteral("127.0.0.1"), 0), 0);
        server.setExecutor(serverExecutor);
        server.createContext("/items", exchange -> {
            exchange.sendResponseHeaders(200, 0);
            var out = exchange.getResponseBody();
            out.write("{\"success\":true,".getBytes(StandardCharsets.UTF_8));
            out.flush();
            bodyStarted.countDown();
            try {
                releaseServer.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException _) {
                Thread.currentThread().interrupt();
            } finally {
                out.close();
            }
        });
        server.start();

        var timeoutScheduler = new ManualScheduledExecutor();

        try (
            var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
            var bounded = BazaarTestFixtures.boundedHttpClient(http, timeoutScheduler)
        ) {
            var uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/items");
            var pending = CompletableFuture.supplyAsync(() -> {
                try {
                    return HypixelItemsClient.fetch(bounded, uri, Instant.EPOCH, Duration.ofSeconds(20), null);
                } catch (IOException err) {
                    throw new java.io.UncheckedIOException(err);
                }
            }, fetchExecutor);

            Assertions.assertTrue(bodyStarted.await(5, TimeUnit.SECONDS));
            timeoutScheduler.fireNext(5, TimeUnit.SECONDS);

            var err = Assertions.assertThrows(ExecutionException.class, () -> pending.get(5, TimeUnit.SECONDS));
            Assertions.assertInstanceOf(java.io.UncheckedIOException.class, err.getCause());
            Assertions.assertTrue(err.getCause().getCause().getMessage().contains("Timed out reading"),
                err.getCause().getCause().getMessage());
        } finally {
            releaseServer.countDown();
            server.stop(0);
            serverExecutor.shutdownNow();
            fetchExecutor.shutdownNow();
        }
    }

    @Test
    void recoversFromDroppedClientCallbacksOnDisconnectWithoutStrandingRefreshes() {
        var now = new AtomicReference<>(Instant.parse("2026-12-01T12:00:00Z"));
        Clock fakeClock = new Clock() {
            @Override
            public ZoneOffset getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return now.get();
            }
        };
        var scheduler = new ManualScheduledExecutor();
        var clientQueue = new ArrayDeque<Runnable>();
        var running = new AtomicBoolean(true);
        var calls = new AtomicInteger();

        NpcPricingService.ItemsFetcher fetcher = instant -> {
            int attempt = calls.incrementAndGet();
            return new NpcItemCatalog(attempt, instant, Map.of(
                "WHEAT", new NpcItemMetadata("WHEAT", "Wheat", 2.0 + attempt, null, null, null, null, Set.of())));
        };

        try (
            var service = new NpcPricingService(
                this.tempDir, fetcher, scheduler, clientQueue::add, fakeClock, running::get)
        ) {
            // Initial cache load callback dropped on disconnect recovers on next session start.
            service.loadCachedAsync();
            scheduler.recordedTasks().get(0).run();
            Assertions.assertEquals(1, clientQueue.size());
            clientQueue.clear();

            service.onSessionStarted();
            // Empty cache triggers immediate refresh.
            Assertions.assertTrue(service.isRefreshInFlight());
            Assertions.assertEquals(2, scheduler.recordedTasks().size());
            scheduler.recordedTasks().get(1).run();
            Assertions.assertEquals(1, clientQueue.size());

            // Simulate disconnect dropping the refresh completion callback.
            Runnable staleCallback = clientQueue.remove();
            Assertions.assertTrue(service.items().isEmpty());

            // Manual refresh drains the stranded completion and starts a new refresh cleanly.
            Assertions.assertTrue(service.refreshItemsNow());
            Assertions.assertEquals(3.0, service.npcSellPrice("WHEAT").orElseThrow());
            Assertions.assertTrue(service.isRefreshInFlight());

            // Stale dropped callback must not clear the newly started in-flight refresh.
            staleCallback.run();
            Assertions.assertTrue(service.isRefreshInFlight());

            scheduler.recordedTasks().get(2).run();
            drainClient(clientQueue);
            Assertions.assertFalse(service.isRefreshInFlight());
            Assertions.assertEquals(4.0, service.npcSellPrice("WHEAT").orElseThrow());

            // Scheduled freshness check callback dropped during disconnect while session stays active.
            now.set(now.get().plus(Duration.ofHours(6)));
            scheduler.recordedTasks().get(3).run();
            Assertions.assertEquals(1, clientQueue.size());
            clientQueue.clear();
            Assertions.assertFalse(service.isRefreshInFlight());

            service.drainPendingClientWork();
            Assertions.assertTrue(service.isRefreshInFlight());
            scheduler.recordedTasks().get(4).run();
            drainClient(clientQueue);
            Assertions.assertFalse(service.isRefreshInFlight());
            Assertions.assertEquals(5.0, service.npcSellPrice("WHEAT").orElseThrow());
        }
    }

    @Test
    void concurrentEmptyInitialLoadAndFailedRefreshPreservesRetryDelay() {
        Clock fakeClock = Clock.fixed(Instant.parse("2026-12-01T12:00:00Z"), ZoneOffset.UTC);
        var scheduler = new ManualScheduledExecutor();
        var clientQueue = new ArrayDeque<Runnable>();
        var calls = new AtomicInteger();

        NpcPricingService.ItemsFetcher fetcher = _ -> {
            calls.incrementAndGet();
            throw new IOException("forced refresh failed");
        };

        try (
            var service = new NpcPricingService(
                this.tempDir, fetcher, scheduler, clientQueue::add, fakeClock, () -> true)
        ) {
            service.loadCachedAsync();
            Assertions.assertTrue(service.refreshItemsNow());
            scheduler.recordedTasks().get(0).run();
            scheduler.recordedTasks().get(1).run();
            Assertions.assertEquals(2, clientQueue.size());

            drainClient(clientQueue);

            // Must preserve the scheduled retry instead of immediately launching a second refresh.
            Assertions.assertFalse(service.isRefreshInFlight());
            Assertions.assertTrue(service.lastFailure().isPresent());
            Assertions.assertEquals(1, calls.get());
            Assertions.assertEquals(3, scheduler.recordedTasks().size());
        }
    }

    private static void drainClient(ArrayDeque<Runnable> clientQueue) {
        while (!clientQueue.isEmpty()) {
            clientQueue.remove().run();
        }
    }
}
