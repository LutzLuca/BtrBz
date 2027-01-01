package com.github.lutzluca.btrbz.core.iteminfo;

import com.github.lutzluca.btrbz.core.runtime.ProfileMode;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.DepthQuote;
import com.github.lutzluca.btrbz.data.LiveProductSnapshot;
import com.github.lutzluca.btrbz.data.ProductIdentity;
import com.github.lutzluca.btrbz.data.coflnet.CoflnetHistoryClient;
import com.github.lutzluca.btrbz.data.npc.NpcItemMetadata;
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
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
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

    @Test
    void skipsCoflnetHistoryForNonBazaarTargets() {
        var market = new BazaarData();
        var clock = Clock.fixed(Instant.parse("2026-12-07T04:00:00Z"), ZoneOffset.UTC);
        try (
            var client = new CoflnetHistoryClient(URI.create("http://127.0.0.1:1/api/"), clock);
            var npcSession = new ItemInfoSession(
                market, client, () -> true, Runnable::run, clock, HistoryRange.Week)
        ) {
            var sword = new NpcItemMetadata("ASPECT_OF_THE_DRAGON", "Aspect of the Dragons", 100_000.0,
                "SWORD", "LEGENDARY", null, "COMBAT", Set.of());
            npcSession.selectTarget(ItemInfoTarget.fromNpcItem(sword, null));
            npcSession.historyVisible(true);
            Assertions.assertFalse(npcSession.data().history().updating());
            Assertions.assertNull(npcSession.data().product());
            Assertions.assertEquals("ASPECT_OF_THE_DRAGON", npcSession.data().target().skyBlockId());
        }
    }

    @Test
    void gatesBazaarAccessAndCancelsHistoryWhenSwitchingToRestrictedProfileMode() throws Exception {
        var now = Instant.parse("2026-12-07T04:00:00Z");
        var clock = Clock.fixed(now, ZoneOffset.UTC);
        var paths = new CopyOnWriteArrayList<String>();
        var serverExecutor = Executors.newCachedThreadPool(runnable -> {
            var thread = new Thread(runnable, "session-access-test-http");
            thread.setDaemon(true);
            return thread;
        });
        var server = HttpServer.create(new InetSocketAddress(Inet4Address.ofLiteral("127.0.0.1"), 0), 0);
        server.setExecutor(serverExecutor);
        server.createContext("/api/", exchange -> {
            paths.add(exchange.getRequestURI().getPath());
            byte[] body = "[{\"timestamp\":\"2026-12-06T00:00:00Z\",\"buy\":100,\"sell\":95}]"
                .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (var out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();

        var market = new BazaarData();
        var mode = new AtomicReference<>(ProfileMode.Ironman);
        BlockingQueue<Runnable> clientQueue = new LinkedBlockingQueue<>();
        try (
            var client = new CoflnetHistoryClient(
                URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/api/"),
                clock);
            var session = new ItemInfoSession(
                market, client, () -> true, mode::get, clientQueue::add, clock, HistoryRange.Week)
        ) {
            var diamond = ProductIdentity.fromRuntime("Diamond", "DIAMOND", null);
            var cookie = ProductIdentity.fromRuntime("Booster Cookie", "BOOSTER_COOKIE", null);

            session.select(diamond);
            session.historyVisible(true);
            Assertions.assertFalse(session.bazaarAllowedForTarget());
            Assertions.assertFalse(session.sellAllowedForTarget());
            Assertions.assertFalse(session.data().history().updating());
            Assertions.assertTrue(paths.isEmpty());

            // Booster Cookie is buy-only on Ironman and allowed to load history.
            session.select(cookie);
            Assertions.assertTrue(session.bazaarAllowedForTarget());
            Assertions.assertFalse(session.sellAllowedForTarget());
            Assertions.assertTrue(session.data().history().updating());
            Runnable cookieCompletion = clientQueue.poll(5, TimeUnit.SECONDS);
            Assertions.assertNotNull(cookieCompletion);
            cookieCompletion.run();
            Assertions.assertFalse(session.data().history().updating());

            // Switching to Normal restores full buy & sell access.
            mode.set(ProfileMode.Normal);
            session.refreshAccess();
            Assertions.assertTrue(session.bazaarAllowedForTarget());
            Assertions.assertTrue(session.sellAllowedForTarget());

            // Select Diamond and confirm its history request is still pending before revoking access.
            session.select(diamond);
            Runnable lateDiamondCompletion = clientQueue.poll(5, TimeUnit.SECONDS);
            Assertions.assertNotNull(lateDiamondCompletion);
            Assertions.assertTrue(session.data().history().updating());

            // Switching back to Ironman revokes Bazaar access, clears the pending request, and rejects late arrival.
            mode.set(ProfileMode.Ironman);
            session.refreshAccess();
            Assertions.assertFalse(session.bazaarAllowedForTarget());
            Assertions.assertFalse(session.data().history().updating());
            Assertions.assertNull(session.data().history().value());

            lateDiamondCompletion.run();
            Assertions.assertFalse(session.data().history().updating());
            Assertions.assertNull(session.data().history().value());
            Assertions.assertEquals(List.of(
                "/api/bazaar/BOOSTER_COOKIE/history/week",
                "/api/bazaar/DIAMOND/history/week"), paths);
        } finally {
            server.stop(0);
            serverExecutor.shutdownNow();
        }
    }

    @Test
    void parsesQuantityInputsRejectsFractionsAndOversizedValuesAndFormatsPartialQuotesClearly() {
        Assertions.assertEquals(OptionalInt.of(64), DepthQuotePanel.parseQuantityInput("64"));
        Assertions.assertEquals(OptionalInt.of(1_500), DepthQuotePanel.parseQuantityInput("1.5k"));
        Assertions.assertEquals(OptionalInt.of(2_000_000), DepthQuotePanel.parseQuantityInput("2m"));
        Assertions.assertTrue(DepthQuotePanel.parseQuantityInput("1.5").isEmpty());
        Assertions.assertTrue(DepthQuotePanel.parseQuantityInput("1.2345k").isEmpty());
        Assertions.assertTrue(DepthQuotePanel.parseQuantityInput("50m").isEmpty());
        Assertions.assertTrue(DepthQuotePanel.parseQuantityInput("10000001").isEmpty());
        Assertions.assertTrue(DepthQuotePanel.parseQuantityInput("0").isEmpty());
        Assertions.assertTrue(DepthQuotePanel.parseQuantityInput("-5").isEmpty());
        Assertions.assertTrue(DepthQuotePanel.parseQuantityInput("abc").isEmpty());

        var partialSell = DepthQuote.quoteLevels(
            List.of(new LiveProductSnapshot.PriceLevel(100.0, 100, 2)),
            Optional.of(new LiveProductSnapshot.SideTotals(500, 10, 1000)),
            DepthQuote.Side.InstantSell,
            250,
            1.125).orElseThrow();
        String summary = DepthQuotePanel.formatQuoteSummary("Insta-sell", partialSell, 0x55FF55).getString();
        Assertions.assertTrue(summary.startsWith("Insta-sell 100/250x: "), summary);
        Assertions.assertTrue(summary.contains("1.125% tax"), summary);
        String shortfall = DepthQuotePanel.formatShortfallLine(partialSell).getString();
        Assertions.assertTrue(shortfall.contains("Shortfall: 150x"), shortfall);
        Assertions.assertTrue(shortfall.contains("visible top-30 depth ran out at 100x"), shortfall);

        var partialTooltipLines = DepthQuotePanel.buildQuoteTooltipLines(partialSell);
        Assertions.assertEquals(3, partialTooltipLines.size());
        for (var line : partialTooltipLines) {
            Assertions.assertFalse(line.getString().contains("\n"), line.getString());
        }
        Assertions.assertTrue(partialTooltipLines.get(0).getString().contains("Filled 100 of 250"));
        Assertions.assertTrue(partialTooltipLines.get(1).getString().contains("Fee (1.125%)"));
        Assertions.assertTrue(partialTooltipLines.get(2).getString().contains("Visible top-30 depth is 100x"));

        var unknownDepth = DepthQuote.quoteLevels(
            List.of(new LiveProductSnapshot.PriceLevel(100.0, 100, 2)),
            Optional.empty(),
            DepthQuote.Side.InstantBuy,
            250,
            1.125).orElseThrow();
        String unknownShortfall = DepthQuotePanel.formatShortfallLine(unknownDepth).getString();
        Assertions.assertTrue(unknownShortfall.contains("deeper book unknown"), unknownShortfall);
        var unknownTooltipLines = DepthQuotePanel.buildQuoteTooltipLines(unknownDepth);
        Assertions.assertEquals(2, unknownTooltipLines.size());
        for (var line : unknownTooltipLines) {
            Assertions.assertFalse(line.getString().contains("\n"), line.getString());
        }

        var exhaustedDepth = DepthQuote.quoteLevels(
            List.of(new LiveProductSnapshot.PriceLevel(100.0, 100, 2)),
            Optional.of(new LiveProductSnapshot.SideTotals(100, 2, 1000)),
            DepthQuote.Side.InstantBuy,
            250,
            1.125).orElseThrow();
        var exhaustedShortfall = DepthQuotePanel.formatShortfallLine(exhaustedDepth).getString();
        Assertions.assertTrue(exhaustedShortfall.contains("only 100x available"), exhaustedShortfall);
    }

    @Test
    void gatesItemInfoOpenBazaarButtonAcrossContextAndCookieStates() {
        Assertions.assertEquals(
            ItemInfoScreen.OpenBazaarState.Enabled,
            ItemInfoScreen.openBazaarState(false, true, true, "DIAMOND", false, null, true));
        Assertions.assertEquals(
            ItemInfoScreen.OpenBazaarState.DisabledNoCookie,
            ItemInfoScreen.openBazaarState(false, true, true, "DIAMOND", false, null, false));
        Assertions.assertEquals(
            ItemInfoScreen.OpenBazaarState.Hidden,
            ItemInfoScreen.openBazaarState(true, true, true, "DIAMOND", false, null, true));
        Assertions.assertEquals(
            ItemInfoScreen.OpenBazaarState.Hidden,
            ItemInfoScreen.openBazaarState(false, false, true, "DIAMOND", false, null, true));
        Assertions.assertEquals(
            ItemInfoScreen.OpenBazaarState.Hidden,
            ItemInfoScreen.openBazaarState(false, true, false, "DIAMOND", false, null, true));
        Assertions.assertEquals(
            ItemInfoScreen.OpenBazaarState.Hidden,
            ItemInfoScreen.openBazaarState(false, true, true, null, false, null, true));
        // Already viewing the same product in Bazaar hides the shortcut; a different product keeps it.
        Assertions.assertEquals(
            ItemInfoScreen.OpenBazaarState.Hidden,
            ItemInfoScreen.openBazaarState(false, true, true, "DIAMOND", true, "DIAMOND", true));
        Assertions.assertEquals(
            ItemInfoScreen.OpenBazaarState.Enabled,
            ItemInfoScreen.openBazaarState(false, true, true, "GOLD_INGOT", true, "DIAMOND", true));
    }
}
