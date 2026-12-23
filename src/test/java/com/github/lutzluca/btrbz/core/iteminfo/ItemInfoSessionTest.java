package com.github.lutzluca.btrbz.core.iteminfo;

import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.ProductIdentity;
import com.github.lutzluca.btrbz.data.coflnet.CoflnetHistoryClient;
import com.github.lutzluca.btrbz.screen.ScreenTracker.BazaarMenuType;
import com.sun.net.httpserver.HttpServer;
import java.net.Inet4Address;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class ItemInfoSessionTest {
    @Test
    void fetchesLazilyAndIgnoresAlreadyQueuedStaleCompletionsAfterProductSwitch() throws Exception {
        Instant now = Instant.parse("2026-12-07T04:00:00Z");
        var paths = new CopyOnWriteArrayList<String>();
        var calls = new AtomicInteger();
        var serverExecutor = Executors.newCachedThreadPool(runnable -> {
            var thread = new Thread(runnable, "session-test-http");
            thread.setDaemon(true);
            return thread;
        });

        var server = HttpServer.create(new InetSocketAddress(Inet4Address.ofLiteral("127.0.0.1"), 0), 0);
        server.setExecutor(serverExecutor);
        server.createContext("/api/", exchange -> {
            paths.add(exchange.getRequestURI().getPath());
            int call = calls.incrementAndGet();
            byte[] body = ("["
                + "{\"timestamp\":\"2026-12-06T00:00:00Z\",\"buy\":" + (call == 1 ? 100 : 250)
                + ",\"sell\":" + (call == 1 ? 95 : 240) + "}"
                + "]").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (var out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();

        BlockingQueue<Runnable> clientQueue = new LinkedBlockingQueue<>();
        var market = new BazaarData();
        var active = new AtomicBoolean(true);
        try (
            var client = new CoflnetHistoryClient(
                URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/api/"),
                Clock.fixed(now, ZoneOffset.UTC));
            var session = new ItemInfoSession(market, client, active::get, clientQueue::add,
                Clock.fixed(now, ZoneOffset.UTC), HistoryRange.Week)
        ) {
            // Selecting a product while History is hidden must not hit Coflnet.
            session.select(ProductIdentity.fromRuntime("Diamond", "DIAMOND", null));
            Assertions.assertTrue(paths.isEmpty());
            Assertions.assertFalse(session.data().history().updating());

            // Opening History fetches DIAMOND and queues its successful completion on the client thread.
            session.historyVisible(true);
            Runnable firstCompletion = clientQueue.poll(5, TimeUnit.SECONDS);
            Assertions.assertNotNull(firstCompletion);

            // Switch to GOLD_INGOT BEFORE draining DIAMOND's already-queued completion.
            session.select(ProductIdentity.fromRuntime("Gold Ingot", "GOLD_INGOT", null));
            firstCompletion.run();
            Assertions.assertNull(session.data().history().value());
            Assertions.assertTrue(session.data().history().updating());

            // Drain GOLD_INGOT's completion and verify it populates cleanly.
            Runnable secondCompletion = clientQueue.poll(5, TimeUnit.SECONDS);
            Assertions.assertNotNull(secondCompletion);
            secondCompletion.run();

            var data = session.data();
            Assertions.assertEquals("GOLD_INGOT", data.product().bazaarProductId().orElseThrow());
            Assertions.assertFalse(data.history().updating());
            Assertions.assertEquals(250.0, data.history().value().points().getFirst().sellOfferPrice());
            Assertions.assertEquals(List.of(
                "/api/bazaar/DIAMOND/history/week",
                "/api/bazaar/GOLD_INGOT/history/week"), paths);
        } finally {
            server.stop(0);
            serverExecutor.shutdownNow();
        }
    }

    @Test
    void slotHookEligibilityMatchesSupportedBazaarMenusOnly() {
        Assertions.assertTrue(ItemInfoController.hookEligible(true, true, false, 8, BazaarMenuType.Item));
        Assertions
            .assertTrue(ItemInfoController.hookEligible(true, true, false, 8, BazaarMenuType.BuyOrderSetupVolume));
        Assertions.assertTrue(ItemInfoController.hookEligible(true, true, false, 8, BazaarMenuType.BuyOrderSetupPrice));
        Assertions.assertTrue(ItemInfoController.hookEligible(true, true, false, 8, BazaarMenuType.SellOfferSetup));
        Assertions.assertFalse(ItemInfoController.hookEligible(false, true, false, 8, BazaarMenuType.Item));
        Assertions.assertFalse(ItemInfoController.hookEligible(true, false, false, 8, BazaarMenuType.Item));
        Assertions.assertFalse(ItemInfoController.hookEligible(true, true, true, 8, BazaarMenuType.Item));
        Assertions.assertFalse(ItemInfoController.hookEligible(true, true, false, 7, BazaarMenuType.Item));
        Assertions.assertFalse(ItemInfoController.hookEligible(true, true, false, 8, BazaarMenuType.Main));
        Assertions.assertFalse(ItemInfoController.hookEligible(true, true, false, 8, null));
    }

    @Test
    void orderTitleProductNameStripsBuyAndSellPrefixes() {
        Assertions.assertEquals("Phanpyre Shard",
            ItemInfoController.orderTitleProductName("§aBUY §r§9Phanpyre Shard").orElseThrow());
        Assertions.assertEquals("Enchanted Diamond Block",
            ItemInfoController.orderTitleProductName("SELL Enchanted Diamond Block").orElseThrow());
        Assertions.assertTrue(ItemInfoController.orderTitleProductName("Enchanted Diamond Block").isEmpty());
        Assertions.assertTrue(ItemInfoController.orderTitleProductName("BUY ").isEmpty());
        Assertions.assertTrue(ItemInfoController.orderTitleProductName(null).isEmpty());
    }
}
