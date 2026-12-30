package com.github.lutzluca.btrbz.data;

import com.github.lutzluca.btrbz.ManualScheduledExecutor;
import com.github.lutzluca.btrbz.mixin.SkyBlockBazaarReplyAccessor;
import com.google.gson.Gson;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPOutputStream;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import net.hypixel.api.HypixelAPI;
import net.hypixel.api.reply.skyblock.SkyBlockBazaarReply;
import org.apache.http.conn.DnsResolver;
import org.apache.http.impl.conn.SystemDefaultDnsResolver;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class BoundedBazaarHttpClientTest {
    @Test
    void linkageErrorCompletesTheFutureAndReleasesRequestCapacity() throws Exception {
        try (var server = server()) {
            var error = new LinkageError("HTTP stack linkage failure");
            var failOnce = new AtomicBoolean(true);
            DnsResolver dns = _ -> {
                if (failOnce.getAndSet(false)) {
                    throw error;
                }
                return new InetAddress[]{Inet4Address.ofLiteral("127.0.0.1")};
            };
            var deadlines = new ManualScheduledExecutor();
            var released = new AtomicReference<>(new CountDownLatch(1));
            var transport = new BoundedBazaarHttpClient(1_000, 3_000, 10_000, dns, deadlines,
                () -> released.get().countDown());
            String endpoint = "http://bazaar.test:" + server.getLocalPort() + "/bazaar";
            try {
                var result = transport.makeRequest(endpoint);
                var failure = Assertions.assertThrows(ExecutionException.class,
                    () -> result.get(2, TimeUnit.SECONDS));
                Assertions.assertSame(error, failure.getCause());
                Assertions.assertTrue(released.get().await(2, TimeUnit.SECONDS));

                // Apache closes its connection pool on Error, but transport admission must reopen.
                var retry = transport.makeRequest(endpoint);
                Assertions.assertThrows(ExecutionException.class, () -> retry.get(2, TimeUnit.SECONDS));
            } finally {
                transport.shutdown();
            }
        }
    }

    @Test
    void totalDeadlineCompletesDuringBlockedDnsWithoutReleasingPhysicalCapacity() throws Exception {
        try (var server = server()) {
            var dns = new BlockedDns();
            var deadlines = new ManualScheduledExecutor();
            var released = new CountDownLatch(1);
            var transport = new BoundedBazaarHttpClient(1_000, 3_000, 10_000, dns, deadlines, released::countDown);
            var responder = Executors.newSingleThreadExecutor();
            try {
                var raw = transport.makeRequest("http://bazaar.test:" + server.getLocalPort() + "/expired");
                Assertions.assertTrue(dns.entered.await(2, TimeUnit.SECONDS));
                deadlines.fireNext(2, TimeUnit.SECONDS);
                var failure = Assertions.assertThrows(ExecutionException.class, () -> raw.get(2, TimeUnit.SECONDS));
                Assertions.assertInstanceOf(TimeoutException.class, failure.getCause());
                Assertions.assertThrows(RejectedExecutionException.class, () -> transport.makeRequest(url(server)));

                var received = responder.submit(() -> {
                    for (int attempt = 0; attempt < 2; attempt++) {
                        try (var socket = server.accept()) {
                            String headers = readHeaders(socket);
                            if (!headers.isEmpty()) {
                                respond(socket);
                                return headers;
                            }
                        }
                    }
                    throw new AssertionError("Recovery request never reached the server");
                });
                dns.release.countDown();
                Assertions.assertTrue(released.await(2, TimeUnit.SECONDS));
                var recovery = transport.makeRequest(url(server).replace("/bazaar", "/recovered"));
                Assertions.assertEquals(200, recovery.get(2, TimeUnit.SECONDS).getStatusCode());
                Assertions.assertTrue(received.get(2, TimeUnit.SECONDS).startsWith("GET /recovered "),
                    "The expired request must not send HTTP after DNS returns");
            } finally {
                dns.release.countDown();
                transport.shutdown();
                server.close();
                responder.shutdownNow();
                Assertions.assertTrue(responder.awaitTermination(3, TimeUnit.SECONDS));
            }
        }
    }

    @Test
    void stopBeforeSdkAdmissionAbortsTheLaterPhysicalRequestAndAllowsRestart() throws Exception {
        try (var server = server()) {
            var beforeAdmission = new CountDownLatch(1);
            var admit = new CountDownLatch(1);
            var returnStage = new CountDownLatch(1);
            var staleReleased = new CountDownLatch(1);
            var first = new AtomicBoolean(true);
            var staleStage = new CompletableFuture<CompletableFuture<SkyBlockBazaarReply>>();
            var deadlines = new ManualScheduledExecutor();
            var transport = new BoundedBazaarHttpClient(1_000, 10_000, 10_000,
                SystemDefaultDnsResolver.INSTANCE, deadlines, staleReleased::countDown);
            var api = new HypixelAPI(transport) {
                @Override
                public CompletableFuture<SkyBlockBazaarReply> getSkyBlockBazaar() {
                    if (first.compareAndSet(true, false)) {
                        beforeAdmission.countDown();
                        await(admit);
                        CompletableFuture<SkyBlockBazaarReply> stage = transport.makeRequest(url(server))
                            .thenApply(response -> new Gson().fromJson(response.getBody(), Reply.class));
                        staleStage.complete(stage);
                        await(returnStage);
                        return stage;
                    }
                    return transport.makeRequest(url(server))
                        .thenApply(response -> new Gson().fromJson(response.getBody(), Reply.class));
                }
            };
            var pollerScheduler = new ManualScheduledExecutor();
            var initialPollerThread = Executors.newSingleThreadExecutor();
            var recovered = new CompletableFuture<BazaarPoller.MarketReply>();
            var poller = new BazaarPoller(recovered::complete, () -> {}, () -> {}, () -> {}, api,
                pollerScheduler, Runnable::run, () -> 1_700_000_000_000L, transport::abortCurrentRequest);
            try {
                poller.start();
                var firstPollTask = pollerScheduler.awaitNext(2, TimeUnit.SECONDS);
                initialPollerThread.execute(firstPollTask::run);
                Assertions.assertTrue(beforeAdmission.await(2, TimeUnit.SECONDS));

                poller.stop();
                pollerScheduler.fireNext(2, TimeUnit.SECONDS);
                poller.start();
                var restartPollTask = pollerScheduler.awaitNext(2, TimeUnit.SECONDS);
                admit.countDown();
                try (var staleSocket = server.accept()) {
                    readRequest(staleSocket);
                    returnStage.countDown();
                    assertClosed(staleSocket);
                    Assertions.assertNotNull(staleStage.get(2, TimeUnit.SECONDS)
                        .handle((_, error) -> error).get(2, TimeUnit.SECONDS));
                    Assertions.assertTrue(staleReleased.await(2, TimeUnit.SECONDS));

                    restartPollTask.run();
                    try (var currentSocket = server.accept()) {
                        readRequest(currentSocket);
                        respond(currentSocket);
                        pollerScheduler.fireNext(2, TimeUnit.SECONDS);
                        Assertions.assertTrue(recovered.get(2, TimeUnit.SECONDS).snapshot().available());
                    }
                }
            } finally {
                admit.countDown();
                returnStage.countDown();
                poller.close();
                transport.shutdown();
                initialPollerThread.shutdownNow();
                Assertions.assertTrue(initialPollerThread.awaitTermination(3, TimeUnit.SECONDS));
            }
        }
    }

    @Test
    void slowBodyTrickleStillHitsTheTotalDeadline() throws Exception {
        try (var server = server()) {
            var deadlines = new ManualScheduledExecutor();
            var released = new CountDownLatch(1);
            var transport = new BoundedBazaarHttpClient(1_000, 3_000, 10_000,
                SystemDefaultDnsResolver.INSTANCE, deadlines, released::countDown);
            try {
                var result = transport.makeRequest(url(server));
                try (var socket = server.accept()) {
                    readRequest(socket);
                    Assertions.assertThrows(RejectedExecutionException.class,
                        () -> transport.makeRequest(url(server)));
                    socket.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Length: 10000\r\n"
                        + "Connection: close\r\n\r\nx").getBytes(StandardCharsets.US_ASCII));
                    socket.getOutputStream().flush();

                    deadlines.fireNext(2, TimeUnit.SECONDS);
                    var failure = Assertions.assertThrows(ExecutionException.class,
                        () -> result.get(2, TimeUnit.SECONDS));
                    Assertions.assertInstanceOf(TimeoutException.class, failure.getCause());
                    assertClosed(socket);
                }
                Assertions.assertTrue(released.await(2, TimeUnit.SECONDS));
                var recovered = transport.makeRequest(url(server));
                try (var socket = server.accept()) {
                    readRequest(socket);
                    respond(socket);
                    Assertions.assertEquals(200, recovered.get(2, TimeUnit.SECONDS).getStatusCode());
                }
            } finally {
                transport.shutdown();
            }
        }
    }

    @Test
    void cancellingSdkComposedFutureKeepsPhysicalCapacityUntilExplicitAbort() throws Exception {
        try (var server = server()) {
            var deadlines = new ManualScheduledExecutor();
            var released = new CountDownLatch(1);
            var transport = new BoundedBazaarHttpClient(1_000, 3_000, 3_000,
                SystemDefaultDnsResolver.INSTANCE, deadlines, released::countDown);
            var api = localApi(transport, url(server));
            try {
                var composed = api.getSkyBlockBazaar();
                try (var socket = server.accept()) {
                    readRequest(socket);
                    composed.cancel(true);
                    Assertions.assertTrue(transport.hasActiveRequest());
                    Assertions.assertEquals(1L, released.getCount());
                    Assertions.assertThrows(RejectedExecutionException.class, api::getSkyBlockBazaar);
                    transport.abortCurrentRequest();
                    assertClosed(socket);
                }
                Assertions.assertTrue(released.await(2, TimeUnit.SECONDS));
                var recovered = transport.makeRequest(url(server));
                try (var socket = server.accept()) {
                    readRequest(socket);
                    respond(socket);
                    Assertions.assertEquals(200, recovered.get(3, TimeUnit.SECONDS).getStatusCode());
                }
            } finally {
                api.shutdown();
            }
        }
    }

    @Test
    void pollerCloseAbortsItsPhysicalRequestAndClosesAdmission() throws Exception {
        try (var server = server()) {
            var transport = new BoundedBazaarHttpClient(1_000, 4_000, 4_000);
            var scheduler = Executors.newSingleThreadScheduledExecutor();
            var poller = new BazaarPoller(_ -> {}, () -> {}, () -> {}, () -> {},
                localApi(transport, url(server)), scheduler, Runnable::run, () -> 1_700_000_000_000L,
                transport::abortCurrentRequest);
            try {
                poller.start();
                try (var socket = server.accept()) {
                    readRequest(socket);
                    poller.close();
                    assertClosed(socket);
                    Assertions.assertTrue(scheduler.awaitTermination(3, TimeUnit.SECONDS));
                    Assertions.assertThrows(RejectedExecutionException.class,
                        () -> transport.makeRequest(url(server)));
                }
            } finally {
                poller.close();
                transport.shutdown();
                Assertions.assertTrue(scheduler.awaitTermination(3, TimeUnit.SECONDS));
            }
        }
    }

    @Test
    void shutdownCompletesAndClearsAdmittedQueuedRequest() throws Exception {
        try (var server = server()) {
            var releaseEntered = new CountDownLatch(1);
            var holdWorkerInRelease = new CountDownLatch(1);
            var firstRelease = new AtomicBoolean(true);
            var deadlines = new ManualScheduledExecutor();
            var transport = new BoundedBazaarHttpClient(1_000, 3_000, 10_000,
                SystemDefaultDnsResolver.INSTANCE, deadlines, () -> {
                    if (firstRelease.compareAndSet(true, false)) {
                        releaseEntered.countDown();
                        try {
                            holdWorkerInRelease.await(3, TimeUnit.SECONDS);
                        } catch (InterruptedException _) {
                            // shutdownNow() interrupts the worker thread during teardown.
                            Thread.currentThread().interrupt();
                        }
                    }
                });
            try {
                var first = transport.makeRequest(url(server));
                try (var socket = server.accept()) {
                    readRequest(socket);
                    respond(socket);
                    Assertions.assertEquals(200, first.get(2, TimeUnit.SECONDS).getStatusCode());
                }

                // Worker is held inside onSlotReleased after clearing activeRequest, so the next request sits queued.
                Assertions.assertTrue(releaseEntered.await(2, TimeUnit.SECONDS));
                var queued = transport.makeRequest(url(server));
                transport.shutdown();
                holdWorkerInRelease.countDown();

                var failure = Assertions.assertThrows(ExecutionException.class,
                    () -> queued.get(2, TimeUnit.SECONDS));
                Assertions.assertInstanceOf(RejectedExecutionException.class, failure.getCause());
                Assertions.assertFalse(transport.hasActiveRequest());
            } finally {
                holdWorkerInRelease.countDown();
                transport.shutdown();
            }
        }
    }

    @Test
    void readStreamUtf8HandlesExactLengthGrowthAndSplitMultiByteUtf8() throws IOException {
        var empty = BoundedBazaarHttpClient.readStreamUtf8(new ByteArrayInputStream(new byte[0]), 4096);
        Assertions.assertEquals("", empty.body());
        Assertions.assertEquals(0, empty.byteLength());

        // Multi-byte UTF-8 characters spanning buffer growth and tiny chunk boundaries.
        String payload = "{\"name\":\"Enchanted \u2726 Diamond \u00a76\u2605\"}".repeat(300);
        byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);

        var exact = BoundedBazaarHttpClient.readStreamUtf8(new ByteArrayInputStream(bytes), bytes.length);
        Assertions.assertEquals(payload, exact.body());
        Assertions.assertEquals(bytes.length, exact.byteLength());

        var chunkedStream = new InputStream() {
            private int pos;

            @Override
            public int read() {
                return this.pos < bytes.length ? (bytes[this.pos++] & 0xFF) : -1;
            }

            @Override
            public int read(byte[] dst, int off, int len) {
                if (this.pos >= bytes.length) {
                    return -1;
                }
                // Deliberately deliver 3-byte chunks to split multi-byte UTF-8 sequences across reads.
                int n = Math.min(Math.min(len, 3), bytes.length - this.pos);
                System.arraycopy(bytes, this.pos, dst, off, n);
                this.pos += n;
                return n;
            }
        };
        var grown = BoundedBazaarHttpClient.readStreamUtf8(chunkedStream, 4096);
        Assertions.assertEquals(payload, grown.body());
        Assertions.assertEquals(bytes.length, grown.byteLength());

        // Exact maxBytes succeeds, while one byte over fails cleanly.
        var atLimit = BoundedBazaarHttpClient.readStreamUtf8(new ByteArrayInputStream(bytes), 64, bytes.length);
        Assertions.assertEquals(bytes.length, atLimit.byteLength());
        Assertions.assertThrows(IOException.class, () -> BoundedBazaarHttpClient.readStreamUtf8(
            new ByteArrayInputStream(bytes), 64, bytes.length - 1));
    }

    @Test
    void oversizedDeclaredContentLengthAbortsImmediatelyWithoutDraining() throws Exception {
        try (var server = server()) {
            var released = new CountDownLatch(1);
            var transport = new BoundedBazaarHttpClient(1_000, 3_000, 10_000,
                SystemDefaultDnsResolver.INSTANCE, new ManualScheduledExecutor(), released::countDown);
            try {
                var responseFuture = transport.makeRequest(url(server));
                try (var socket = server.accept()) {
                    readRequest(socket);
                    socket.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Length: 200000000\r\n"
                        + "Connection: close\r\n\r\n{").getBytes(StandardCharsets.US_ASCII));
                    socket.getOutputStream().flush();

                    var failure = Assertions.assertThrows(ExecutionException.class,
                        () -> responseFuture.get(2, TimeUnit.SECONDS));
                    Assertions.assertInstanceOf(IOException.class, failure.getCause());
                    Assertions.assertTrue(failure.getCause().getMessage().contains("exceeded maximum size"));
                    assertClosed(socket);
                }
                Assertions.assertTrue(released.await(2, TimeUnit.SECONDS));
            } finally {
                transport.shutdown();
            }
        }
    }

    @Test
    void malformedGzipBodyAbortsBeforeClosingWithoutDrainingRemainingBytes() throws Exception {
        try (var server = server()) {
            var released = new CountDownLatch(1);
            var transport = new BoundedBazaarHttpClient(1_000, 10_000, 10_000,
                SystemDefaultDnsResolver.INSTANCE, new ManualScheduledExecutor(), released::countDown);
            try {
                var responseFuture = transport.makeRequest(url(server));
                try (var socket = server.accept()) {
                    readRequest(socket);
                    var out = socket.getOutputStream();
                    out.write(("HTTP/1.1 200 OK\r\nContent-Encoding: gzip\r\nContent-Length: 10000\r\n"
                        + "Connection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                    // Valid 10-byte gzip header followed by an invalid deflate block type (bits 11),
                    // leaving the remaining declared bytes unsent on the open socket.
                    out.write(new byte[]{0x1F, (byte) 0x8B, 0x08, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
                        0x07, 0x00, 0x00, 0x00});
                    out.flush();

                    var failure = Assertions.assertThrows(ExecutionException.class,
                        () -> responseFuture.get(2, TimeUnit.SECONDS));
                    Assertions.assertInstanceOf(IOException.class, failure.getCause());
                    assertClosed(socket);
                }
                Assertions.assertTrue(released.await(2, TimeUnit.SECONDS));
            } finally {
                transport.shutdown();
            }
        }
    }

    @Test
    void decodesGzippedUnknownLengthResponseCleanly() throws Exception {
        String expectedBody = """
            {"success":true,"products":{"TEST":{"name":"\u00a76Gold \u2726"}}}
            """.repeat(120);
        byte[] compressed;
        try (var baos = new ByteArrayOutputStream(); var gzip = new GZIPOutputStream(baos)) {
            gzip.write(expectedBody.getBytes(StandardCharsets.UTF_8));
            gzip.finish();
            compressed = baos.toByteArray();
        }

        try (var server = server()) {
            var transport = new BoundedBazaarHttpClient(1_000, 3_000, 10_000);
            try {
                var responseFuture = transport.makeRequest(url(server));
                try (var socket = server.accept()) {
                    readRequest(socket);
                    var out = socket.getOutputStream();
                    out.write(("HTTP/1.1 200 OK\r\nContent-Encoding: gzip\r\nContent-Length: " + compressed.length
                        + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                    out.write(compressed);
                    out.flush();
                }
                var response = responseFuture.get(2, TimeUnit.SECONDS);
                Assertions.assertEquals(200, response.getStatusCode());
                Assertions.assertEquals(expectedBody, response.getBody());
            } finally {
                transport.shutdown();
            }
        }
    }

    private static HypixelAPI localApi(BoundedBazaarHttpClient transport, String url) {
        return new HypixelAPI(transport) {
            @Override
            public CompletableFuture<SkyBlockBazaarReply> getSkyBlockBazaar() {
                return transport.makeRequest(url)
                    .thenApply(response -> new Gson().fromJson(response.getBody(), Reply.class));
            }
        };
    }

    private static ServerSocket server() throws IOException {
        var server = new ServerSocket(0, 2, Inet4Address.ofLiteral("127.0.0.1"));
        server.setSoTimeout(3_000);
        return server;
    }

    private static String url(ServerSocket server) {
        return "http://127.0.0.1:" + server.getLocalPort() + "/bazaar";
    }

    private static void readRequest(Socket socket) throws IOException {
        Assertions.assertTrue(readHeaders(socket).endsWith("\r\n\r\n"), "Request ended before HTTP headers");
    }

    private static void respond(Socket socket) throws IOException {
        String body = """
            {"success":true,"products":{"TEST":{
                "sell_summary":[{"pricePerUnit":100,"amount":100,"orders":2}],
                "buy_summary":[{"pricePerUnit":120,"amount":100,"orders":2}]
            }}}
            """;
        socket.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Length: " + body.length()
            + "\r\nConnection: close\r\n\r\n" + body).getBytes(StandardCharsets.US_ASCII));
        socket.getOutputStream().flush();
    }

    private static String readHeaders(Socket socket) throws IOException {
        socket.setSoTimeout(2_000);
        var headers = new StringBuilder();
        try {
            while (!headers.toString().endsWith("\r\n\r\n")) {
                int next = socket.getInputStream().read();
                if (next < 0) {
                    break;
                }
                headers.append((char) next);
            }
        } catch (SocketException _) {
            // An aborted DNS request may connect and reset without sending any HTTP bytes.
        }
        return headers.toString();
    }

    private static void await(CountDownLatch latch) {
        try {
            Assertions.assertTrue(latch.await(3, TimeUnit.SECONDS));
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Admission fixture interrupted", error);
        }
    }

    private static final class Reply extends SkyBlockBazaarReply implements SkyBlockBazaarReplyAccessor {
        // Plain JUnit does not apply the SDK timestamp accessor mixin.
        private final long receivedAt = 1_700_000_000_000L;

        @Override
        public long getLastUpdated() {
            return this.receivedAt;
        }
    }

    private static final class BlockedDns implements DnsResolver {
        private final CountDownLatch entered = new CountDownLatch(1);
        private final CountDownLatch release = new CountDownLatch(1);

        @Override
        public InetAddress[] resolve(String host) throws UnknownHostException {
            this.entered.countDown();
            boolean interrupted = false;
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while (true) {
                try {
                    if (!this.release.await(deadline - System.nanoTime(), TimeUnit.NANOSECONDS)) {
                        throw new UnknownHostException("Controlled DNS was not released");
                    }
                    break;
                } catch (InterruptedException _) {
                    // Model native DNS which cannot be forcibly stopped by Java interruption.
                    interrupted = true;
                }
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
            return new InetAddress[]{Inet4Address.ofLiteral("127.0.0.1")};
        }
    }

    private static void assertClosed(Socket socket) throws IOException {
        socket.setSoTimeout(2_000);
        try {
            Assertions.assertEquals(-1, socket.getInputStream().read(), "HTTP abort must close the real socket");
        } catch (SocketException _) {
            // Apache abort can reset the peer connection instead of sending a graceful EOF.
        }
    }
}
