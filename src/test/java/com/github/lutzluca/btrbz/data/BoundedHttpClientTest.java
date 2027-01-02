package com.github.lutzluca.btrbz.data;

import com.github.lutzluca.btrbz.ManualScheduledExecutor;
import com.github.lutzluca.btrbz.data.BoundedHttpClient.BodyPolicy;
import com.github.lutzluca.btrbz.data.BoundedHttpClient.HttpStatusException;
import com.github.lutzluca.btrbz.data.BoundedHttpClient.RequestHandle;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class BoundedHttpClientTest {

    @Test
    void boundedInputStreamSkipEnforcesMaximumByteLimit() throws IOException {
        byte[] data = new byte[128];
        try (var bounded = BoundedHttpStreams.openBoundedRaw(new ByteArrayInputStream(data), 64)) {
            Assertions.assertEquals(64L, bounded.skip(64));
            Assertions.assertThrows(IOException.class, () -> bounded.skip(1));
        }
    }

    @Test
    void gzipHeaderTimeoutIsWrappedAsTimeoutException() throws Exception {
        var deadlines = new ManualScheduledExecutor();
        var headersSent = new CountDownLatch(1);
        var worker = Executors.newSingleThreadExecutor();
        try (
            var server = server();
            var rawHttp = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
            var client = new BoundedHttpClient(rawHttp, deadlines, false, false)
        ) {
            var request = HttpRequest.newBuilder(uri(server, "/gzip-stall"))
                .timeout(Duration.ofSeconds(15))
                .header("Accept-Encoding", "gzip")
                .GET()
                .build();
            var pending = CompletableFuture.supplyAsync(() -> {
                try {
                    return client.getJson(request, BodyPolicy.bodyTimeout(1024, Duration.ofSeconds(10), true),
                        reader -> {
                            reader.beginObject();
                            reader.endObject();
                            return "ok";
                        });
                } catch (IOException err) {
                    throw new java.io.UncheckedIOException(err);
                }
            }, worker);

            try (var socket = server.accept()) {
                readRequest(socket);
                // Advertise gzip encoding, then stall before sending the 10-byte GZIP header.
                String headers = String.join(
                    "\r\n",
                    "HTTP/1.1 200 OK",
                    "Content-Encoding: gzip",
                    "Content-Length: 100",
                    "Connection: close",
                    "",
                    "");
                socket.getOutputStream().write(headers.getBytes(StandardCharsets.US_ASCII));
                socket.getOutputStream().flush();
                headersSent.countDown();

                Assertions.assertTrue(headersSent.await(2, TimeUnit.SECONDS));
                deadlines.fireNext(3, TimeUnit.SECONDS);

                var err = Assertions.assertThrows(ExecutionException.class, () -> pending.get(3, TimeUnit.SECONDS));
                Assertions.assertInstanceOf(HttpTimeoutException.class, err.getCause().getCause());
                assertClosed(socket);
            }
        } finally {
            worker.shutdownNow();
        }
    }

    @Test
    void notModifiedInspectsStatusAndEtagBeforeOpeningBodyOrCheckingContentLength() throws Exception {
        try (
            var server = server();
            var client = new BoundedHttpClient()
        ) {
            var worker = Executors.newSingleThreadExecutor();
            try {
                var pending = CompletableFuture.supplyAsync(() -> {
                    try {
                        var request = HttpRequest.newBuilder(uri(server, "/commit")).GET().build();
                        return client.execute(request, BodyPolicy.bodyTimeout(16, Duration.ofSeconds(5), true),
                            response -> {
                                Assertions.assertEquals(304, response.statusCode());
                                return response.headers().firstValue("ETag").orElse("");
                            });
                    } catch (IOException err) {
                        throw new java.io.UncheckedIOException(err);
                    }
                }, worker);

                try (var socket = server.accept()) {
                    readRequest(socket);
                    // 304 can carry the representation Content-Length (> limit) and Content-Encoding without a body.
                    String headers = String.join(
                        "\r\n",
                        "HTTP/1.1 304 Not Modified",
                        "ETag: \"abc123\"",
                        "Content-Encoding: gzip",
                        "Content-Length: 999999",
                        "Connection: close",
                        "",
                        "");
                    socket.getOutputStream().write(headers.getBytes(StandardCharsets.US_ASCII));
                    socket.getOutputStream().flush();
                }

                Assertions.assertEquals("\"abc123\"", pending.get(3, TimeUnit.SECONDS));
            } finally {
                worker.shutdownNow();
            }
        }
    }

    @Test
    void rejectsHttpErrorStatusBeforeDecodingOversizedOrMalformedBody() throws Exception {
        try (
            var server = server();
            var client = new BoundedHttpClient()
        ) {
            var worker = Executors.newSingleThreadExecutor();
            try {
                var pending = CompletableFuture.supplyAsync(() -> {
                    try {
                        var request = HttpRequest.newBuilder(uri(server, "/rate-limited")).GET().build();
                        return client.getJson(request, BodyPolicy.totalTimeout(64, Duration.ofSeconds(5), true),
                            _ -> "unexpected");
                    } catch (IOException err) {
                        throw new java.io.UncheckedIOException(err);
                    }
                }, worker);

                try (var socket = server.accept()) {
                    readRequest(socket);
                    socket.getOutputStream().write(("HTTP/1.1 429 Too Many Requests\r\nContent-Encoding: gzip\r\n"
                        + "Content-Length: 500000\r\nConnection: close\r\n\r\nnot-gzip")
                            .getBytes(StandardCharsets.US_ASCII));
                    socket.getOutputStream().flush();
                }

                var err = Assertions.assertThrows(ExecutionException.class, () -> pending.get(3, TimeUnit.SECONDS));
                var statusErr = Assertions.assertInstanceOf(HttpStatusException.class, err.getCause().getCause());
                Assertions.assertEquals(429, statusErr.statusCode());
            } finally {
                worker.shutdownNow();
            }
        }
    }

    @Test
    void handleCancelAndClientCloseAbortActiveRequestsWithoutHanging() throws Exception {
        var deadlines = new ManualScheduledExecutor();
        var worker = Executors.newSingleThreadExecutor();
        try (
            var server = server();
            var rawHttp = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
            var client = new BoundedHttpClient(rawHttp, deadlines, false, false)
        ) {
            var handle = new RequestHandle();
            var pending = CompletableFuture.supplyAsync(() -> {
                try {
                    var request = HttpRequest.newBuilder(uri(server, "/hang")).GET().build();
                    return client.getJson(request, BodyPolicy.totalTimeout(1024, Duration.ofSeconds(30), true),
                        handle, _ -> "never");
                } catch (IOException err) {
                    throw new java.io.UncheckedIOException(err);
                }
            }, worker);

            try (var socket = server.accept()) {
                readRequest(socket);
                handle.cancel();
                Assertions.assertThrows(ExecutionException.class, () -> pending.get(3, TimeUnit.SECONDS));
                assertClosed(socket);
            }

            // Shared client remains usable after cancelling one handle.
            byte[] gz = gzip("{\"ok\":true}");
            var second = CompletableFuture.supplyAsync(() -> {
                try {
                    var request = HttpRequest.newBuilder(uri(server, "/ok"))
                        .header("Accept-Encoding", "gzip").GET().build();
                    return client.getJson(request, BodyPolicy.totalTimeout(1024, Duration.ofSeconds(10), true),
                        reader -> {
                            reader.beginObject();
                            Assertions.assertEquals("ok", reader.nextName());
                            boolean val = reader.nextBoolean();
                            reader.endObject();
                            return val;
                        });
                } catch (IOException err) {
                    throw new java.io.UncheckedIOException(err);
                }
            }, worker);
            try (var socket = server.accept()) {
                readRequest(socket);
                var out = socket.getOutputStream();
                out.write(("HTTP/1.1 200 OK\r\nContent-Encoding: gzip\r\nContent-Length: " + gz.length
                    + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                out.write(gz);
                out.flush();
            }
            Assertions.assertTrue(second.get(3, TimeUnit.SECONDS));

            // Keep a request stalled in flight when closing so close() must abort active calls directly
            // without relying on HttpClient.shutdownNow().
            var stalledOnClose = CompletableFuture.supplyAsync(() -> {
                try {
                    var request = HttpRequest.newBuilder(uri(server, "/hang-on-close")).GET().build();
                    return client.getJson(request, BodyPolicy.totalTimeout(1024, Duration.ofSeconds(30), true),
                        _ -> "never");
                } catch (IOException err) {
                    throw new java.io.UncheckedIOException(err);
                }
            }, worker);

            try (var socket = server.accept()) {
                readRequest(socket);
                client.close();
                var err = Assertions.assertThrows(
                    ExecutionException.class, () -> stalledOnClose.get(3, TimeUnit.SECONDS));
                Assertions.assertInstanceOf(IOException.class, err.getCause().getCause());
                Assertions.assertTrue(err.getCause().getCause().getMessage().contains("closed"),
                    err.getCause().getCause().getMessage());
                assertClosed(socket);
            }

            Assertions.assertTrue(client.isClosed());
            Assertions.assertThrows(IOException.class, () -> client.getJson(
                HttpRequest.newBuilder(uri(server, "/after-close")).GET().build(),
                BodyPolicy.totalTimeout(1024, Duration.ofSeconds(5), true),
                _ -> "closed"));
        } finally {
            worker.shutdownNow();
        }
    }

    private static ServerSocket server() throws IOException {
        var server = new ServerSocket(0, 4, Inet4Address.ofLiteral("127.0.0.1"));
        server.setSoTimeout(3_000);
        return server;
    }

    private static URI uri(ServerSocket server, String path) {
        return URI.create("http://127.0.0.1:" + server.getLocalPort() + path);
    }

    private static void readRequest(Socket socket) throws IOException {
        socket.setSoTimeout(2_000);
        var headers = new StringBuilder();
        while (!headers.toString().endsWith("\r\n\r\n")) {
            int next = socket.getInputStream().read();
            if (next < 0) {
                break;
            }
            headers.append((char) next);
        }
        Assertions.assertTrue(headers.toString().endsWith("\r\n\r\n"), "Request ended before HTTP headers");
    }

    private static byte[] gzip(String text) throws IOException {
        try (var baos = new ByteArrayOutputStream(); var gz = new GZIPOutputStream(baos)) {
            gz.write(text.getBytes(StandardCharsets.UTF_8));
            gz.finish();
            return baos.toByteArray();
        }
    }

    private static void assertClosed(Socket socket) throws IOException {
        socket.setSoTimeout(2_000);
        try {
            Assertions.assertEquals(-1, socket.getInputStream().read(), "Abort must close the real socket");
        } catch (SocketException _) {
            // Peer connection reset is also valid on HTTP abort.
        }
    }
}
