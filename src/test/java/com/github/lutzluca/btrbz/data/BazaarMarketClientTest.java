package com.github.lutzluca.btrbz.data;

import com.github.lutzluca.btrbz.ManualScheduledExecutor;
import com.github.lutzluca.btrbz.data.BazaarMarketClient.FetchResult;
import com.github.lutzluca.btrbz.data.BazaarMarketParser.ParsedMarketReply;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class BazaarMarketClientTest {

    @Test
    void slowBodyTrickleHitsTotalDeadlineAndReleasesSingleFlightCapacity() throws Exception {
        var deadlines = new ManualScheduledExecutor();
        var released = new CountDownLatch(1);
        try (
            var server = server();
            var rawHttp = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
            var shared = new BoundedHttpClient(rawHttp, deadlines, false, false);
            var client = new BazaarMarketClient(
                shared, false, uri(server), Duration.ofSeconds(10), Duration.ofSeconds(10),
                1024 * 1024, released::countDown)
        ) {
            var result = client.fetch(null);
            try (var socket = server.accept()) {
                readRequest(socket);
                Assertions.assertThrows(RejectedExecutionException.class, () -> client.fetch(null));
                socket.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Length: 10000\r\n"
                    + "Connection: close\r\n\r\n{").getBytes(StandardCharsets.US_ASCII));
                socket.getOutputStream().flush();

                deadlines.fireNext(2, TimeUnit.SECONDS);
                var failure = Assertions.assertThrows(ExecutionException.class, () -> result.get(2, TimeUnit.SECONDS));
                Assertions.assertInstanceOf(HttpTimeoutException.class, failure.getCause());
                assertClosed(socket);
            }
            Assertions.assertTrue(released.await(2, TimeUnit.SECONDS));

            var recovered = client.fetch(null);
            try (var socket = server.accept()) {
                readRequest(socket);
                respondValid(socket);
                var fetchResult = recovered.get(2, TimeUnit.SECONDS);
                var modified = Assertions.assertInstanceOf(FetchResult.Modified.class, fetchResult);
                Assertions.assertTrue(modified.reply().snapshot().available());
                Assertions.assertEquals(1_700_000_000_000L, modified.reply().lastUpdated());
            }
        }
    }

    @Test
    void pollerCloseAbortsInFlightRequestSynchronouslyWithoutClosingSharedHttpClient() throws Exception {
        try (
            var server = server();
            var shared = new BoundedHttpClient()
        ) {
            var client = new BazaarMarketClient(
                shared, false, uri(server), Duration.ofSeconds(5), Duration.ofSeconds(10),
                1024 * 1024, () -> {});
            var scheduler = Executors.newSingleThreadScheduledExecutor();
            var poller = new BazaarPoller(
                _ -> {}, () -> {}, () -> {}, () -> {},
                client, scheduler, Runnable::run, () -> 1_700_000_000_000L);
            try {
                poller.start();
                try (var socket = server.accept()) {
                    readRequest(socket);
                    poller.close();
                    assertClosed(socket);
                    Assertions.assertTrue(scheduler.awaitTermination(3, TimeUnit.SECONDS));
                    Assertions.assertThrows(RejectedExecutionException.class, () -> client.fetch(null));
                    Assertions.assertFalse(shared.isClosed(),
                        "Closing BazaarPoller must not shut down an injected shared BoundedHttpClient");
                }
            } finally {
                poller.close();
                client.close();
                Assertions.assertTrue(scheduler.awaitTermination(3, TimeUnit.SECONDS));
            }
        }
    }

    @Test
    void shutdownCompletesAndClearsAdmittedQueuedRequest() throws Exception {
        var releaseEntered = new CountDownLatch(1);
        var holdWorkerInRelease = new CountDownLatch(1);
        var firstRelease = new AtomicBoolean(true);
        try (
            var server = server();
            var shared = new BoundedHttpClient()
        ) {
            var client = new BazaarMarketClient(
                shared, false, uri(server), Duration.ofSeconds(5), Duration.ofSeconds(10),
                1024 * 1024, () -> {
                    if (firstRelease.compareAndSet(true, false)) {
                        releaseEntered.countDown();
                        try {
                            holdWorkerInRelease.await(3, TimeUnit.SECONDS);
                        } catch (InterruptedException _) {
                            Thread.currentThread().interrupt();
                        }
                    }
                });
            try {
                var first = client.fetch(null);
                try (var socket = server.accept()) {
                    readRequest(socket);
                    respondValid(socket);
                    var modified = Assertions.assertInstanceOf(
                        FetchResult.Modified.class, first.get(2, TimeUnit.SECONDS));
                    Assertions.assertTrue(modified.reply().snapshot().available());
                }

                // Worker is held inside onSlotReleased after clearing activeFlight, so the next request sits queued.
                Assertions.assertTrue(releaseEntered.await(2, TimeUnit.SECONDS));
                var queued = client.fetch(null);
                client.close();
                holdWorkerInRelease.countDown();

                var failure = Assertions.assertThrows(ExecutionException.class, () -> queued.get(2, TimeUnit.SECONDS));
                Assertions.assertInstanceOf(RejectedExecutionException.class, failure.getCause());
                Assertions.assertFalse(client.hasActiveRequest());
            } finally {
                holdWorkerInRelease.countDown();
                client.close();
            }
        }
    }

    @Test
    void oversizedDeclaredContentLengthAndMalformedGzipAbortWithoutDraining() throws Exception {
        var released = new CountDownLatch(1);
        try (
            var server = server();
            var shared = new BoundedHttpClient();
            var client = new BazaarMarketClient(
                shared, false, uri(server), Duration.ofSeconds(5), Duration.ofSeconds(10),
                2048, released::countDown)
        ) {
            var oversized = client.fetch(null);
            try (var socket = server.accept()) {
                readRequest(socket);
                socket.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Length: 200000000\r\n"
                    + "Connection: close\r\n\r\n{").getBytes(StandardCharsets.US_ASCII));
                socket.getOutputStream().flush();

                var failure = Assertions.assertThrows(ExecutionException.class,
                    () -> oversized.get(2, TimeUnit.SECONDS));
                Assertions.assertInstanceOf(IOException.class, failure.getCause());
                Assertions.assertTrue(failure.getCause().getMessage().contains("maximum size limit"));
                assertClosed(socket);
            }
            Assertions.assertTrue(released.await(2, TimeUnit.SECONDS));

            var malformed = client.fetch(null);
            try (var socket = server.accept()) {
                readRequest(socket);
                var out = socket.getOutputStream();
                String headers = String.join(
                    "\r\n",
                    "HTTP/1.1 200 OK",
                    "Content-Encoding: gzip",
                    "Content-Length: 1024",
                    "Connection: close",
                    "",
                    "");
                out.write(headers.getBytes(StandardCharsets.US_ASCII));
                // Valid 10-byte gzip header followed by an invalid deflate block type (bits 11).
                out.write(new byte[]{0x1F, (byte) 0x8B, 0x08, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
                    0x07, 0x00, 0x00, 0x00});
                out.flush();

                var failure = Assertions.assertThrows(ExecutionException.class,
                    () -> malformed.get(2, TimeUnit.SECONDS));
                Assertions.assertInstanceOf(ZipException.class, failure.getCause());
                assertClosed(socket);
            }
        }
    }

    @Test
    void streamsGzippedBazaarResponseAndExtractsTimingMetadata() throws Exception {
        String body = """
            {"success":true,"lastUpdated":1700000000123,"products":{"ENCHANTED_DIAMOND":{
                "sell_summary":[{"pricePerUnit":1234.5,"amount":100,"orders":3}],
                "buy_summary":[{"pricePerUnit":1240.0,"amount":80,"orders":2}],
                "quick_status":{"sellOrders":10,"sellVolume":500,"sellMovingWeek":5000,
                                "buyOrders":8,"buyVolume":400,"buyMovingWeek":4000}
            }}}
            """;
        byte[] compressed;
        try (var baos = new ByteArrayOutputStream(); var gzip = new GZIPOutputStream(baos)) {
            gzip.write(body.getBytes(StandardCharsets.UTF_8));
            gzip.finish();
            compressed = baos.toByteArray();
        }

        var monoClock = new AtomicLong(5_000L);
        try (
            var server = server();
            var shared = new BoundedHttpClient();
            var client = new BazaarMarketClient(
                shared, false, uri(server), Duration.ofSeconds(5), Duration.ofSeconds(10),
                1024 * 1024, monoClock::get, () -> {})
        ) {
            CompletableFuture<FetchResult> future = client.fetch(null);
            try (var socket = server.accept()) {
                String requestHeaders = readRequest(socket);
                Assertions.assertFalse(requestHeaders.contains("If-Modified-Since:"));
                monoClock.set(5_040L);
                var out = socket.getOutputStream();
                String headers = String.join(
                    "\r\n",
                    "HTTP/1.1 200 OK",
                    "Date: Tue, 14 Nov 2023 22:13:20 GMT",
                    "Last-Modified: Tue, 14 Nov 2023 22:13:20 GMT",
                    "Age: 0",
                    "Content-Encoding: gzip",
                    "Content-Length: " + compressed.length,
                    "Connection: close",
                    "",
                    "");
                out.write(headers.getBytes(StandardCharsets.US_ASCII));
                out.write(compressed);
                out.flush();
            }
            var modified = Assertions.assertInstanceOf(FetchResult.Modified.class, future.get(2, TimeUnit.SECONDS));
            ParsedMarketReply reply = modified.reply();
            Assertions.assertEquals(1_700_000_000_123L, reply.lastUpdated());
            var id = ProductIdentity.fromRuntime("Enchanted Diamond", "ENCHANTED_DIAMOND", null);
            Assertions.assertEquals(1234.5, reply.snapshot().highestBuyOrderPrice(id).orElseThrow());
            Assertions.assertEquals(1240.0, reply.snapshot().lowestSellOfferPrice(id).orElseThrow());

            var meta = modified.metadata();
            Assertions.assertEquals("Tue, 14 Nov 2023 22:13:20 GMT", meta.lastModified());
            Assertions.assertEquals(1_700_000_000_000L, meta.lastModifiedEpochMs());
            Assertions.assertEquals(1_700_000_000_000L, meta.serverDateEpochMs());
            Assertions.assertEquals(0L, meta.ageSeconds());
            Assertions.assertEquals(5_000L, meta.sentAtMonoMs());
            Assertions.assertEquals(5_040L, meta.headersAtMonoMs());
        }
    }

    @Test
    void conditionalRequestSendsIfModifiedSinceAndBypassesBodyOn304EvenWithGzipAndContentLength() throws Exception {
        String validator = "Tue, 14 Nov 2023 22:13:20 GMT";
        try (
            var server = server();
            var shared = new BoundedHttpClient();
            // Tiny max-bytes cap proves 304 never inspects representation Content-Length or opens gzip.
            var client = new BazaarMarketClient(
                shared, false, uri(server), Duration.ofSeconds(5), Duration.ofSeconds(10),
                128, () -> {})
        ) {
            var future = client.fetch(validator);
            try (var socket = server.accept()) {
                String requestHeaders = readRequest(socket);
                Assertions.assertTrue(requestHeaders.contains("If-Modified-Since: " + validator));
                String headers = String.join(
                    "\r\n",
                    "HTTP/1.1 304 Not Modified",
                    "Date: Tue, 14 Nov 2023 22:13:35 GMT",
                    "Last-Modified: " + validator,
                    "Age: 15",
                    "Content-Encoding: gzip",
                    "Content-Length: 507959",
                    "Connection: close",
                    "",
                    "");
                socket.getOutputStream().write(headers.getBytes(StandardCharsets.US_ASCII));
                socket.getOutputStream().flush();
            }
            var notModified = Assertions.assertInstanceOf(
                FetchResult.NotModified.class, future.get(2, TimeUnit.SECONDS));
            Assertions.assertEquals(validator, notModified.metadata().lastModified());
            Assertions.assertEquals(1_700_000_000_000L, notModified.metadata().lastModifiedEpochMs());
            Assertions.assertEquals(1_700_000_015_000L, notModified.metadata().serverDateEpochMs());
            Assertions.assertEquals(15L, notModified.metadata().ageSeconds());
        }
    }

    @Test
    void invalidLastModifiedAndDateHeadersAreIgnoredGracefully() throws Exception {
        try (
            var server = server();
            var shared = new BoundedHttpClient();
            var client = new BazaarMarketClient(
                shared, false, uri(server), Duration.ofSeconds(5), Duration.ofSeconds(10),
                1024 * 1024, () -> {})
        ) {
            var future = client.fetch(null);
            try (var socket = server.accept()) {
                readRequest(socket);
                String body = """
                    {"success":true,"lastUpdated":1700000000000,"products":{"TEST":{
                        "sell_summary":[{"pricePerUnit":100,"amount":100,"orders":2}],
                        "buy_summary":[{"pricePerUnit":120,"amount":100,"orders":2}]
                    }}}
                    """;
                String response = String.join(
                    "\r\n",
                    "HTTP/1.1 200 OK",
                    "Date: not-a-date",
                    "Last-Modified: garbage",
                    "Age: -5",
                    "Content-Length: " + body.length(),
                    "Connection: close",
                    "",
                    body);
                socket.getOutputStream().write(response.getBytes(StandardCharsets.US_ASCII));
                socket.getOutputStream().flush();
            }
            var modified = Assertions.assertInstanceOf(FetchResult.Modified.class, future.get(2, TimeUnit.SECONDS));
            Assertions.assertNull(modified.metadata().lastModified());
            Assertions.assertNull(modified.metadata().lastModifiedEpochMs());
            Assertions.assertNull(modified.metadata().serverDateEpochMs());
            Assertions.assertNull(modified.metadata().ageSeconds());
        }
    }

    private static ServerSocket server() throws IOException {
        var server = new ServerSocket(0, 4, Inet4Address.ofLiteral("127.0.0.1"));
        server.setSoTimeout(3_000);
        return server;
    }

    private static URI uri(ServerSocket server) {
        return URI.create("http://127.0.0.1:" + server.getLocalPort() + "/bazaar");
    }

    private static String readRequest(Socket socket) throws IOException {
        socket.setSoTimeout(2_000);
        var headers = new StringBuilder();
        while (!headers.toString().endsWith("\r\n\r\n")) {
            int next = socket.getInputStream().read();
            if (next < 0) {
                break;
            }
            headers.append((char) next);
        }
        String text = headers.toString();
        Assertions.assertTrue(text.endsWith("\r\n\r\n"), "Request ended before HTTP headers");
        return text;
    }

    private static void respondValid(Socket socket) throws IOException {
        String body = """
            {"success":true,"lastUpdated":1700000000000,"products":{"TEST":{
                "sell_summary":[{"pricePerUnit":100,"amount":100,"orders":2}],
                "buy_summary":[{"pricePerUnit":120,"amount":100,"orders":2}]
            }}}
            """;
        socket.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Length: " + body.length()
            + "\r\nConnection: close\r\n\r\n" + body).getBytes(StandardCharsets.US_ASCII));
        socket.getOutputStream().flush();
    }

    private static void assertClosed(Socket socket) throws IOException {
        socket.setSoTimeout(2_000);
        try {
            Assertions.assertEquals(-1, socket.getInputStream().read(), "HTTP abort must close the real socket");
        } catch (SocketException _) {
            // Peer connection reset is also valid on HTTP abort.
        }
    }
}
