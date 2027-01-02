package com.github.lutzluca.btrbz.data.neu;

import com.github.lutzluca.btrbz.data.BazaarTestFixtures;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Delayed;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NeuRepositoryClientTest {

    private static final String COMMIT_A = "aaaaaaa111111111111111111111111111111111";
    private static final String COMMIT_B = "bbbbbbb222222222222222222222222222222222";

    @TempDir
    Path tempDir;

    @Test
    void sharesSingleArchiveDownloadAcrossConcurrentAndSequentialReaders() throws Exception {
        var clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        var downloadStarted = new CountDownLatch(1);
        var allowFinish = new CountDownLatch(1);
        var downloadCalls = new AtomicInteger();

        var transport = new ScriptedTransport() {
            @Override
            public void downloadArchive(String commit, Path destination, long maxBytes) throws IOException {
                downloadCalls.incrementAndGet();
                downloadStarted.countDown();
                awaitLatch(allowFinish);
                writeMinimalNeuZip(destination, commit, Map.of("items/DIAMOND.json", "{\"internalname\":\"DIAMOND\"}"));
            }
        };

        try (
            var client = createClient(transport, clock, this.tempDir);
            var pool = Executors.newFixedThreadPool(2)
        ) {
            Future<Boolean> first = pool.submit(() -> client.withArchive(
                COMMIT_A, (archive, _) -> archive.entry("items/DIAMOND.json").isPresent()));
            Assertions.assertTrue(downloadStarted.await(5, TimeUnit.SECONDS));

            Future<Boolean> second = pool.submit(() -> client.withArchive(
                COMMIT_A, (archive, _) -> archive.entry("items/DIAMOND.json").isPresent()));
            allowFinish.countDown();

            Assertions.assertTrue(first.get(5, TimeUnit.SECONDS));
            Assertions.assertTrue(second.get(5, TimeUnit.SECONDS));
            Assertions.assertEquals(1, downloadCalls.get());

            // Sequential call within reuse TTL also reuses the cached zip.
            boolean third = client.withArchive(
                COMMIT_A, (archive, _) -> archive.entry("items/DIAMOND.json").isPresent());
            Assertions.assertTrue(third);
            Assertions.assertEquals(1, downloadCalls.get());

            // Advancing past reuse TTL triggers a fresh download.
            clock.advance(Duration.ofMinutes(6));
            boolean fourth = client.withArchive(
                COMMIT_A, (archive, _) -> archive.entry("items/DIAMOND.json").isPresent());
            Assertions.assertTrue(fourth);
            Assertions.assertEquals(2, downloadCalls.get());
        }
        Assertions.assertEquals(0, zipFilesIn(this.tempDir).size());
    }

    @Test
    void retainsOldArchiveUntilActiveReaderFinishesDuringCommitReplacementAndShutdown() throws Exception {
        var clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        var readerInside = new CountDownLatch(1);
        var releaseReader = new CountDownLatch(1);

        var transport = new ScriptedTransport() {
            @Override
            public void downloadArchive(String commit, Path destination, long maxBytes) throws IOException {
                writeMinimalNeuZip(destination, commit, Map.of("items/ITEM.json", "{\"commit\":\"" + commit + "\"}"));
            }
        };

        try (var pool = Executors.newSingleThreadExecutor()) {
            var client = createClient(transport, clock, this.tempDir);
            Future<String> readingA = pool.submit(() -> client.withArchive(COMMIT_A, (archive, _) -> {
                readerInside.countDown();
                awaitLatch(releaseReader);
                return archive.readOptionalUtf8("items/ITEM.json").orElseThrow();
            }));
            Assertions.assertTrue(readerInside.await(5, TimeUnit.SECONDS));

            // Commit B replaces the cached entry while reader A is still open.
            String jsonB = client.withArchive(
                COMMIT_B, (archive, _) -> archive.readOptionalUtf8("items/ITEM.json").orElseThrow());
            Assertions.assertTrue(jsonB.contains(COMMIT_B));
            Assertions.assertEquals(2, zipFilesIn(this.tempDir).size());

            // Closing client deletes idle commit B immediately while keeping commit A alive until reader exits.
            client.close();
            Assertions.assertEquals(1, zipFilesIn(this.tempDir).size());

            releaseReader.countDown();
            Assertions.assertTrue(readingA.get(5, TimeUnit.SECONDS).contains(COMMIT_A));
            Assertions.assertEquals(0, zipFilesIn(this.tempDir).size());
        }
    }

    @Test
    void recoversAfterDownloadFailureCorruptZipAndShutdownMidDownload() throws Exception {
        var clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        var attempts = new AtomicInteger();

        var transport = new ScriptedTransport() {
            @Override
            public void downloadArchive(String commit, Path destination, long maxBytes) throws IOException {
                int attempt = attempts.incrementAndGet();
                if (attempt == 1) {
                    throw new IOException("transient failure");
                }
                if (attempt == 2) {
                    Files.writeString(destination, "not-a-zip", StandardCharsets.UTF_8);
                    return;
                }
                writeMinimalNeuZip(destination, commit, Map.of("items/OK.json", "{}"));
            }
        };

        try (var client = createClient(transport, clock, this.tempDir)) {
            Assertions.assertThrows(IOException.class, () -> client.withArchive(COMMIT_A, (a, _) -> a.entryCount()));
            Assertions.assertThrows(IOException.class, () -> client.withArchive(COMMIT_A, (a, _) -> a.entryCount()));
            Assertions.assertEquals(0, zipFilesIn(this.tempDir).size());

            boolean ok = client.withArchive(COMMIT_A, (a, _) -> a.entry("items/OK.json").isPresent());
            Assertions.assertTrue(ok);
            Assertions.assertEquals(3, attempts.get());
        }

        // Shutdown during an in-flight download disposes the temp file and rejects new calls.
        var started = new CountDownLatch(1);
        var finish = new CountDownLatch(1);
        var slowTransport = new ScriptedTransport() {
            @Override
            public void downloadArchive(String commit, Path destination, long maxBytes) throws IOException {
                started.countDown();
                awaitLatch(finish);
                writeMinimalNeuZip(destination, commit, Map.of("items/A.json", "{}"));
            }
        };

        try (var pool = Executors.newSingleThreadExecutor()) {
            var client = createClient(slowTransport, clock, this.tempDir);
            Future<Integer> pending = pool.submit(() -> client.withArchive(COMMIT_A, (a, _) -> a.entryCount()));
            Assertions.assertTrue(started.await(5, TimeUnit.SECONDS));

            client.close();
            finish.countDown();
            var err = Assertions.assertThrows(ExecutionException.class, () -> pending.get(5, TimeUnit.SECONDS));
            Assertions.assertInstanceOf(IOException.class, err.getCause());
            Assertions.assertEquals(0, zipFilesIn(this.tempDir).size());
        }
    }

    @Test
    void cachesHeadCommitWithTtlAndEtagNotModified() throws Exception {
        var clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        var calls = new AtomicInteger();
        var observedEtag = new AtomicReference<@Nullable String>();

        var transport = new ScriptedTransport() {
            @Override
            public NeuRepositoryClient.CommitCheckResult fetchHeadCommit(@Nullable String ifNoneMatchEtag) {
                observedEtag.set(ifNoneMatchEtag);
                return switch (calls.incrementAndGet()) {
                    case 1 -> new NeuRepositoryClient.CommitCheckResult.Modified("not-hex!!", null);
                    case 2 -> new NeuRepositoryClient.CommitCheckResult.Modified(COMMIT_A, "\"etag-1\"");
                    default -> new NeuRepositoryClient.CommitCheckResult.NotModified("\"etag-1\"");
                };
            }
        };

        try (var client = createClient(transport, clock, this.tempDir)) {
            Assertions.assertThrows(IOException.class, () -> client.resolveHeadCommit(false));

            var first = client.resolveHeadCommit(false);
            Assertions.assertEquals(COMMIT_A, first.commit());
            Assertions.assertFalse(first.fromCache());
            Assertions.assertNull(observedEtag.get());

            clock.advance(Duration.ofMinutes(2));
            var cached = client.resolveHeadCommit(false);
            Assertions.assertTrue(cached.fromCache());
            Assertions.assertEquals(2, calls.get());

            var notMod = client.resolveHeadCommit(true);
            Assertions.assertEquals(COMMIT_A, notMod.commit());
            Assertions.assertTrue(notMod.notModified());
            Assertions.assertEquals("\"etag-1\"", observedEtag.get());
            Assertions.assertEquals(3, calls.get());
        }
    }

    @Test
    void httpTransportEnforcesBodyDeadlineAndMaxDownloadBytes() throws Exception {
        var bodyStarted = new CountDownLatch(1);
        var releaseServer = new CountDownLatch(1);
        var serverExecutor = Executors.newCachedThreadPool(r -> {
            var t = new Thread(r, "neu-http-test-server");
            t.setDaemon(true);
            return t;
        });
        var clientExecutor = Executors.newSingleThreadExecutor(r -> {
            var t = new Thread(r, "neu-http-test-client");
            t.setDaemon(true);
            return t;
        });

        var server = HttpServer.create(new InetSocketAddress(Inet4Address.ofLiteral("127.0.0.1"), 0), 0);
        server.setExecutor(serverExecutor);
        server.createContext("/stall.zip", exchange -> {
            exchange.sendResponseHeaders(200, 0);
            var out = exchange.getResponseBody();
            out.write("partial-zip".getBytes(StandardCharsets.UTF_8));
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
        server.createContext("/oversized.zip", exchange -> {
            byte[] payload = "x".repeat(2048).getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, payload.length);
            try (var out = exchange.getResponseBody()) {
                out.write(payload);
            }
        });
        server.start();

        var timeoutScheduler = new ManualDeadlineExecutor();
        try (
            var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
            var bounded = BazaarTestFixtures.boundedHttpClient(http, timeoutScheduler)
        ) {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            var transport = new NeuRepositoryClient.HttpTransport(
                bounded,
                URI.create(base + "/commit"),
                base + "/%s.zip",
                Duration.ofSeconds(10),
                Duration.ofSeconds(10));

            Path oversizedDest = this.tempDir.resolve("oversized.zip");
            var sizeErr = Assertions.assertThrows(
                IOException.class, () -> transport.downloadArchive("oversized", oversizedDest, 256));
            Assertions.assertTrue(sizeErr.getMessage().contains("maximum size limit"));

            Path stalledDest = this.tempDir.resolve("stalled.zip");
            var pending = CompletableFuture.supplyAsync(() -> {
                try {
                    transport.downloadArchive("stall", stalledDest, 1024 * 1024);
                    return "ok";
                } catch (IOException err) {
                    throw new java.io.UncheckedIOException(err);
                }
            }, clientExecutor);
            Assertions.assertTrue(bodyStarted.await(5, TimeUnit.SECONDS));
            timeoutScheduler.fireNext();

            var deadlineErr = Assertions.assertThrows(
                ExecutionException.class, () -> pending.get(5, TimeUnit.SECONDS));
            Assertions.assertTrue(deadlineErr.getCause().getCause().getMessage().contains("Timed out reading"));
            transport.close();
        } finally {
            releaseServer.countDown();
            server.stop(0);
            serverExecutor.shutdownNow();
            clientExecutor.shutdownNow();
        }
    }

    private NeuRepositoryClient createClient(
        NeuRepositoryClient.Transport transport,
        Clock clock,
        Path workingTempDir
    ) {
        return new NeuRepositoryClient(
            transport,
            clock,
            workingTempDir,
            Duration.ofMinutes(5),
            Duration.ofMinutes(5),
            NeuRepositoryClient.DEFAULT_MAX_ARCHIVE_ZIP_BYTES);
    }

    private static List<Path> zipFilesIn(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (var stream = Files.list(dir)) {
            return stream.filter(path -> path.getFileName().toString().endsWith(".zip")).toList();
        }
    }

    static void writeMinimalNeuZip(
        Path destination,
        String commit,
        Map<String, String> entries
    ) throws IOException {
        String root = "NotEnoughUpdates-REPO-" + commit + "/";
        try (var out = new ZipOutputStream(Files.newOutputStream(destination), StandardCharsets.UTF_8)) {
            for (var entry : entries.entrySet()) {
                out.putNextEntry(new ZipEntry(root + entry.getKey()));
                out.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
            out.putNextEntry(new ZipEntry(root + "LICENSE"));
            out.write(NeuAttribution.DEFAULT_LICENSE_TEXT.getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
    }

    private static void awaitLatch(CountDownLatch latch) throws IOException {
        try {
            if (!latch.await(5, TimeUnit.SECONDS)) {
                throw new IOException("Timed out waiting on test latch");
            }
        } catch (InterruptedException err) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted waiting on test latch", err);
        }
    }

    private static class ScriptedTransport implements NeuRepositoryClient.Transport {

        @Override
        public NeuRepositoryClient.CommitCheckResult fetchHeadCommit(
            @Nullable String ifNoneMatchEtag
        ) throws IOException {
            return new NeuRepositoryClient.CommitCheckResult.Modified(COMMIT_A, null);
        }

        @Override
        public void downloadArchive(String commit, Path destination, long maxBytes) throws IOException {
            writeMinimalNeuZip(destination, commit, Map.of());
        }
    }

    private static final class MutableClock extends Clock {

        private Instant current;

        private MutableClock(Instant initial) {
            this.current = initial;
        }

        void advance(Duration delta) {
            this.current = this.current.plus(delta);
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return this.current;
        }
    }

    private static final class ManualDeadlineExecutor extends AbstractExecutorService
        implements ScheduledExecutorService {

        private final List<TaskHandle> scheduled = new ArrayList<>();
        private boolean shutdown;

        void fireNext() throws InterruptedException {
            TaskHandle target = null;
            long deadlineNs = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            synchronized (this.scheduled) {
                while (target == null) {
                    for (var it = this.scheduled.iterator(); it.hasNext();) {
                        var candidate = it.next();
                        it.remove();
                        if (!candidate.cancelled) {
                            target = candidate;
                            break;
                        }
                    }
                    if (target == null) {
                        long remainingMs = TimeUnit.NANOSECONDS.toMillis(deadlineNs - System.nanoTime());
                        if (remainingMs <= 0) {
                            break;
                        }
                        this.scheduled.wait(remainingMs);
                    }
                }
            }
            Assertions.assertNotNull(target, "Expected an active deadline task");
            target.task.run();
        }

        @Override
        public ScheduledFuture<?> schedule(Runnable command, long delay, TimeUnit unit) {
            var handle = new TaskHandle(command);
            synchronized (this.scheduled) {
                this.scheduled.add(handle);
                this.scheduled.notifyAll();
            }
            return handle;
        }

        @Override
        public void execute(Runnable command) {
            command.run();
        }

        @Override
        public void shutdown() {
            this.shutdown = true;
        }

        @Override
        public List<Runnable> shutdownNow() {
            this.shutdown = true;
            return List.of();
        }

        @Override
        public boolean isShutdown() {
            return this.shutdown;
        }

        @Override
        public boolean isTerminated() {
            return this.shutdown;
        }

        @Override
        public boolean awaitTermination(long timeout, TimeUnit unit) {
            return this.shutdown;
        }

        @Override
        public <V> ScheduledFuture<V> schedule(Callable<V> callable, long delay, TimeUnit unit) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ScheduledFuture<?> scheduleAtFixedRate(Runnable c, long i, long p, TimeUnit u) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ScheduledFuture<?> scheduleWithFixedDelay(Runnable c, long i, long d, TimeUnit u) {
            throw new UnsupportedOperationException();
        }

        private static final class TaskHandle implements ScheduledFuture<Object> {

            private final Runnable task;
            private volatile boolean cancelled;

            private TaskHandle(Runnable task) {
                this.task = task;
            }

            @Override
            public long getDelay(TimeUnit u) {
                return 0;
            }

            @Override
            public int compareTo(Delayed o) {
                return 0;
            }

            @Override
            public boolean cancel(boolean mayInterruptIfRunning) {
                this.cancelled = true;
                return true;
            }

            @Override
            public boolean isCancelled() {
                return this.cancelled;
            }

            @Override
            public boolean isDone() {
                return this.cancelled;
            }

            @Override
            public Object get() {
                return null;
            }

            @Override
            public Object get(long timeout, TimeUnit u) {
                return null;
            }
        }
    }
}
