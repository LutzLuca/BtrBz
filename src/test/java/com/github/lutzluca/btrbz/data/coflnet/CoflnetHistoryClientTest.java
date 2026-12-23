package com.github.lutzluca.btrbz.data.coflnet;

import com.github.lutzluca.btrbz.ManualScheduledExecutor;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPOutputStream;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class CoflnetHistoryClientTest {
    private static final HistoryQuery RANGE = new HistoryQuery(
        Instant.parse("2025-10-01T00:00:00Z"),
        Instant.parse("2025-10-02T00:00:00Z"));

    @Test
    void namedRoutesDeduplicateAndHistoricalQueriesFallBackToRange() throws Exception {
        Instant now = Instant.parse("2026-10-07T12:00:00Z");
        List<String> targets = new CopyOnWriteArrayList<>();
        try (var fixture = new Fixture(exchange -> {
            targets.add(exchange.getRequestURI().toString());
            respond(exchange, 200, "[]");
        }, Clock.fixed(now, ZoneOffset.UTC))) {
            var hour = await(fixture.client.history("DIAMOND",
                new HistoryQuery(now.minusSeconds(3600), now, HistorySource.Hour), false));
            Assertions.assertEquals(HistorySource.Hour, hour.source());
            Assertions.assertEquals(Duration.ofSeconds(20), hour.source().cadence());
            Assertions.assertSame(hour, await(fixture.client.history("DIAMOND",
                new HistoryQuery(now.minusSeconds(3630), now.minusSeconds(30), HistorySource.Hour), false)));

            for (var source : List.of(HistorySource.Day, HistorySource.Week)) {
                var response = await(fixture.client.history("DIAMOND",
                    new HistoryQuery(now.minus(source.duration()), now, source), false));
                Assertions.assertEquals(source, response.source());
            }

            var historical = new HistoryQuery(RANGE.start(), RANGE.start().plusSeconds(3600), HistorySource.Hour);
            var custom = await(fixture.client.history("DIAMOND", historical, false));
            Assertions.assertEquals(HistorySource.Range, custom.source());
            Assertions.assertNull(custom.source().cadence());

            var mismatchedDuration = await(fixture.client.history("DIAMOND",
                new HistoryQuery(now.minusSeconds(7200), now, HistorySource.Hour), false));
            Assertions.assertEquals(HistorySource.Range, mismatchedDuration.source());

            Assertions.assertEquals(List.of(
                "/api/bazaar/DIAMOND/history/hour",
                "/api/bazaar/DIAMOND/history/day",
                "/api/bazaar/DIAMOND/history/week",
                "/api/bazaar/DIAMOND/history?start=2025-10-01T00%3A00%3A00Z&end=2025-10-01T01%3A00%3A00Z",
                "/api/bazaar/DIAMOND/history?start=2026-10-07T10%3A00%3A00Z&end=2026-10-07T12%3A00%3A00Z"), targets);
        }
    }

    @Test
    void translatesPlayerSidesMergesDuplicatesAndPreservesCacheOnFailedRefresh() throws Exception {
        var calls = new AtomicInteger();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var fixture = new Fixture(exchange -> {
            int call = calls.incrementAndGet();
            if (call == 1) {
                entered.countDown();
                awaitLatch(release);
            }
            respond(exchange, call > 1 ? 400 : 200,
                "[{\"timestamp\":\"2025-10-01T02:00:00\",\"buy\":205.5,\"sell\":202.2,"
                    + "\"minBuy\":204.0,\"maxBuy\":206.0,\"minSell\":201.0,\"maxSell\":203.0,"
                    + "\"buyVolume\":\"1e3\",\"sellVolume\":1200,\"buyMovingWeek\":9000},"
                    + "{\"timestamp\":\"10/1/2025 00:00:00\",\"sellVolume\":12,\"sell\":0,"
                    + "\"minBuy\":-1,\"maxBuy\":\"NaN\",\"buyVolume\":-5,\"buyMovingWeek\":\"-0.0\"},"
                    + "{\"timestamp\":\"2/30/2025 00:00:00\",\"buy\":10},"
                    + "{\"timestamp\":\"2025-10-01T02:00:00Z\",\"buy\":999,\"sellMovingWeek\":14000}]");
        })) {
            var first = fixture.client.history("DIAMOND", RANGE, false);
            Assertions.assertTrue(entered.await(3, TimeUnit.SECONDS));
            var second = fixture.client.history("DIAMOND", RANGE, true);
            first.close();
            release.countDown();

            var response = await(second);
            Assertions.assertEquals(2, response.points().size());

            var early = response.points().getFirst();
            Assertions.assertEquals(Instant.parse("2025-10-01T00:00:00Z"), early.timestamp());
            Assertions.assertNull(early.buyOrderPrice());
            Assertions.assertNull(early.sellOfferPrice());
            Assertions.assertNull(early.minSellOfferPrice());
            Assertions.assertNull(early.maxSellOfferPrice());
            Assertions.assertEquals(12L, early.buyOrderVolume());
            Assertions.assertNull(early.sellOfferVolume());
            Assertions.assertEquals(0L, early.sellOfferMovingWeek());

            var later = response.points().getLast();
            Assertions.assertEquals(202.2, later.buyOrderPrice());
            Assertions.assertEquals(205.5, later.sellOfferPrice());
            Assertions.assertEquals(201.0, later.minBuyOrderPrice());
            Assertions.assertEquals(203.0, later.maxBuyOrderPrice());
            Assertions.assertEquals(204.0, later.minSellOfferPrice());
            Assertions.assertEquals(206.0, later.maxSellOfferPrice());
            Assertions.assertEquals(1200L, later.buyOrderVolume());
            Assertions.assertEquals(1000L, later.sellOfferVolume());
            Assertions.assertEquals(14000L, later.buyOrderMovingWeek());
            Assertions.assertEquals(9000L, later.sellOfferMovingWeek());

            var failedRefresh = expectFailure(fixture.client.history("DIAMOND", RANGE, true));
            Assertions.assertEquals(CoflnetException.Kind.HTTP, failedRefresh.kind());
            Assertions.assertEquals(400, failedRefresh.statusCode());
            Assertions.assertSame(response, await(fixture.client.history("DIAMOND", RANGE, false)));
            Assertions.assertEquals(2, calls.get());
        }
    }

    @Test
    void nonCacheableRefreshEvictsStaleCacheAndCallbacksDoNotStallWorker() throws Exception {
        var calls = new AtomicInteger();
        var callbackEntered = new CountDownLatch(1);
        var callbackRelease = new CountDownLatch(1);
        try (var fixture = new Fixture(exchange -> {
            String path = exchange.getRequestURI().getPath();
            if (path.contains("FOLLOWUP")) {
                respond(exchange, 200, "[{\"timestamp\":\"2025-10-01T00:00:00Z\",\"buy\":7}]");
                return;
            }
            if (path.contains("UNCACHED_CB")) {
                callbackEntered.countDown();
                awaitLatch(callbackRelease);
                respond(exchange, 200, "[{\"timestamp\":\"2025-10-01T00:00:00Z\",\"buy\":5}]");
                return;
            }
            int call = calls.incrementAndGet();
            if (call == 1) {
                exchange.getResponseHeaders().add("Cache-Control", "public, max-age=120");
                respond(exchange, 200, "[{\"timestamp\":\"2025-10-01T00:00:00Z\",\"buy\":1}]");
            } else if (call == 2) {
                exchange.getResponseHeaders().add("Cache-Control", "no-store");
                respond(exchange, 200, "[{\"timestamp\":\"2025-10-01T00:00:00Z\",\"buy\":2}]");
            } else {
                respond(exchange, 200, "[{\"timestamp\":\"2025-10-01T00:00:00Z\",\"buy\":3}]");
            }
        })) {
            var first = await(fixture.client.history("DIAMOND", RANGE, false));
            Assertions.assertEquals(1.0, first.points().getFirst().sellOfferPrice());

            var refreshed = await(fixture.client.history("DIAMOND", RANGE, true));
            Assertions.assertEquals(2.0, refreshed.points().getFirst().sellOfferPrice());

            // The non-cacheable refresh must have evicted price 1 instead of reverting to it.
            var afterRefresh = await(fixture.client.history("DIAMOND", RANGE, false));
            Assertions.assertEquals(3.0, afterRefresh.points().getFirst().sellOfferPrice());
            Assertions.assertEquals(3, calls.get());

            // Uncached deduplicated requests must deliver each subscriber independently off the worker
            // thread so a continuation waiting on another subscriber or follow-up request never deadlocks.
            var uncachedA = fixture.client.history("UNCACHED_CB", RANGE, false);
            Assertions.assertTrue(callbackEntered.await(3, TimeUnit.SECONDS));
            var uncachedB = fixture.client.history("UNCACHED_CB", RANGE, false);
            var continuation = uncachedA.completion().thenApply(_ -> {
                Assertions.assertNotEquals("coflnet-scheduler", Thread.currentThread().getName());
                var sibling = uncachedB.completion().toCompletableFuture().join();
                Assertions.assertEquals(5.0, sibling.points().getFirst().sellOfferPrice());
                return fixture.client.history("FOLLOWUP", RANGE, false).completion()
                    .toCompletableFuture().join().points().getFirst().sellOfferPrice();
            });
            callbackRelease.countDown();
            double nested = continuation.toCompletableFuture().get(5, TimeUnit.SECONDS);
            Assertions.assertEquals(7.0, nested);
        } finally {
            callbackRelease.countDown();
        }
    }

    @Test
    void rejectsRequestsWhenQueueIsFull() throws Exception {
        var activeEntered = new CountDownLatch(1);
        var activeRelease = new CountDownLatch(1);
        var queued = new ArrayList<CoflnetRequest<HistoryResponse>>();
        try (var fixture = new Fixture(exchange -> {
            if (exchange.getRequestURI().getPath().contains("ACTIVE_BLOCK")) {
                activeEntered.countDown();
                awaitLatch(activeRelease);
            }
            respond(exchange, 200, "[]");
        })) {
            var active = fixture.client.history("ACTIVE_BLOCK", RANGE, false);
            Assertions.assertTrue(activeEntered.await(3, TimeUnit.SECONDS));

            for (int i = 0; i < 32; i++) {
                queued.add(fixture.client.history("QUEUED_" + i, RANGE, false));
            }
            var overflow = expectFailure(fixture.client.history("OVERFLOW", RANGE, false));
            Assertions.assertEquals(CoflnetException.Kind.QUEUE_FULL, overflow.kind());

            for (var req : queued) {
                req.close();
            }
            activeRelease.countDown();
            await(active);
        } finally {
            activeRelease.countDown();
        }
    }

    @Test
    void lastSubscriberCancellationDuringBodyStreamingFreesWorker() throws Exception {
        var streaming = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var fixture = new Fixture(exchange -> {
            if (exchange.getRequestURI().getPath().contains("STALL_CANCEL")) {
                exchange.sendResponseHeaders(200, 0);
                try (var out = exchange.getResponseBody()) {
                    out.write('[');
                    out.flush();
                    streaming.countDown();
                    awaitLatch(release);
                } catch (IOException _) {
                    // Client closed stream on cancel.
                }
            } else {
                respond(exchange, 200, "[]");
            }
        })) {
            var cancelled = fixture.client.history("STALL_CANCEL", RANGE, false);
            Assertions.assertTrue(streaming.await(3, TimeUnit.SECONDS));
            cancelled.close();

            var next = await(fixture.client.history("GOLD_INGOT", RANGE, false));
            Assertions.assertTrue(next.points().isEmpty());
            release.countDown();
        }
    }

    @Test
    void respectsCacheControlQuotesDuplicatesMalformedValuesAndRetryAfterBudget() throws Exception {
        var cacheCalls = new AtomicInteger();
        var rateCalls = new AtomicInteger();
        try (var fixture = new Fixture(exchange -> {
            String path = exchange.getRequestURI().getPath();
            if (path.contains("QUOTED")) {
                cacheCalls.incrementAndGet();
                exchange.getResponseHeaders().add("Cache-Control", "max-age=0, extension=\"a,max-age=600,b\"");
                respond(exchange, 200, "[]");
            } else if (path.contains("MALFORMED")) {
                cacheCalls.incrementAndGet();
                exchange.getResponseHeaders().add("Cache-Control", "max-age=notanumber");
                respond(exchange, 200, "[]");
            } else if (path.contains("RATE_SHORT")) {
                if (rateCalls.incrementAndGet() == 1) {
                    exchange.getResponseHeaders().add("Retry-After", "0");
                    respond(exchange, 429, "slow down");
                } else {
                    exchange.getResponseHeaders().add("Cache-Control", "public, max-age=120");
                    exchange.getResponseHeaders().add("Age", "30");
                    respond(exchange, 204, "");
                }
            } else if (path.contains("RATE_LONG")) {
                exchange.getResponseHeaders().add("Retry-After", "300");
                respond(exchange, 429, "too many requests");
            } else {
                respond(exchange, 200, "[]");
            }
        }, Clock.systemUTC(), Duration.ofSeconds(5), Duration.ofSeconds(1))) {
            await(fixture.client.history("QUOTED", RANGE, false));
            await(fixture.client.history("QUOTED", RANGE, false));
            Assertions.assertEquals(2, cacheCalls.get());

            await(fixture.client.history("MALFORMED", RANGE, false));
            await(fixture.client.history("MALFORMED", RANGE, false));
            Assertions.assertEquals(4, cacheCalls.get());

            var recovered = await(fixture.client.history("RATE_SHORT", RANGE, false));
            Assertions.assertTrue(recovered.points().isEmpty());
            Assertions.assertEquals(2, rateCalls.get());
            Assertions.assertSame(recovered, await(fixture.client.history("RATE_SHORT", RANGE, false)));

            // Retry-After exceeding retry budget fails fast without retrying early.
            var tooLong = expectFailure(fixture.client.history("RATE_LONG", RANGE, false));
            Assertions.assertEquals(CoflnetException.Kind.HTTP, tooLong.kind());
            Assertions.assertEquals(429, tooLong.statusCode());
        }
    }

    @Test
    void enforcesBodyLimitParsingErrorsTimeoutAndActiveClose() throws Exception {
        var timeoutEntered = new Semaphore(0);
        var timeoutRelease = new CountDownLatch(1);
        var stallEntered = new CountDownLatch(1);
        var stallRelease = new CountDownLatch(1);
        var deadlines = new ManualScheduledExecutor();
        try (var fixture = new Fixture(exchange -> {
            String path = exchange.getRequestURI().getPath();
            if (path.contains("OVERSIZE")) {
                byte[] chunk = new byte[64 * 1024];
                exchange.sendResponseHeaders(200, 0);
                try (var out = exchange.getResponseBody()) {
                    for (int i = 0; i < 80; i++) {
                        out.write(chunk);
                    }
                } catch (IOException _) {
                    // Client aborted oversized body.
                }
            } else if (path.contains("GZIP_BOMB")) {
                var compressed = new ByteArrayOutputStream();
                try (var gzip = new GZIPOutputStream(compressed)) {
                    byte[] block = new byte[64 * 1024];
                    for (int i = 0; i < 80; i++) {
                        gzip.write(block);
                    }
                }
                byte[] payload = compressed.toByteArray();
                exchange.getResponseHeaders().add("Content-Encoding", "gzip");
                exchange.sendResponseHeaders(200, payload.length);
                try (var out = exchange.getResponseBody()) {
                    out.write(payload);
                }
            } else if (path.contains("BAD_JSON")) {
                respond(exchange, 200, "{\"error\":\"not an array\"}");
            } else if (path.contains("EMPTY_200")) {
                respond(exchange, 200, "");
            } else if (path.contains("ALL_INVALID")) {
                respond(exchange, 200, "[{\"foo\":\"bar\"},{\"timestamp\":\"not-a-date\"}]");
            } else if (path.contains("TIMEOUT")) {
                exchange.sendResponseHeaders(200, 0);
                try (var out = exchange.getResponseBody()) {
                    out.write('[');
                    out.flush();
                    timeoutEntered.release();
                    awaitLatch(timeoutRelease);
                } catch (IOException _) {
                    // Client aborted timed-out body.
                }
            } else if (path.contains("CLOSE_STALL")) {
                exchange.sendResponseHeaders(200, 0);
                try (var out = exchange.getResponseBody()) {
                    out.write('[');
                    out.flush();
                    stallEntered.countDown();
                    awaitLatch(stallRelease);
                } catch (IOException _) {
                    // Client closed during active body read.
                }
            } else {
                respond(exchange, 200, "[]");
            }
        }, Clock.systemUTC(), Duration.ofSeconds(10), Duration.ofSeconds(1), deadlines, 64, 50_000)) {
            Assertions.assertEquals(CoflnetException.Kind.BODY_LIMIT,
                expectFailure(fixture.client.history("OVERSIZE", RANGE, false)).kind());
            Assertions.assertEquals(CoflnetException.Kind.BODY_LIMIT,
                expectFailure(fixture.client.history("GZIP_BOMB", RANGE, false)).kind());
            Assertions.assertEquals(CoflnetException.Kind.PARSING,
                expectFailure(fixture.client.history("BAD_JSON", RANGE, false)).kind());
            Assertions.assertEquals(CoflnetException.Kind.PARSING,
                expectFailure(fixture.client.history("EMPTY_200", RANGE, false)).kind());
            Assertions.assertEquals(CoflnetException.Kind.PARSING,
                expectFailure(fixture.client.history("ALL_INVALID", RANGE, false)).kind());

            var timeoutReq = fixture.client.history("TIMEOUT", RANGE, false);
            for (int attempt = 0; attempt < 3; attempt++) {
                Assertions.assertTrue(timeoutEntered.tryAcquire(3, TimeUnit.SECONDS));
                deadlines.fireNext(2, TimeUnit.SECONDS);
            }
            Assertions.assertEquals(CoflnetException.Kind.TIMEOUT, expectFailure(timeoutReq).kind());
            timeoutRelease.countDown();

            var active = fixture.client.history("CLOSE_STALL", RANGE, false);
            Assertions.assertTrue(stallEntered.await(3, TimeUnit.SECONDS));
            var queued = fixture.client.history("QUEUED_AFTER", RANGE, false);

            fixture.client.close();
            stallRelease.countDown();

            Assertions.assertEquals(CoflnetException.Kind.CLOSED, expectFailure(active).kind());
            Assertions.assertEquals(CoflnetException.Kind.CLOSED, expectFailure(queued).kind());
            Assertions.assertEquals(CoflnetException.Kind.CLOSED,
                expectFailure(fixture.client.history("DIAMOND", RANGE, false)).kind());
        } finally {
            timeoutRelease.countDown();
            stallRelease.countDown();
        }
    }

    @Test
    void evictsOldestEntriesWhenPointBudgetIsExceeded() throws Exception {
        var calls = new AtomicInteger();
        try (var fixture = new Fixture(exchange -> {
            calls.incrementAndGet();
            exchange.getResponseHeaders().add("Cache-Control", "public, max-age=120");
            respond(exchange, 200,
                "[{\"timestamp\":\"2025-10-01T00:00:00Z\",\"buy\":10},"
                    + "{\"timestamp\":\"2025-10-01T01:00:00Z\",\"buy\":11}]");
        }, Clock.systemUTC(), Duration.ofSeconds(5), Duration.ofSeconds(1), null, 64, 3)) {
            await(fixture.client.history("FIRST", RANGE, false));
            await(fixture.client.history("SECOND", RANGE, false));
            Assertions.assertEquals(2, calls.get());

            // Budget is 3 points; caching SECOND (2 points) evicted FIRST (2 points).
            await(fixture.client.history("SECOND", RANGE, false));
            Assertions.assertEquals(2, calls.get());
            await(fixture.client.history("FIRST", RANGE, false));
            Assertions.assertEquals(3, calls.get());
        }
    }

    @Test
    void validatesProductIdAndBaseUri() {
        Assertions.assertThrows(IllegalArgumentException.class,
            () -> new CoflnetHistoryClient(URI.create("ftp://example.com/api/"), Clock.systemUTC()));
        try (var client = new CoflnetHistoryClient(URI.create("https://example.com/api/"), Clock.systemUTC())) {
            Assertions.assertThrows(IllegalArgumentException.class, () -> client.history("../bad", RANGE, false));
            Assertions.assertThrows(IllegalArgumentException.class, () -> client.history("", RANGE, false));
        }
    }

    private static HistoryResponse await(CoflnetRequest<HistoryResponse> request) throws Exception {
        return request.completion().toCompletableFuture().get(5, TimeUnit.SECONDS);
    }

    private static CoflnetException expectFailure(CoflnetRequest<HistoryResponse> request) {
        var error = Assertions.assertThrows(ExecutionException.class,
            () -> request.completion().toCompletableFuture().get(5, TimeUnit.SECONDS));
        Assertions.assertInstanceOf(CoflnetException.class, error.getCause());
        return (CoflnetException) error.getCause();
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        if (status == 204) {
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
            return;
        }
        exchange.sendResponseHeaders(status, bytes.length);
        try (var out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static void awaitLatch(CountDownLatch latch) {
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException _) {
            Thread.currentThread().interrupt();
        }
    }

    @FunctionalInterface
    private interface Handler {
        void handle(HttpExchange exchange) throws IOException;
    }

    private static final class Fixture implements AutoCloseable {
        private final HttpServer server;
        private final CoflnetHistoryClient client;

        private Fixture(Handler handler) throws IOException {
            this(handler, Clock.systemUTC(), Duration.ofSeconds(5), Duration.ofSeconds(1));
        }

        private Fixture(Handler handler, Clock clock) throws IOException {
            this(handler, clock, Duration.ofSeconds(5), Duration.ofSeconds(1));
        }

        private Fixture(
            Handler handler,
            Clock clock,
            Duration attemptDeadline,
            Duration maxRetryWait
        ) throws IOException {
            this(handler, clock, attemptDeadline, maxRetryWait, null, 64, 50_000);
        }

        private Fixture(
            Handler handler,
            Clock clock,
            Duration attemptDeadline,
            Duration maxRetryWait,
            @Nullable ScheduledExecutorService customDeadlines,
            int maxCacheEntries,
            int maxCachedPoints
        ) throws IOException {
            this.server = HttpServer.create(new InetSocketAddress(Inet4Address.ofLiteral("127.0.0.1"), 0), 0);
            this.server.setExecutor(Executors.newCachedThreadPool(runnable -> {
                var thread = new Thread(runnable, "test-http");
                thread.setDaemon(true);
                return thread;
            }));
            this.server.createContext("/api/", handler::handle);
            this.server.start();
            this.client = new CoflnetHistoryClient(
                URI.create("http://127.0.0.1:" + this.server.getAddress().getPort() + "/api/"),
                clock,
                0,
                0,
                attemptDeadline,
                maxRetryWait,
                System::nanoTime,
                customDeadlines,
                maxCacheEntries,
                maxCachedPoints);
        }

        @Override
        public void close() {
            this.client.close();
            this.server.stop(0);
        }
    }
}
