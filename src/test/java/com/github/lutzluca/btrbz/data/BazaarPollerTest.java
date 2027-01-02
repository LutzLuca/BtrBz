package com.github.lutzluca.btrbz.data;

import com.github.lutzluca.btrbz.data.BazaarData.BazaarProduct;
import com.github.lutzluca.btrbz.data.BazaarData.MarketSnapshot;
import com.github.lutzluca.btrbz.data.BazaarMarketClient.FetchResult;
import com.github.lutzluca.btrbz.data.BazaarMarketClient.ResponseMetadata;
import com.github.lutzluca.btrbz.data.BazaarMarketParser.ParsedMarketReply;
import com.github.lutzluca.btrbz.data.BazaarPoller.MarketReply;
import com.github.lutzluca.btrbz.data.BoundedHttpClient.HttpStatusException;
import java.net.URI;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Delayed;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class BazaarPollerTest {
    private static final URI TEST_URI = URI.create("https://api.hypixel.net/v2/skyblock/bazaar");
    private static final Map<String, BazaarProduct> PRODUCTS = Map.of(
        "TEST", BazaarProduct.of(List.of(), List.of()));

    private final ManualScheduler scheduler = new ManualScheduler();
    private final Queue<Runnable> clientTasks = new ArrayDeque<>();
    private final RecordingFetcher fetcher = new RecordingFetcher();
    private final List<MarketReply> delivered = new ArrayList<>();
    private final List<String> health = new ArrayList<>();
    private final List<String> warnings = new ArrayList<>();
    private final BazaarPoller poller = new BazaarPoller(this.delivered::add,
        () -> this.health.add("unavailable"), () -> this.warnings.add("failed"), () -> this.warnings.add("frozen"),
        this.fetcher, this.scheduler, this.clientTasks::add, () -> this.scheduler.now);

    @AfterEach
    void close() {
        this.poller.close();
        this.scheduler.runPending();
    }

    @Test
    void workerPublishesUsableUnchangedRepliesToRecoveryOnTheClient() {
        this.poller.start();
        Assertions.assertTrue(this.fetcher.requests.isEmpty());
        this.scheduler.runPending();
        long source = this.scheduler.now;
        this.fetcher.requests.getLast().complete(this.modifiedOf(source));
        Assertions.assertTrue(this.clientTasks.isEmpty());
        this.scheduler.runPending();
        Assertions.assertTrue(this.delivered.isEmpty());
        this.drainClient();
        this.assertNextDelay(20_500, 20_750);

        this.reply(this.nextFetch(), this.modifiedOf(source));
        this.drainClient();

        this.assertNextDelay(250, 250);
        Assertions.assertEquals(2, this.delivered.size());
        Assertions.assertTrue(this.delivered.getFirst().advanced());
        // A hibernating runtime can recover even without a newer source publication.
        Assertions.assertFalse(this.delivered.getLast().advanced());
        Assertions.assertTrue(this.health.isEmpty());
    }

    @Test
    void failuresBackOffToTheCeilingKeepRetryingAndResetAfterSuccess() {
        this.fetcher.nextError = new RejectedExecutionException("aborted HTTP worker still exiting");
        var _ = this.startFetch();
        this.assertNextDelay(1_000, 1_200);
        this.fail(this.nextFetch(), new IllegalStateException("offline"));
        this.assertNextDelay(2_000, 2_400);
        this.fail(this.nextFetch(), new IllegalStateException("offline"));
        this.assertNextDelay(4_000, 5_000);
        this.drainClient();
        Assertions.assertTrue(this.health.isEmpty());

        for (int attempt = 0; attempt < 4; attempt++) {
            this.fail(this.nextFetch(), new IllegalStateException("offline"));
        }
        long failedAt = this.scheduler.now;
        var request = this.nextFetch();
        Assertions.assertEquals(60_000, this.scheduler.now - failedAt);
        this.drainClient();
        Assertions.assertEquals(List.of("unavailable"), this.health);
        this.fail(request, new IllegalStateException("still offline"));
        failedAt = this.scheduler.now;
        request = this.nextFetch();
        Assertions.assertEquals(60_000, this.scheduler.now - failedAt);

        this.reply(request, this.modifiedOf(this.scheduler.now));
        this.fail(this.nextFetch(), new IllegalStateException("new outage"));

        this.assertNextDelay(1_000, 1_200);
    }

    @Test
    void throttlingUsesCeilingAndServiceFailuresUseAtLeastFiveSeconds() {
        long source = this.scheduler.now;
        this.reply(this.startFetch(), this.modifiedOf(source));
        this.reply(this.nextFetch(), this.modifiedOf(source));
        this.fail(this.nextFetch(), new CompletionException(new HttpStatusException(429, TEST_URI)));
        this.assertNextDelay(60_000, 60_000);
        int requests = this.fetcher.requests.size();
        this.scheduler.advanceBy(59_999);
        Assertions.assertEquals(requests, this.fetcher.requests.size());
        this.reply(this.nextFetch(), this.modifiedOf(this.scheduler.now));
        this.fail(this.nextFetch(), new ExecutionException(new HttpStatusException(503, TEST_URI)));
        this.assertNextDelay(5_000, 5_000);
    }

    @Test
    void consecutiveUnchangedRepliesBackOffWithoutExtendingExpiryOrFrozenWarning() {
        long source = this.scheduler.now;
        this.reply(this.startFetch(), this.modifiedOf(source));
        this.drainClient();
        for (long delay : new long[]{250, 500, 1_000, 2_000, 4_000, 4_000}) {
            this.reply(this.nextFetch(), this.modifiedOf(source));
            this.drainClient();
            this.assertNextDelay(delay, delay);
        }
        while (this.scheduler.now < source + 120_000) {
            this.reply(this.nextFetch(), this.modifiedOf(source));
            this.drainClient();
        }
        Assertions.assertEquals(List.of("unavailable"), this.health);
        this.assertNextDelay(20_500, 20_750);

        while (this.scheduler.now < source + 250_000) {
            this.reply(this.nextFetch(), this.modifiedOf(source));
            this.drainClient();
            this.assertNextDelay(20_500, 20_750);
        }
        var request = this.nextFetch();
        this.scheduler.advanceTo(source + 299_999);
        this.drainClient();
        Assertions.assertTrue(this.warnings.isEmpty());
        this.scheduler.advanceTo(source + 300_000);
        this.drainClient();
        Assertions.assertEquals(List.of("frozen"), this.warnings);
        Assertions.assertEquals(List.of("unavailable"), this.health);

        long advanced = this.scheduler.now;
        this.reply(request, this.modifiedOf(advanced));
        this.drainClient();
        Assertions.assertTrue(this.delivered.getLast().advanced());
        this.assertNextDelay(20_500, 20_750);
        this.reply(this.nextFetch(), this.modifiedOf(advanced));
        this.assertNextDelay(250, 250);
    }

    @Test
    void failureGraceExpiresExactlyAtTwoMinutesEvenWithRequestInFlight() {
        long start = this.scheduler.now;
        this.fail(this.startFetch(), new IllegalStateException("offline"));
        this.scheduler.advanceTo(start + 119_999);
        this.drainClient();
        Assertions.assertTrue(this.health.isEmpty());
        Assertions.assertFalse(this.fetcher.requests.getLast().isDone());
        this.scheduler.advanceTo(start + 120_000);
        this.drainClient();
        Assertions.assertEquals(List.of("unavailable"), this.health);
        this.scheduler.advanceTo(start + 240_000);
        this.drainClient();
        Assertions.assertEquals(1, this.health.size());
    }

    @Test
    void structurallyValidOldSuccessEndsFailureEpisodeWithoutRecovery() {
        this.fail(this.startFetch(), new IllegalStateException("offline"));
        var request = this.nextFetch();
        this.scheduler.advanceBy(118_000);
        this.reply(request, this.modifiedOf(this.scheduler.now - 120_000));
        this.drainClient();
        Assertions.assertEquals(List.of("unavailable"), this.health);
        this.scheduler.advanceBy(300_000);
        this.drainClient();
        Assertions.assertEquals(List.of("frozen"), this.warnings);
        Assertions.assertTrue(this.delivered.isEmpty());
    }

    @Test
    void unchangedRepliesDoNotExtendSourceExpiryWhileTheNextRequestIsStalled() {
        long source = this.scheduler.now - 60_000;
        this.reply(this.startFetch(), this.modifiedOf(source));
        this.drainClient();
        this.reply(this.nextFetch(), this.modifiedOf(source));
        this.drainClient();
        var stalled = this.nextFetch();

        this.scheduler.advanceTo(source + 119_999);
        this.drainClient();
        Assertions.assertTrue(this.health.isEmpty());
        this.scheduler.advanceTo(source + 120_000);
        this.drainClient();

        Assertions.assertEquals(List.of("unavailable"), this.health);
        Assertions.assertFalse(stalled.isDone());
    }

    @Test
    void oldFirstReplyCannotRecoverAndOlderRepliesCannotReplaceNewerSource() {
        this.reply(this.startFetch(), this.modifiedOf(this.scheduler.now - 120_000));
        this.drainClient();
        Assertions.assertTrue(this.delivered.isEmpty());
        Assertions.assertEquals(List.of("unavailable"), this.health);
        var request = this.nextFetch();
        long source = this.scheduler.now;
        this.reply(request, this.modifiedOf(source));
        this.drainClient();
        this.reply(this.nextFetch(), this.modifiedOf(source - 1));
        this.drainClient();
        Assertions.assertEquals(1, this.delivered.size());
        this.scheduler.advanceTo(source + 120_000);
        this.drainClient();
        Assertions.assertEquals(2, this.health.size());
    }

    @Test
    void emptyMarketReplyRetriesWithoutBeingDeliveredAsRecovery() {
        this.reply(this.startFetch(), this.modifiedOf(this.scheduler.now, Map.of()));
        this.assertNextDelay(1_000, 1_200);
        this.drainClient();
        Assertions.assertTrue(this.delivered.isEmpty());

        this.reply(this.nextFetch(), this.modifiedOf(this.scheduler.now));
        this.drainClient();

        Assertions.assertEquals(1, this.delivered.size());
        Assertions.assertTrue(this.health.isEmpty());
    }

    @Test
    void failureWarningSuppressesFrozenWarningsAndRearmsForANewOutage() {
        this.reply(this.startFetch(), this.modifiedOf(this.scheduler.now));
        this.drainClient();
        this.fail(this.nextFetch(), new IllegalStateException("offline"));
        long start = this.scheduler.now;
        this.scheduler.advanceTo(start + 299_999);
        this.drainClient();
        Assertions.assertTrue(this.warnings.isEmpty());
        this.scheduler.advanceTo(start + 300_000);
        this.drainClient();
        Assertions.assertEquals(List.of("failed"), this.warnings);
        this.fail(this.fetcher.requests.getLast(), new IllegalStateException("still offline"));
        this.scheduler.advanceBy(100_000);
        this.drainClient();
        Assertions.assertEquals(1, this.warnings.size());

        this.reply(this.fetcher.requests.getLast(), this.modifiedOf(this.scheduler.now));
        this.fail(this.nextFetch(), new IllegalStateException("new outage"));
        this.scheduler.advanceBy(300_000);
        this.drainClient();

        Assertions.assertEquals(List.of("failed", "failed"), this.warnings);
    }

    @Test
    void sourceAdvancementAndFailuresKeepFrozenWarningsOncePerSource() {
        this.scheduler.advanceBy(600_000);
        long first = this.scheduler.now;
        this.reply(this.startFetch(), this.modifiedOf(first));
        this.reply(this.nextFetch(), this.modifiedOf(first));
        var request = this.nextFetch();
        this.scheduler.advanceTo(first + 100_000);
        long advanced = this.scheduler.now;
        this.reply(request, this.modifiedOf(advanced));
        this.scheduler.advanceTo(first + 300_000);
        this.drainClient();
        Assertions.assertTrue(this.warnings.isEmpty());
        this.scheduler.advanceTo(advanced + 299_999);
        this.drainClient();
        Assertions.assertTrue(this.warnings.isEmpty());
        this.scheduler.advanceTo(advanced + 300_000);
        this.drainClient();
        Assertions.assertEquals(List.of("frozen"), this.warnings);
        this.reply(this.fetcher.requests.getLast(), this.modifiedOf(advanced));
        this.scheduler.advanceBy(100_000);
        this.drainClient();
        Assertions.assertEquals(1, this.warnings.size());

        long next = this.scheduler.now;
        this.reply(this.fetcher.requests.getLast(), this.modifiedOf(next));
        this.drainClient();
        this.fail(this.nextFetch(), new IllegalStateException("brief failure on the new source"));
        this.reply(this.nextFetch(), this.modifiedOf(next));
        this.scheduler.advanceTo(next + 300_000);
        this.drainClient();

        Assertions.assertEquals(List.of("frozen", "frozen"), this.warnings);
    }

    @Test
    void queuedFailureWarningCannotSurviveEndingAndReenteringSameRunEpisode() {
        this.fail(this.startFetch(), new IllegalStateException("offline"));
        this.scheduler.advanceBy(300_000);
        this.reply(this.fetcher.requests.getLast(), this.modifiedOf(this.scheduler.now));
        this.fail(this.nextFetch(), new IllegalStateException("new episode"));
        this.drainClient();
        Assertions.assertTrue(this.warnings.isEmpty());
        this.scheduler.advanceBy(300_000);
        this.drainClient();
        Assertions.assertEquals(List.of("failed"), this.warnings);
    }

    @Test
    void queuedFrozenWarningDropsAfterNewSourceAndFailedRequestEpisode() {
        this.reply(this.startFetch(), this.modifiedOf(this.scheduler.now));
        this.scheduler.advanceBy(300_000);
        long next = this.scheduler.now;
        this.reply(this.fetcher.requests.getLast(), this.modifiedOf(next));
        this.drainClient();
        Assertions.assertTrue(this.warnings.isEmpty());
        this.scheduler.advanceBy(300_000);
        this.fail(this.fetcher.requests.getLast(), new IllegalStateException("offline"));
        this.reply(this.nextFetch(), this.modifiedOf(next));
        this.drainClient();
        Assertions.assertTrue(this.warnings.isEmpty());
        this.scheduler.advanceBy(0);
        this.drainClient();
        Assertions.assertEquals(List.of("frozen"), this.warnings);
    }

    @Test
    void clientQueuedCandidateThatExpiresCannotReactivate() {
        long source = this.scheduler.now;
        this.reply(this.startFetch(), this.modifiedOf(source));
        // The client is delayed independently of worker timers.
        this.scheduler.now = source + 120_000;
        this.drainClient();
        Assertions.assertTrue(this.delivered.isEmpty());
        Assertions.assertEquals(List.of("unavailable"), this.health);
        this.scheduler.advanceBy(0);
        this.drainClient();
        // Both expiry observations are valid. The lifecycle owner makes suspension and messaging idempotent.
        Assertions.assertEquals(List.of("unavailable", "unavailable"), this.health);
    }

    @Test
    void obsoleteCandidateAndQueuedHibernateDropAfterNewUsableSource() {
        long source = this.scheduler.now;
        this.reply(this.startFetch(), this.modifiedOf(source));
        this.scheduler.advanceTo(source + 120_000);
        this.reply(this.fetcher.requests.getLast(), this.modifiedOf(this.scheduler.now));
        this.drainClient();
        Assertions.assertEquals(1, this.delivered.size());
        Assertions.assertTrue(this.health.isEmpty());
    }

    @Test
    void stopInvalidatesDataHealthAndWarningsBeforeWorkerCleanupOrRestart() {
        this.reply(this.startFetch(), this.modifiedOf(this.scheduler.now));
        this.scheduler.advanceBy(300_000);
        Assertions.assertFalse(this.clientTasks.isEmpty());
        this.poller.stop();
        this.poller.start();
        this.drainClient();
        Assertions.assertTrue(this.delivered.isEmpty());
        Assertions.assertTrue(this.health.isEmpty());
        Assertions.assertTrue(this.warnings.isEmpty());
        this.scheduler.runPending();
        this.reply(this.fetcher.requests.getLast(), this.modifiedOf(this.scheduler.now));
        this.drainClient();
        Assertions.assertEquals(1, this.delivered.size());
    }

    @Test
    void lateUncancellableCompletionCannotAffectNewRunOrScheduleRetries() {
        var late = new UncancellableRequest();
        this.fetcher.nextRequest = late;
        var _ = this.startFetch();
        this.poller.stop();
        var oldFailure = new UncancellableRequest();
        this.fetcher.nextRequest = oldFailure;
        var _ = this.startFetch();
        this.reply(late, this.modifiedOf(this.scheduler.now));
        Assertions.assertTrue(this.scheduler.liveTasks().isEmpty());
        Assertions.assertTrue(this.clientTasks.isEmpty());
        this.poller.stop();
        var _ = this.startFetch();
        Assertions.assertTrue(oldFailure.completeExceptionally(new IllegalStateException("obsolete")));
        this.scheduler.runPending();
        Assertions.assertTrue(this.scheduler.liveTasks().isEmpty());
        this.drainClient();
        Assertions.assertTrue(this.delivered.isEmpty());
        Assertions.assertTrue(this.health.isEmpty());
        Assertions.assertTrue(this.warnings.isEmpty());
    }

    @Test
    void conditionalPollingEchoesValidatorHandles304RecoveryAndResetsOnRestart() {
        long source = this.scheduler.now;
        String validator = formatHttpDate(source);

        var first = this.startFetch();
        Assertions.assertNull(this.fetcher.validators.getLast());
        this.reply(first, new FetchResult.Modified(
            replyOf(source),
            new ResponseMetadata(validator, floorSec(source), null, 0L, source, source)));
        this.drainClient();
        Assertions.assertEquals(1, this.delivered.size());
        Assertions.assertTrue(this.delivered.getFirst().advanced());

        var second = this.nextFetch();
        Assertions.assertEquals(validator, this.fetcher.validators.getLast());
        this.reply(second, new FetchResult.NotModified(
            new ResponseMetadata(null, null, null, null, this.scheduler.now, this.scheduler.now)));
        this.drainClient();
        // 304 retains the snapshot for hibernation recovery and keeps validator when omitted on 304.
        Assertions.assertEquals(2, this.delivered.size());
        Assertions.assertFalse(this.delivered.getLast().advanced());
        this.assertNextDelay(250, 250);

        var third = this.nextFetch();
        Assertions.assertEquals(validator, this.fetcher.validators.getLast());
        this.poller.stop();
        this.poller.start();
        this.scheduler.runPending();
        // A new run always starts unconditionally so a fresh session never relies on stale validators.
        Assertions.assertNull(this.fetcher.validators.getLast());
        Assertions.assertTrue(third.isCancelled());
    }

    @Test
    void frozen304StreamPreservesExpiryFiresFrozenWarningAndPerformsPeriodicUnconditionalVerify() {
        long source = this.scheduler.now;
        String validator = formatHttpDate(source);
        this.reply(this.startFetch(), new FetchResult.Modified(
            replyOf(source),
            new ResponseMetadata(validator, floorSec(source), null, 0L, source, source)));
        this.drainClient();

        boolean sawUnconditionalVerifyWhileUsable = false;
        while (this.scheduler.now < source + 120_000) {
            var req = this.nextFetch();
            String sent = this.fetcher.validators.getLast();
            if (sent == null) {
                sawUnconditionalVerifyWhileUsable = true;
                this.reply(req, new FetchResult.Modified(
                    replyOf(source),
                    new ResponseMetadata(validator, floorSec(source), null, 0L, this.scheduler.now,
                        this.scheduler.now)));
            } else {
                Assertions.assertEquals(validator, sent);
                this.reply(req, new FetchResult.NotModified(
                    new ResponseMetadata(validator, floorSec(source), null, null,
                        this.scheduler.now, this.scheduler.now)));
            }
            this.drainClient();
        }
        Assertions.assertTrue(sawUnconditionalVerifyWhileUsable,
            "Extended 304 sequence should periodically issue an unconditional verification GET");
        Assertions.assertEquals(List.of("unavailable"), this.health);
        this.assertNextDelay(20_500, 20_750);

        boolean sawUnconditionalVerifyWhileExpired = false;
        while (this.scheduler.now < source + 300_000) {
            var req = this.nextFetch();
            String sent = this.fetcher.validators.getLast();
            if (sent == null) {
                sawUnconditionalVerifyWhileExpired = true;
                this.reply(req, new FetchResult.Modified(
                    replyOf(source),
                    new ResponseMetadata(validator, floorSec(source), null, 0L, this.scheduler.now,
                        this.scheduler.now)));
            } else {
                this.reply(req, new FetchResult.NotModified(
                    new ResponseMetadata(validator, floorSec(source), null, null,
                        this.scheduler.now, this.scheduler.now)));
            }
            this.drainClient();
        }
        Assertions.assertTrue(sawUnconditionalVerifyWhileExpired);
        Assertions.assertEquals(List.of("frozen"), this.warnings);
        Assertions.assertEquals(List.of("unavailable"), this.health);
    }

    @Test
    void anomalous304HeadersAndMissingValidatorsFallBackSafely() {
        long source = this.scheduler.now;

        // 304 on unconditional first request is treated as a protocol anomaly and retries unconditionally.
        var first = this.startFetch();
        this.reply(first, new FetchResult.NotModified(ResponseMetadata.empty(source, source)));
        this.assertNextDelay(1_000, 1_200);
        var retry = this.nextFetch();
        Assertions.assertNull(this.fetcher.validators.getLast());

        // Accept valid 200 with Last-Modified.
        source = this.scheduler.now;
        String validator = formatHttpDate(source);
        this.reply(retry, new FetchResult.Modified(
            replyOf(source),
            new ResponseMetadata(validator, floorSec(source), null, 0L, source, source)));
        this.drainClient();

        // 304 carrying an older Last-Modified (lagging POP) must retain the newer validator.
        var second = this.nextFetch();
        Assertions.assertEquals(validator, this.fetcher.validators.getLast());
        this.reply(second, new FetchResult.NotModified(
            new ResponseMetadata(formatHttpDate(source - 20_000), floorSec(source - 20_000), null, null,
                this.scheduler.now, this.scheduler.now)));
        var third = this.nextFetch();
        Assertions.assertEquals(validator, this.fetcher.validators.getLast());

        // 304 carrying an unexpectedly newer Last-Modified clears validator and retries unconditionally.
        this.reply(third, new FetchResult.NotModified(
            new ResponseMetadata(formatHttpDate(source + 20_000), floorSec(source + 20_000), null, null,
                this.scheduler.now, this.scheduler.now)));
        this.assertNextDelay(250, 250);
        var fourth = this.nextFetch();
        Assertions.assertNull(this.fetcher.validators.getLast());

        // 200 missing Last-Modified clears validator and continues unconditional polling.
        this.reply(fourth, new FetchResult.Modified(
            replyOf(source + 20_000), ResponseMetadata.empty(this.scheduler.now, this.scheduler.now)));
        var _ = this.nextFetch();
        Assertions.assertNull(this.fetcher.validators.getLast());
    }

    @Test
    void skewedWallClocksAndSuddenNtpJumpsStayAccurateUnderCalibratedServerClock() {
        long[] wallSkewsMs = {
            -24L * 3_600_000L, // PC clock 24 hours behind
            -300_000L,         // PC clock 5 minutes behind
            -3_520L,           // PC clock 3.52 seconds behind
            0L,                // Accurate PC clock
            +3_520L,           // Captured +3.52s skew that caused 5 downloads/cycle
            +300_000L,         // PC clock 5 minutes ahead (previously permanently hibernated)
            +24L * 3_600_000L  // PC clock 24 hours ahead
        };

        for (long wallSkewMs : wallSkewsMs) {
            var stats = runSkewedSimulation(wallSkewMs, false);
            Assertions.assertEquals(0, stats.unavailableEvents,
                "Unexpected unavailability for wall skew " + wallSkewMs + " ms");
            Assertions.assertEquals(12, stats.rotationsDelivered,
                "Every rotation should be delivered for wall skew " + wallSkewMs + " ms");
            Assertions.assertEquals(12, stats.modifiedResponses,
                "Should download exactly 1 HTTP 200 per rotation for wall skew " + wallSkewMs + " ms");
            Assertions.assertTrue(stats.notModifiedResponses <= 6,
                "Calibrated polling should keep 304 probes rare across 12 rotations (skew="
                    + wallSkewMs + " ms, 304s=" + stats.notModifiedResponses + ")");
        }

        // Sudden +2 hour / -2 hour NTP wall-clock jumps mid-session must not disrupt polling or expiry.
        var ntpStats = runSkewedSimulation(3_520L, true);
        Assertions.assertEquals(0, ntpStats.unavailableEvents);
        Assertions.assertEquals(12, ntpStats.rotationsDelivered);
        Assertions.assertEquals(12, ntpStats.modifiedResponses);
        Assertions.assertTrue(ntpStats.notModifiedResponses <= 6);
    }

    @Test
    void sleepResumeDiscontinuityImmediatelyExpiresPreSleepSnapshotOn304() {
        var simScheduler = new ManualScheduler();
        simScheduler.now = 10_000L;
        long serverOrigin = 1_798_911_240_000L;
        var simClientTasks = new ArrayDeque<Runnable>();
        var simDelivered = new ArrayList<MarketReply>();
        var simHealth = new ArrayList<String>();
        var simFetcher = new RecordingFetcher();
        var simPoller = new BazaarPoller(
            simDelivered::add,
            () -> simHealth.add("unavailable"),
            () -> {},
            () -> {},
            simFetcher,
            simScheduler,
            simClientTasks::add,
            () -> simScheduler.now,
            () -> serverOrigin + simScheduler.now + 300_000L);
        try {
            simPoller.start();
            simScheduler.runPending();

            // Initial fresh snapshot at server time T0.
            long t0 = serverOrigin + simScheduler.now;
            String validator = formatHttpDate(t0);
            simFetcher.requests.getLast().complete(new FetchResult.Modified(
                replyOf(t0),
                new ResponseMetadata(validator, floorSec(t0), floorSec(t0), 0L,
                    simScheduler.now - 20L, simScheduler.now)));
            simScheduler.runPending();
            while (!simClientTasks.isEmpty()) {
                simClientTasks.remove().run();
            }
            Assertions.assertEquals(1, simDelivered.size());
            Assertions.assertTrue(simHealth.isEmpty());

            // Advance to next scheduled poll, simulating that the OS slept 5 minutes while nanoTime paused.
            simScheduler.advanceToNext();
            long postWakeServerNow = serverOrigin + simScheduler.now + 300_000L;
            simFetcher.requests.getLast().complete(new FetchResult.NotModified(
                new ResponseMetadata(validator, floorSec(t0), floorSec(postWakeServerNow), 0L,
                    simScheduler.now - 20L, simScheduler.now)));
            simScheduler.runPending();
            while (!simClientTasks.isEmpty()) {
                simClientTasks.remove().run();
            }

            // Pre-sleep snapshot is now >120s old on server time; 304 must mark unavailable instead of recovering.
            Assertions.assertEquals(1, simDelivered.size());
            Assertions.assertEquals(List.of("unavailable"), simHealth);
        } finally {
            simPoller.close();
        }
    }

    @Test
    void coldJoinNearRotationAndStaleProxyDateBehaveSafely() {
        var simScheduler = new ManualScheduler();
        simScheduler.now = 50_000L;
        long serverNow = 1_798_911_267_500L;
        long sourceAge21s = serverNow - 21_000L;
        var simClientTasks = new ArrayDeque<Runnable>();
        var simDelivered = new ArrayList<MarketReply>();
        var simHealth = new ArrayList<String>();
        var simFetcher = new RecordingFetcher();
        var simPoller = new BazaarPoller(
            simDelivered::add, () -> simHealth.add("unavailable"), () -> {}, () -> {},
            simFetcher, simScheduler, simClientTasks::add,
            () -> simScheduler.now, () -> serverNow + 60_000L);
        try {
            simPoller.start();
            simScheduler.runPending();

            // Cold join when source is already 21s old (still usable, past nominal 20s rotation).
            simFetcher.requests.getLast().complete(new FetchResult.Modified(
                replyOf(sourceAge21s),
                new ResponseMetadata(formatHttpDate(sourceAge21s), floorSec(sourceAge21s),
                    floorSec(serverNow), 21L, simScheduler.now - 20L, simScheduler.now)));
            simScheduler.runPending();
            long nextDelay = simScheduler.liveTasks().getFirst().deadline - simScheduler.now;
            Assertions.assertEquals(250L, nextDelay,
                "Cold join on a >20s old usable snapshot should retry shortly instead of sleeping 20s");

            // Stale proxy freezing Date at Last-Modified while Age increments must not corrupt calibration.
            simScheduler.advanceToNext();
            long secondNowMono = simScheduler.now;
            simFetcher.requests.getLast().complete(new FetchResult.NotModified(
                new ResponseMetadata(formatHttpDate(sourceAge21s), floorSec(sourceAge21s),
                    floorSec(sourceAge21s), 21L, secondNowMono - 20L, secondNowMono)));
            simScheduler.runPending();

            // Verify calibration remained accurate: still usable at 90s elapsed, expired by 105s elapsed
            // (true remaining age was 99s; a corrupted calibration would push expiry out to ~120s).
            simScheduler.advanceBy(90_000L);
            while (!simClientTasks.isEmpty()) {
                simClientTasks.remove().run();
            }
            Assertions.assertTrue(simHealth.isEmpty());

            simScheduler.advanceBy(15_000L);
            while (!simClientTasks.isEmpty()) {
                simClientTasks.remove().run();
            }
            Assertions.assertEquals(List.of("unavailable"), simHealth);
        } finally {
            simPoller.close();
        }
    }

    @Test
    void sleepResumeFollowedByOlder200ImmediatelyMarksMarketUnavailable() {
        var simScheduler = new ManualScheduler();
        simScheduler.now = 10_000L;
        long serverOrigin = 1_798_911_240_000L;
        var simClientTasks = new ArrayDeque<Runnable>();
        var simDelivered = new ArrayList<MarketReply>();
        var simHealth = new ArrayList<String>();
        var simFetcher = new RecordingFetcher();
        var simPoller = new BazaarPoller(
            simDelivered::add,
            () -> simHealth.add("unavailable"),
            () -> {},
            () -> {},
            simFetcher,
            simScheduler,
            simClientTasks::add,
            () -> simScheduler.now,
            () -> serverOrigin + simScheduler.now);
        try {
            simPoller.start();
            simScheduler.runPending();

            long t0 = serverOrigin + simScheduler.now;
            simFetcher.requests.getLast().complete(new FetchResult.Modified(
                replyOf(t0),
                new ResponseMetadata(formatHttpDate(t0), floorSec(t0), floorSec(t0), 0L,
                    simScheduler.now - 20L, simScheduler.now)));
            simScheduler.runPending();
            while (!simClientTasks.isEmpty()) {
                simClientTasks.remove().run();
            }
            Assertions.assertEquals(1, simDelivered.size());
            Assertions.assertTrue(simHealth.isEmpty());

            // Advance to next poll, simulate 5-minute OS sleep, and return an OLDER 200 with fresh Date.
            simScheduler.advanceToNext();
            long postWakeServerNow = serverOrigin + simScheduler.now + 300_000L;
            simFetcher.requests.getLast().complete(new FetchResult.Modified(
                replyOf(t0 - 20_000L),
                new ResponseMetadata(formatHttpDate(t0 - 20_000L), floorSec(t0 - 20_000L),
                    floorSec(postWakeServerNow), 0L, simScheduler.now - 20L, simScheduler.now)));
            simScheduler.runPending();
            while (!simClientTasks.isEmpty()) {
                simClientTasks.remove().run();
            }
            Assertions.assertEquals(List.of("unavailable"), simHealth);
        } finally {
            simPoller.close();
        }
    }

    @Test
    void firstCalibrationTightensSlowWallClockFallbackAndRecoversFastWallClockFallback() {
        // Case 1: PC clock is 5 minutes slow and first 200 has no Date; fallback is bounded <= 120s
        // and tightened immediately when a later 304 provides the first valid Date.
        long trueServerOrigin = 1_798_911_240_000L;
        var slowScheduler = new ManualScheduler();
        slowScheduler.now = 10_000L;
        var slowClientTasks = new ArrayDeque<Runnable>();
        var slowHealth = new ArrayList<String>();
        var slowFetcher = new RecordingFetcher();
        var slowPoller = new BazaarPoller(
            _ -> {}, () -> slowHealth.add("unavailable"), () -> {}, () -> {},
            slowFetcher, slowScheduler, slowClientTasks::add,
            () -> slowScheduler.now,
            () -> trueServerOrigin + slowScheduler.now - 300_000L);
        try {
            slowPoller.start();
            slowScheduler.runPending();
            long sourceAlready100sOld = trueServerOrigin + slowScheduler.now - 100_000L;
            String validator = formatHttpDate(sourceAlready100sOld);
            slowFetcher.requests.getLast().complete(new FetchResult.Modified(
                replyOf(sourceAlready100sOld),
                new ResponseMetadata(validator, floorSec(sourceAlready100sOld), null, null,
                    slowScheduler.now - 20L, slowScheduler.now)));
            slowScheduler.runPending();
            while (!slowClientTasks.isEmpty()) {
                slowClientTasks.remove().run();
            }
            Assertions.assertTrue(slowHealth.isEmpty());

            // 20s later, a 304 supplies the first real Date (source is now 120s+ old) -> expires immediately.
            slowScheduler.advanceToNext();
            long serverNow = trueServerOrigin + slowScheduler.now;
            slowFetcher.requests.getLast().complete(new FetchResult.NotModified(
                new ResponseMetadata(validator, floorSec(sourceAlready100sOld), floorSec(serverNow + 25_000L),
                    0L, slowScheduler.now - 20L, slowScheduler.now)));
            slowScheduler.runPending();
            while (!slowClientTasks.isEmpty()) {
                slowClientTasks.remove().run();
            }
            Assertions.assertEquals(List.of("unavailable"), slowHealth);
        } finally {
            slowPoller.close();
        }

        // Case 2: PC clock is 5 minutes fast and first 200 has no Date -> falsely marked unavailable;
        // when a later 304 supplies the first real Date, poller clears validator and fetches unconditionally.
        var fastScheduler = new ManualScheduler();
        fastScheduler.now = 10_000L;
        var fastClientTasks = new ArrayDeque<Runnable>();
        var fastDelivered = new ArrayList<MarketReply>();
        var fastHealth = new ArrayList<String>();
        var fastFetcher = new RecordingFetcher();
        var fastPoller = new BazaarPoller(
            fastDelivered::add, () -> fastHealth.add("unavailable"), () -> {}, () -> {},
            fastFetcher, fastScheduler, fastClientTasks::add,
            () -> fastScheduler.now,
            () -> trueServerOrigin + fastScheduler.now + 300_000L);
        try {
            fastPoller.start();
            fastScheduler.runPending();
            long freshSource = trueServerOrigin + fastScheduler.now;
            String validator = formatHttpDate(freshSource);
            fastFetcher.requests.getLast().complete(new FetchResult.Modified(
                replyOf(freshSource),
                new ResponseMetadata(validator, floorSec(freshSource), null, null,
                    fastScheduler.now - 20L, fastScheduler.now)));
            fastScheduler.runPending();
            while (!fastClientTasks.isEmpty()) {
                fastClientTasks.remove().run();
            }
            Assertions.assertTrue(fastDelivered.isEmpty());
            Assertions.assertEquals(List.of("unavailable"), fastHealth);

            // Next poll returns 304 with real Date showing source is only ~20s old -> schedules unconditional refetch.
            fastScheduler.advanceToNext();
            long serverNow = trueServerOrigin + fastScheduler.now;
            fastFetcher.requests.getLast().complete(new FetchResult.NotModified(
                new ResponseMetadata(validator, floorSec(freshSource), floorSec(serverNow),
                    20L, fastScheduler.now - 20L, fastScheduler.now)));
            fastScheduler.runPending();

            fastScheduler.advanceToNext();
            Assertions.assertNull(fastFetcher.validators.getLast(),
                "First calibration restoring usability without a retained snapshot must refetch unconditionally");
            fastFetcher.requests.getLast().complete(new FetchResult.Modified(
                replyOf(freshSource),
                new ResponseMetadata(validator, floorSec(freshSource),
                    floorSec(trueServerOrigin + fastScheduler.now), 20L,
                    fastScheduler.now - 20L, fastScheduler.now)));
            fastScheduler.runPending();
            while (!fastClientTasks.isEmpty()) {
                fastClientTasks.remove().run();
            }
            Assertions.assertEquals(1, fastDelivered.size());
        } finally {
            fastPoller.close();
        }
    }

    @Test
    void cachedResponseWithLargeAgeAndNoLastModifiedCannotBypassExpiry() {
        var simScheduler = new ManualScheduler();
        simScheduler.now = 10_000L;
        long trueServerNow = 1_798_911_540_000L;
        long oldSource = trueServerNow - 300_000L;
        var simClientTasks = new ArrayDeque<Runnable>();
        var simDelivered = new ArrayList<MarketReply>();
        var simHealth = new ArrayList<String>();
        var simFetcher = new RecordingFetcher();
        var simPoller = new BazaarPoller(
            simDelivered::add, () -> simHealth.add("unavailable"), () -> {}, () -> {},
            simFetcher, simScheduler, simClientTasks::add,
            () -> simScheduler.now, () -> trueServerNow);
        try {
            simPoller.start();
            simScheduler.runPending();

            // Cached 200 with frozen Date == sourceTime, Age=300, and NO Last-Modified.
            simFetcher.requests.getLast().complete(new FetchResult.Modified(
                replyOf(oldSource),
                new ResponseMetadata(null, null, floorSec(oldSource), 300L,
                    simScheduler.now - 20L, simScheduler.now)));
            simScheduler.runPending();
            while (!simClientTasks.isEmpty()) {
                simClientTasks.remove().run();
            }
            Assertions.assertTrue(simDelivered.isEmpty());
            Assertions.assertEquals(List.of("unavailable"), simHealth);
        } finally {
            simPoller.close();
        }
    }

    @Test
    void rejectedConditionalValidatorAndFailedUnconditionalVerifyRecoverCleanly() {
        long source = this.scheduler.now;
        String validator = formatHttpDate(source);

        this.reply(this.startFetch(), new FetchResult.Modified(
            replyOf(source),
            new ResponseMetadata(validator, floorSec(source), null, 0L, source, source)));
        this.drainClient();

        // Conditional request rejected with HTTP 412 clears validator and retries unconditionally.
        var rejected = this.nextFetch();
        Assertions.assertEquals(validator, this.fetcher.validators.getLast());
        this.fail(rejected, new HttpStatusException(412, TEST_URI));
        var retryAfter412 = this.nextFetch();
        Assertions.assertNull(this.fetcher.validators.getLast());

        // Re-establish validator and drive 304s past the 60s unconditional verification deadline.
        long source2 = this.scheduler.now;
        String validator2 = formatHttpDate(source2);
        this.reply(retryAfter412, new FetchResult.Modified(
            replyOf(source2),
            new ResponseMetadata(validator2, floorSec(source2), null, 0L, source2, source2)));
        this.drainClient();

        CompletableFuture<FetchResult> verifyReq = null;
        for (int i = 0; i < 30; i++) {
            var req = this.nextFetch();
            if (this.fetcher.validators.getLast() == null) {
                verifyReq = req;
                break;
            }
            this.reply(req, new FetchResult.NotModified(
                new ResponseMetadata(validator2, floorSec(source2), null, null,
                    this.scheduler.now, this.scheduler.now)));
        }
        Assertions.assertNotNull(verifyReq, "Expected periodic unconditional verification after 60s of 304s");

        // Fail the verification probe: the subsequent retry must STILL be unconditional until a 200 succeeds.
        this.fail(verifyReq, new IllegalStateException("transient timeout during verify"));
        var verifyRetry = this.nextFetch();
        Assertions.assertNull(this.fetcher.validators.getLast(),
            "Failed unconditional verification must remain unconditional on retry");
        this.reply(verifyRetry, new FetchResult.Modified(
            replyOf(this.scheduler.now),
            new ResponseMetadata(formatHttpDate(this.scheduler.now), floorSec(this.scheduler.now), null, 0L,
                this.scheduler.now, this.scheduler.now)));
        var _ = this.nextFetch();
        Assertions.assertNotNull(this.fetcher.validators.getLast());
    }

    @Test
    void futureDatedSourceAndLastModifiedCannotPoisonTheSession() {
        long now = this.scheduler.now;
        long futureSource = now + 3_600_000L;

        // First response has valid Date=now but bogus +1h future lastUpdated -> rejected as invalid.
        this.reply(this.startFetch(), new FetchResult.Modified(
            replyOf(futureSource),
            new ResponseMetadata(formatHttpDate(futureSource), floorSec(futureSource),
                floorSec(now), 0L, now, now)));
        this.drainClient();
        Assertions.assertTrue(this.delivered.isEmpty());

        // Subsequent legitimate rotation with bogus future Last-Modified delivers data without latching validator.
        var next = this.nextFetch();
        long realSource = this.scheduler.now;
        this.reply(next, new FetchResult.Modified(
            replyOf(realSource),
            new ResponseMetadata(formatHttpDate(realSource + 3_600_000L), floorSec(realSource + 3_600_000L),
                floorSec(realSource), 0L, realSource, realSource)));
        this.drainClient();
        Assertions.assertEquals(1, this.delivered.size());
        Assertions.assertTrue(this.delivered.getFirst().advanced());

        var _ = this.nextFetch();
        Assertions.assertNull(this.fetcher.validators.getLast(),
            "Future-dated Last-Modified must not be adopted as a conditional validator");
    }

    @Test
    void interleavedStopCleanupCannotCancelSubsequentStart() {
        this.poller.start();
        this.scheduler.runPending();
        int requestsBeforeStop = this.fetcher.requests.size();
        Assertions.assertEquals(1, requestsBeforeStop);

        // Queue stop() cleanup and immediately start() a new run before draining the scheduler.
        this.poller.stop();
        this.poller.start();
        this.scheduler.runPending();

        Assertions.assertEquals(2, this.fetcher.requests.size());
        Assertions.assertFalse(this.fetcher.requests.getLast().isCancelled(),
            "Stale stop() cleanup must not cancel a newer run's in-flight request");
    }

    private static SimulationStats runSkewedSimulation(long initialWallSkewMs, boolean injectNtpJumps) {
        var simScheduler = new ManualScheduler();
        simScheduler.now = 1_000L;
        long trueServerOrigin = 1_798_911_240_444L;
        var currentWallSkew = new AtomicLong(initialWallSkewMs);
        var simClientTasks = new ArrayDeque<Runnable>();
        var simDelivered = new ArrayList<MarketReply>();
        var simHealth = new ArrayList<String>();
        var simFetcher = new RecordingFetcher();

        // Observed live Hypixel cadence deltas (~20s with realistic jitter).
        long[] rotationDeltas = {
            19_994L, 20_013L, 20_237L, 19_980L, 20_045L, 20_010L,
            19_995L, 20_120L, 20_005L, 19_990L, 20_030L
        };
        long[] rotationTimes = new long[rotationDeltas.length + 1];
        rotationTimes[0] = trueServerOrigin + 1_000L - 4_000L; // Cold join at Age=4s
        for (int i = 0; i < rotationDeltas.length; i++) {
            rotationTimes[i + 1] = rotationTimes[i] + rotationDeltas[i];
        }

        int modifiedCount = 0;
        int notModifiedCount = 0;
        var simPoller = new BazaarPoller(
            simDelivered::add,
            () -> simHealth.add("unavailable"),
            () -> {},
            () -> {},
            simFetcher,
            simScheduler,
            simClientTasks::add,
            () -> simScheduler.now,
            () -> trueServerOrigin + simScheduler.now + currentWallSkew.get());
        try {
            simPoller.start();
            simScheduler.runPending();

            int safety = 0;
            while (safety++ < 200) {
                if (injectNtpJumps && safety == 4) {
                    currentWallSkew.addAndGet(7_200_000L); // +2 hour NTP jump
                } else if (injectNtpJumps && safety == 8) {
                    currentWallSkew.addAndGet(-14_400_000L); // -4 hour NTP jump
                }

                var req = simFetcher.requests.getLast();
                String ifModifiedSince = simFetcher.validators.getLast();
                long sentAt = simScheduler.now;
                long rtt = 25L + (safety % 4) * 10L;
                long headersAt = sentAt + rtt;
                long serverTimeAtHeaders = trueServerOrigin + headersAt;

                // Determine latest published rotation at serverTimeAtHeaders.
                long activeSource = rotationTimes[0];
                for (long rt : rotationTimes) {
                    if (rt <= serverTimeAtHeaders) {
                        activeSource = rt;
                    }
                }
                String activeLastModified = formatHttpDate(activeSource);
                long flooredDate = floorSec(serverTimeAtHeaders);
                long ageSec = Math.max(0L, (flooredDate - floorSec(activeSource)) / 1_000L);

                simScheduler.now = headersAt;
                if (ifModifiedSince != null && ifModifiedSince.equals(activeLastModified)) {
                    notModifiedCount++;
                    req.complete(new FetchResult.NotModified(
                        new ResponseMetadata(activeLastModified, floorSec(activeSource), flooredDate,
                            ageSec, sentAt, headersAt)));
                } else {
                    modifiedCount++;
                    // Simulate 30 ms body streaming/parsing after headers arrive.
                    simScheduler.now = headersAt + 30L;
                    req.complete(new FetchResult.Modified(
                        replyOf(activeSource),
                        new ResponseMetadata(activeLastModified, floorSec(activeSource), flooredDate,
                            ageSec, sentAt, headersAt)));
                }
                simScheduler.runPending();
                while (!simClientTasks.isEmpty()) {
                    simClientTasks.remove().run();
                }

                if (activeSource == rotationTimes[rotationTimes.length - 1]) {
                    break;
                }
                int before = simFetcher.requests.size();
                while (simFetcher.requests.size() == before) {
                    simScheduler.advanceToNext();
                }
            }
            long advancedDeliveries = simDelivered.stream().filter(MarketReply::advanced).count();
            return new SimulationStats((int) advancedDeliveries, modifiedCount, notModifiedCount, simHealth.size());
        } finally {
            simPoller.close();
        }
    }

    private record SimulationStats(
        int rotationsDelivered,
        int modifiedResponses,
        int notModifiedResponses,
        int unavailableEvents
    ) {}

    private CompletableFuture<FetchResult> startFetch() {
        this.poller.start();
        this.scheduler.runPending();
        return this.fetcher.requests.isEmpty() ? null : this.fetcher.requests.getLast();
    }

    private CompletableFuture<FetchResult> nextFetch() {
        int count = this.fetcher.requests.size();
        for (int attempt = 0; attempt < 20 && count == this.fetcher.requests.size(); attempt++) {
            this.scheduler.advanceToNext();
        }
        Assertions.assertTrue(this.fetcher.requests.size() > count, "No next request was scheduled");
        return this.fetcher.requests.getLast();
    }

    private void reply(CompletableFuture<FetchResult> request, FetchResult reply) {
        request.complete(reply);
        this.scheduler.runPending();
    }

    private void fail(CompletableFuture<FetchResult> request, Throwable failure) {
        request.completeExceptionally(failure);
        this.scheduler.runPending();
    }

    private void drainClient() {
        while (!this.clientTasks.isEmpty()) {
            this.clientTasks.remove().run();
        }
    }

    private void assertNextDelay(long min, long max) {
        long delay = this.scheduler.liveTasks().getFirst().deadline - this.scheduler.now;
        Assertions.assertTrue(delay >= min && delay <= max, "Unexpected next timer: " + delay);
    }

    private FetchResult.Modified modifiedOf(long sourceTime) {
        return this.modifiedOf(sourceTime, PRODUCTS);
    }

    private FetchResult.Modified modifiedOf(long sourceTime, Map<String, BazaarProduct> products) {
        return new FetchResult.Modified(
            replyOf(sourceTime, products),
            ResponseMetadata.empty(this.scheduler.now, this.scheduler.now));
    }

    private static ParsedMarketReply replyOf(long sourceTime) {
        return replyOf(sourceTime, PRODUCTS);
    }

    private static ParsedMarketReply replyOf(long sourceTime, Map<String, BazaarProduct> products) {
        return new ParsedMarketReply(
            sourceTime,
            MarketSnapshot.fromProducts(products, sourceTime > 0 ? Instant.ofEpochMilli(sourceTime) : null));
    }

    private static long floorSec(long epochMs) {
        return Math.floorDiv(epochMs, 1_000L) * 1_000L;
    }

    private static String formatHttpDate(long epochMs) {
        return DateTimeFormatter.RFC_1123_DATE_TIME.format(
            Instant.ofEpochMilli(floorSec(epochMs)).atOffset(ZoneOffset.UTC));
    }

    private static final class RecordingFetcher implements BazaarPoller.MarketFetcher {
        private final List<CompletableFuture<FetchResult>> requests = new ArrayList<>();
        private final List<@Nullable String> validators = new ArrayList<>();
        private @Nullable CompletableFuture<FetchResult> nextRequest;
        private @Nullable RuntimeException nextError;

        @Override
        public CompletableFuture<FetchResult> fetch(@Nullable String ifModifiedSince) {
            if (this.nextError != null) {
                var error = this.nextError;
                this.nextError = null;
                throw error;
            }
            var request = this.nextRequest == null
                ? new CompletableFuture<FetchResult>()
                : this.nextRequest;
            this.nextRequest = null;
            this.requests.add(request);
            this.validators.add(ifModifiedSince);
            return request;
        }

        @Override
        public void abortCurrentRequest() {}

        @Override
        public void close() {}
    }

    private static final class UncancellableRequest extends CompletableFuture<FetchResult> {
        @Override
        public boolean cancel(boolean mayInterruptIfRunning) {
            return false;
        }
    }

    private static final class ManualScheduler extends ScheduledThreadPoolExecutor {
        private long now = 1_000_000;
        private long sequence;
        private final Queue<Runnable> pending = new ArrayDeque<>();
        private final PriorityQueue<ScheduledTask> timers = new PriorityQueue<>(Comparator
            .comparingLong((ScheduledTask task) -> task.deadline).thenComparingLong(task -> task.sequence));

        private ManualScheduler() {
            super(1);
        }

        private List<ScheduledTask> liveTasks() {
            return this.timers.stream().filter(task -> !task.isDone())
                .sorted(Comparator.comparingLong(task -> task.deadline)).toList();
        }

        private void runPending() {
            while (!this.pending.isEmpty()) {
                this.pending.remove().run();
            }
        }

        private void advanceBy(long delay) {
            this.advanceTo(this.now + delay);
        }

        private void advanceToNext() {
            var tasks = this.liveTasks();
            Assertions.assertFalse(tasks.isEmpty(), "No scheduled work");
            this.advanceTo(tasks.getFirst().deadline);
        }

        private void advanceTo(long target) {
            this.runPending();
            while (!this.timers.isEmpty() && this.timers.element().deadline <= target) {
                var timer = this.timers.remove();
                if (!timer.isDone()) {
                    this.now = Math.max(this.now, timer.deadline);
                    timer.run();
                    this.runPending();
                }
            }
            this.now = Math.max(this.now, target);
        }

        @Override
        public void execute(Runnable task) {
            if (this.isShutdown()) {
                throw new RejectedExecutionException("scheduler stopped");
            }
            this.pending.add(task);
        }

        @Override
        public ScheduledFuture<?> schedule(Runnable task, long delay, TimeUnit unit) {
            if (this.isShutdown()) {
                throw new RejectedExecutionException("scheduler stopped");
            }
            var timer = new ScheduledTask(task, this.now + unit.toMillis(delay), ++this.sequence);
            this.timers.add(timer);
            return timer;
        }
    }

    private static final class ScheduledTask extends FutureTask<Void> implements ScheduledFuture<Void> {
        private final long deadline;
        private final long sequence;

        private ScheduledTask(Runnable task, long deadline, long sequence) {
            super(task, null);
            this.deadline = deadline;
            this.sequence = sequence;
        }

        @Override
        public long getDelay(TimeUnit unit) {
            return unit.convert(this.deadline, TimeUnit.MILLISECONDS);
        }

        @Override
        public int compareTo(Delayed other) {
            return Long.compare(this.getDelay(TimeUnit.MILLISECONDS), other.getDelay(TimeUnit.MILLISECONDS));
        }
    }
}
