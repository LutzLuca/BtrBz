package com.github.lutzluca.btrbz.data.neu;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.Callable;
import java.util.concurrent.Delayed;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NeuIndexServiceTest {

    private static final String COMMIT_A = "aaaaaaa111111111111111111111111111111111";
    private static final String COMMIT_B = "bbbbbbb222222222222222222222222222222222";

    @TempDir
    Path tempDir;

    @Test
    void persistsReloadsAndRejectsCorruptOrOversizedCache() throws Exception {
        Path cacheDir = this.tempDir.resolve("cache");
        var store = new NeuIndexStore(cacheDir);
        NeuIndex original = buildFixtureIndex(COMMIT_A, Instant.parse("2026-06-01T00:00:00Z"));

        store.persist(original);
        String validJson = Files.readString(store.cachePath(), StandardCharsets.UTF_8);

        NeuIndex reloaded = store.load();
        Assertions.assertNotNull(reloaded);
        Assertions.assertEquals(original.neuCommit(), reloaded.neuCommit());
        Assertions.assertEquals(original.attribution(), reloaded.attribution());
        Assertions.assertEquals(original.craftingRecipes(), reloaded.craftingRecipes());
        Assertions.assertEquals(original.forgeRecipes(), reloaded.forgeRecipes());
        Assertions.assertEquals(original.npcShopOffers(), reloaded.npcShopOffers());

        // Corrupt schema version or broken JSON is rejected cleanly.
        Files.writeString(
            store.cachePath(),
            validJson.replace("\"schemaVersion\":1", "\"schemaVersion\":99"),
            StandardCharsets.UTF_8);
        Assertions.assertThrows(IOException.class, store::load);

        // Oversized cache file is rejected before reading into memory and before replacing an existing cache.
        Files.writeString(store.cachePath(), validJson, StandardCharsets.UTF_8);
        var tinyStore = new NeuIndexStore(cacheDir, 128);
        Assertions.assertThrows(IOException.class, tinyStore::load);
        Assertions.assertThrows(IOException.class, () -> tinyStore.persist(original));
        Assertions.assertEquals(validJson, Files.readString(store.cachePath(), StandardCharsets.UTF_8));
        Assertions.assertNotNull(store.load());
    }

    @Test
    void unchangedHeadAdvancesLastCheckedAtWithoutArchiveDownloadOrContentInvalidation() throws Exception {
        var clock = new MutableClock(Instant.parse("2026-06-01T00:00:00Z"));
        var scheduler = new ManualScheduledExecutor();
        var downloadCalls = new AtomicInteger();
        var commitCalls = new AtomicInteger();

        var transport = new NeuRepositoryClient.Transport() {
            @Override
            public NeuRepositoryClient.CommitCheckResult fetchHeadCommit(@Nullable String ifNoneMatchEtag) {
                return commitCalls.incrementAndGet() == 1
                    ? new NeuRepositoryClient.CommitCheckResult.Modified(COMMIT_A, "\"v1\"")
                    : new NeuRepositoryClient.CommitCheckResult.NotModified("\"v1\"");
            }

            @Override
            public void downloadArchive(String commit, Path destination, long maxBytes) throws IOException {
                downloadCalls.incrementAndGet();
                NeuRepositoryClientTest.writeMinimalNeuZip(destination, commit, NeuIndexParserTest.baseValidEntries());
            }
        };

        Path cacheDir = this.tempDir.resolve("service-cache");
        try (
            var repoClient = createRepoClient(transport, clock);
            var service = new NeuIndexService(cacheDir, repoClient, scheduler, Runnable::run, clock, () -> true)
        ) {
            service.loadCachedAsync();
            scheduler.runAllImmediate();

            Assertions.assertEquals(1, downloadCalls.get());
            Assertions.assertEquals(NeuIndexStatus.LoadSource.RemoteRefresh, service.status().activeLoadSource());
            Instant originalGeneratedAt = service.index().generatedAt();
            long revisionAfterBuild = service.changes().revision();
            Assertions.assertEquals(Duration.ofHours(6).toMillis(), scheduler.lastScheduledDelayMs());

            // Advance past 6h TTL and trigger freshness check -> HTTP 304 avoids archive download.
            clock.advance(Duration.ofHours(6));
            scheduler.runScheduled();
            scheduler.runAllImmediate();

            Assertions.assertEquals(1, downloadCalls.get());
            Assertions.assertEquals(2, commitCalls.get());
            Assertions.assertEquals(revisionAfterBuild, service.changes().revision());
            Assertions.assertEquals(originalGeneratedAt, service.index().generatedAt());
            Assertions.assertEquals(clock.instant(), service.index().lastCheckedAt());
        }
    }

    @Test
    void preservesLastGoodCacheAppliesRetryBackoffAndStopsOnSessionEnd() throws Exception {
        var clock = new MutableClock(Instant.parse("2026-06-01T00:00:00Z"));
        var scheduler = new ManualScheduledExecutor();
        var sessionRunning = new AtomicBoolean(true);
        var currentCommit = new AtomicReference<>(COMMIT_A);
        var failDownload = new AtomicBoolean(false);

        var transport = new NeuRepositoryClient.Transport() {
            @Override
            public NeuRepositoryClient.CommitCheckResult fetchHeadCommit(@Nullable String ifNoneMatchEtag) {
                return new NeuRepositoryClient.CommitCheckResult.Modified(currentCommit.get(), null);
            }

            @Override
            public void downloadArchive(String commit, Path destination, long maxBytes) throws IOException {
                if (failDownload.get()) {
                    throw new IOException("upstream archive error");
                }
                var entries = new java.util.LinkedHashMap<>(NeuIndexParserTest.baseValidEntries());
                if (COMMIT_B.equals(commit)) {
                    entries.put("items/EXTRA_CRAFT.json", """
                        { "internalname": "EXTRA_CRAFT", "recipe": { "A1": "DIAMOND:1" } }
                        """);
                }
                NeuRepositoryClientTest.writeMinimalNeuZip(destination, commit, entries);
            }
        };

        Path cacheDir = this.tempDir.resolve("retry-cache");
        try (
            var repoClient = createRepoClient(transport, clock);
            var service = new NeuIndexService(
                cacheDir, repoClient, scheduler, Runnable::run, clock, sessionRunning::get)
        ) {
            service.loadCachedAsync();
            scheduler.runAllImmediate();
            Assertions.assertEquals(Optional.of(COMMIT_A), service.index().neuCommit());

            currentCommit.set(COMMIT_B);
            failDownload.set(true);
            service.refreshNow(true);
            scheduler.runAllImmediate();
            Assertions.assertEquals(Optional.of(COMMIT_A), service.index().neuCommit());
            Assertions.assertEquals(Duration.ofSeconds(30).toMillis(), scheduler.lastScheduledDelayMs());

            scheduler.runScheduled();
            scheduler.runAllImmediate();
            Assertions.assertEquals(Duration.ofSeconds(60).toMillis(), scheduler.lastScheduledDelayMs());

            failDownload.set(false);
            scheduler.runScheduled();
            scheduler.runAllImmediate();
            Assertions.assertEquals(Optional.of(COMMIT_B), service.index().neuCommit());
            Assertions.assertTrue(service.status().lastFailure().isEmpty());
            Assertions.assertEquals(1, service.craftingRecipesFor("EXTRA_CRAFT").size());

            sessionRunning.set(false);
            service.onSessionEnded();
            Assertions.assertEquals(0, scheduler.scheduledCount());
        }
    }

    @Test
    void publishesRefreshedIndexEvenWhenDiskPersistenceFails() throws Exception {
        var clock = new MutableClock(Instant.parse("2026-06-01T00:00:00Z"));
        var scheduler = new ManualScheduledExecutor();
        Path cacheDir = this.tempDir.resolve("persist-fail");
        Files.createDirectories(cacheDir.resolve(NeuIndexStore.CACHE_FILE_NAME).resolve("child"));

        var transport = new NeuRepositoryClient.Transport() {
            @Override
            public NeuRepositoryClient.CommitCheckResult fetchHeadCommit(@Nullable String ifNoneMatchEtag) {
                return new NeuRepositoryClient.CommitCheckResult.Modified(COMMIT_A, null);
            }

            @Override
            public void downloadArchive(String commit, Path destination, long maxBytes) throws IOException {
                NeuRepositoryClientTest.writeMinimalNeuZip(destination, commit, NeuIndexParserTest.baseValidEntries());
            }
        };

        try (
            var repoClient = createRepoClient(transport, clock);
            var service = new NeuIndexService(cacheDir, repoClient, scheduler, Runnable::run, clock, () -> true)
        ) {
            service.refreshNow(true);
            scheduler.runAllImmediate();

            Assertions.assertEquals(Optional.of(COMMIT_A), service.index().neuCommit());
            Assertions.assertTrue(service.status().lastFailure().isEmpty());
            Assertions.assertTrue(service.status().lastPersistFailure().isPresent());
        }
    }

    @Test
    void recoversFromDroppedClientCallbacksOnDisconnectWithoutStrandingRefreshes() throws Exception {
        var clock = new MutableClock(Instant.parse("2026-06-01T00:00:00Z"));
        var scheduler = new ManualScheduledExecutor();
        var clientQueue = new java.util.ArrayDeque<Runnable>();
        var sessionRunning = new AtomicBoolean(true);
        var currentCommit = new AtomicReference<>(COMMIT_A);

        var transport = new NeuRepositoryClient.Transport() {
            @Override
            public NeuRepositoryClient.CommitCheckResult fetchHeadCommit(@Nullable String ifNoneMatchEtag) {
                return new NeuRepositoryClient.CommitCheckResult.Modified(currentCommit.get(), null);
            }

            @Override
            public void downloadArchive(String commit, Path destination, long maxBytes) throws IOException {
                NeuRepositoryClientTest.writeMinimalNeuZip(destination, commit, NeuIndexParserTest.baseValidEntries());
            }
        };

        Path cacheDir = this.tempDir.resolve("disconnect-cache");
        var store = new NeuIndexStore(cacheDir);
        store.persist(buildFixtureIndex(COMMIT_A, clock.instant()));

        try (
            var repoClient = createRepoClient(transport, clock);
            var service = new NeuIndexService(
                cacheDir, repoClient, scheduler, clientQueue::add, clock, sessionRunning::get)
        ) {
            // Initial cache load completes on IO, then disconnect drops its queued client callback.
            service.loadCachedAsync();
            scheduler.runAllImmediate();
            Assertions.assertEquals(1, clientQueue.size());
            clientQueue.clear();
            Assertions.assertTrue(service.index().isEmpty());

            // Reconnect drains the stranded initial cache load and publishes it cleanly.
            service.onSessionStarted();
            Assertions.assertEquals(Optional.of(COMMIT_A), service.index().neuCommit());

            // Remote refresh finishes on IO, then disconnect drops its queued client callback.
            currentCommit.set(COMMIT_B);
            Assertions.assertTrue(service.refreshNow(true));
            scheduler.runAllImmediate();
            Assertions.assertEquals(1, clientQueue.size());
            Runnable droppedRefreshCallback = clientQueue.remove();

            // Even without running the dropped callback, a subsequent refreshNow drains the completed result first.
            Assertions.assertTrue(service.refreshNow(true));
            Assertions.assertEquals(Optional.of(COMMIT_B), service.index().neuCommit());
            Assertions.assertTrue(service.status().refreshInFlight());

            // Running the stale older callback must not clear the newly started in-flight refresh.
            droppedRefreshCallback.run();
            Assertions.assertTrue(service.status().refreshInFlight());

            scheduler.runAllImmediate();
            while (!clientQueue.isEmpty()) {
                clientQueue.remove().run();
            }
            Assertions.assertFalse(service.status().refreshInFlight());

            // Scheduled freshness check callback dropped during disconnect (Always Active session survives).
            clock.advance(Duration.ofHours(6));
            currentCommit.set(COMMIT_A);
            scheduler.runScheduled();
            Assertions.assertEquals(1, clientQueue.size());
            clientQueue.clear();
            Assertions.assertFalse(service.status().refreshInFlight());

            // Draining pending client work executes the preserved freshness check instead of stranding the schedule.
            service.drainPendingClientWork();
            Assertions.assertTrue(service.status().refreshInFlight());
            scheduler.runAllImmediate();
            while (!clientQueue.isEmpty()) {
                clientQueue.remove().run();
            }
            Assertions.assertEquals(Optional.of(COMMIT_A), service.index().neuCommit());
            Assertions.assertFalse(service.status().refreshInFlight());
        }
    }

    @Test
    void manualRefreshRetryPreservesCommitTtlBypass() throws Exception {
        var clock = new MutableClock(Instant.parse("2026-06-01T00:00:00Z"));
        var scheduler = new ManualScheduledExecutor();
        var headChecks = new AtomicInteger();

        var transport = new NeuRepositoryClient.Transport() {
            @Override
            public NeuRepositoryClient.CommitCheckResult fetchHeadCommit(@Nullable String ifNoneMatchEtag)
                throws IOException {
                int call = headChecks.incrementAndGet();
                if (call == 1) {
                    return new NeuRepositoryClient.CommitCheckResult.Modified(COMMIT_A, null);
                }
                if (call == 2) {
                    throw new IOException("transient head error");
                }
                return new NeuRepositoryClient.CommitCheckResult.Modified(COMMIT_B, null);
            }

            @Override
            public void downloadArchive(String commit, Path destination, long maxBytes) throws IOException {
                NeuRepositoryClientTest.writeMinimalNeuZip(destination, commit, NeuIndexParserTest.baseValidEntries());
            }
        };

        Path cacheDir = this.tempDir.resolve("manual-retry-ttl");
        try (
            var repoClient = createRepoClient(transport, clock);
            var service = new NeuIndexService(cacheDir, repoClient, scheduler, Runnable::run, clock, () -> true)
        ) {
            service.loadCachedAsync();
            scheduler.runAllImmediate();
            Assertions.assertEquals(Optional.of(COMMIT_A), service.index().neuCommit());

            // Manual refresh within the 5-minute commit TTL fails HEAD once, then retry must still bypass TTL.
            clock.advance(Duration.ofSeconds(10));
            Assertions.assertTrue(service.refreshNow(true));
            scheduler.runAllImmediate();
            Assertions.assertTrue(service.status().lastFailure().isPresent());

            clock.advance(Duration.ofSeconds(30));
            scheduler.runScheduled();
            scheduler.runAllImmediate();
            Assertions.assertEquals(Optional.of(COMMIT_B), service.index().neuCommit());
            Assertions.assertTrue(service.status().lastFailure().isEmpty());
        }
    }

    @Test
    void concurrentStaleInitialLoadAndFailedForcedRefreshPreservesRetryDelayAndTtlBypass() throws Exception {
        var clock = new MutableClock(Instant.parse("2026-06-01T00:00:00Z"));
        var scheduler = new ManualScheduledExecutor();
        var clientQueue = new java.util.ArrayDeque<Runnable>();
        var headChecks = new AtomicInteger();

        var transport = new NeuRepositoryClient.Transport() {
            @Override
            public NeuRepositoryClient.CommitCheckResult fetchHeadCommit(@Nullable String ifNoneMatchEtag)
                throws IOException {
                if (headChecks.incrementAndGet() == 1) {
                    throw new IOException("forced refresh failed");
                }
                return new NeuRepositoryClient.CommitCheckResult.Modified(COMMIT_B, null);
            }

            @Override
            public void downloadArchive(String commit, Path destination, long maxBytes) throws IOException {
                NeuRepositoryClientTest.writeMinimalNeuZip(destination, commit, NeuIndexParserTest.baseValidEntries());
            }
        };

        Path cacheDir = this.tempDir.resolve("concurrent-initial-and-forced");
        var store = new NeuIndexStore(cacheDir);
        store.persist(buildFixtureIndex(COMMIT_A, Instant.parse("2026-05-31T00:00:00Z")));

        try (
            var repoClient = createRepoClient(transport, clock);
            var service = new NeuIndexService(cacheDir, repoClient, scheduler, clientQueue::add, clock, () -> true)
        ) {
            // Both stale initial cache load and forced manual refresh finish on IO before client drains either.
            service.loadCachedAsync();
            Assertions.assertTrue(service.refreshNow(true));
            scheduler.runAllImmediate();
            Assertions.assertEquals(2, clientQueue.size());

            while (!clientQueue.isEmpty()) {
                clientQueue.remove().run();
            }

            // Must preserve the 30s retry delay rather than immediately starting an unforced refresh.
            Assertions.assertFalse(service.status().refreshInFlight());
            Assertions.assertTrue(service.status().lastFailure().isPresent());
            Assertions.assertEquals(Optional.of(COMMIT_A), service.index().neuCommit());
            Assertions.assertEquals(Duration.ofSeconds(30).toMillis(), scheduler.lastScheduledDelayMs());
            Assertions.assertEquals(1, headChecks.get());
        }
    }

    @Test
    void withLastCheckedAtPreservesLookupsAndUpdatesTimestamp() throws Exception {
        var t0 = Instant.parse("2026-06-01T00:00:00Z");
        var t1 = Instant.parse("2026-06-01T06:00:00Z");
        NeuIndex original = buildFixtureIndex(COMMIT_A, t0);
        NeuIndex touched = original.withLastCheckedAt(t1);

        var originalRecipes = original.craftingRecipesFor("BASE_CRAFT");
        Assertions.assertEquals(1, originalRecipes.size());
        Assertions.assertEquals(t1, touched.lastCheckedAt());
        Assertions.assertEquals(original.generatedAt(), touched.generatedAt());
        Assertions.assertSame(original.craftingRecipes(), touched.craftingRecipes());
        Assertions.assertSame(original.stockToNeuId(), touched.stockToNeuId());
        Assertions.assertEquals(originalRecipes, touched.craftingRecipesFor("BASE_CRAFT"));
    }

    private NeuIndex buildFixtureIndex(String commit, Instant now) throws IOException {
        Path zipPath = this.tempDir.resolve("seed-" + commit + ".zip");
        NeuRepositoryClientTest.writeMinimalNeuZip(zipPath, commit, NeuIndexParserTest.baseValidEntries());
        try (var archive = new NeuArchiveZip(zipPath)) {
            return NeuIndexParser.parse(archive, commit, now);
        }
    }

    private NeuRepositoryClient createRepoClient(NeuRepositoryClient.Transport transport, Clock clock) {
        return new NeuRepositoryClient(
            transport,
            clock,
            this.tempDir.resolve("tmp"),
            Duration.ofMinutes(5),
            Duration.ofMinutes(5),
            NeuRepositoryClient.DEFAULT_MAX_ARCHIVE_ZIP_BYTES);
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

    private static final class ManualScheduledExecutor extends AbstractExecutorService
        implements ScheduledExecutorService {

        private final List<Runnable> immediate = new ArrayList<>();
        private final List<ManualScheduledFuture> scheduled = new ArrayList<>();
        private long lastDelayMs = -1L;
        private boolean shutdown;

        void runAllImmediate() {
            while (!this.immediate.isEmpty()) {
                var batch = List.copyOf(this.immediate);
                this.immediate.clear();
                for (var task : batch) {
                    task.run();
                }
            }
        }

        void runScheduled() {
            var batch = List.copyOf(this.scheduled);
            this.scheduled.clear();
            for (var task : batch) {
                if (!task.cancelled) {
                    task.task.run();
                }
            }
        }

        int scheduledCount() {
            return (int) this.scheduled.stream().filter(f -> !f.cancelled).count();
        }

        long lastScheduledDelayMs() {
            return this.lastDelayMs;
        }

        @Override
        public void execute(Runnable command) {
            if (this.shutdown) {
                throw new java.util.concurrent.RejectedExecutionException();
            }
            this.immediate.add(command);
        }

        @Override
        public ScheduledFuture<?> schedule(Runnable command, long delay, TimeUnit unit) {
            if (this.shutdown) {
                throw new java.util.concurrent.RejectedExecutionException();
            }
            this.lastDelayMs = unit.toMillis(delay);
            var future = new ManualScheduledFuture(command);
            this.scheduled.add(future);
            return future;
        }

        @Override
        public void shutdown() {
            this.shutdown = true;
        }

        @Override
        public List<Runnable> shutdownNow() {
            this.shutdown = true;
            this.scheduled.clear();
            var remaining = List.copyOf(this.immediate);
            this.immediate.clear();
            return remaining;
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
        public ScheduledFuture<?> scheduleAtFixedRate(
            Runnable command,
            long initialDelay,
            long period,
            TimeUnit unit
        ) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ScheduledFuture<?> scheduleWithFixedDelay(
            Runnable command,
            long initialDelay,
            long delay,
            TimeUnit unit
        ) {
            throw new UnsupportedOperationException();
        }

        private static final class ManualScheduledFuture implements ScheduledFuture<Object> {

            private final Runnable task;
            private boolean cancelled;

            private ManualScheduledFuture(Runnable task) {
                this.task = task;
            }

            @Override
            public long getDelay(TimeUnit unit) {
                return 0;
            }

            @Override
            public int compareTo(Delayed other) {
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
            public Object get(long timeout, TimeUnit unit) {
                return null;
            }
        }
    }
}
