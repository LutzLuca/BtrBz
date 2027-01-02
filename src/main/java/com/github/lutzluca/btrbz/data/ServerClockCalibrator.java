package com.github.lutzluca.btrbz.data;

/**
 * Tracks the estimated offset {@code serverEpochMs - monotonicMs} from floored 1-second HTTP Date
 * headers using a single-sample midpoint estimate ({@code dateMs + 500 - (sentAt + headersAt) / 2}).
 */
final class ServerClockCalibrator {

    private static final long HTTP_DATE_MIDPOINT_MS = 500L;
    private static final long MAX_RTT_WHEN_CALIBRATED_MS = 5_000L;
    private static final long DISCONTINUITY_THRESHOLD_MS = 2_000L;

    enum UpdateOutcome {
        IGNORED,
        INITIALIZED,
        UPDATED,
        DISCONTINUITY
    }

    private boolean calibrated;
    private long estimatedOffsetMs;

    /**
     * Records one HTTP Date observation bracketed by monotonic send and header-arrival times.
     */
    UpdateOutcome record(
        long sentAtMonoMs,
        long headersAtMonoMs,
        long serverDateEpochMs,
        boolean allowBackwardJump
    ) {
        if (serverDateEpochMs <= 0L || headersAtMonoMs < sentAtMonoMs) {
            return UpdateOutcome.IGNORED;
        }
        long rttMs = headersAtMonoMs - sentAtMonoMs;
        if (this.calibrated && rttMs > MAX_RTT_WHEN_CALIBRATED_MS) {
            return UpdateOutcome.IGNORED;
        }

        long midpointMonoMs = sentAtMonoMs + (rttMs / 2L);
        long candidateOffset = serverDateEpochMs + HTTP_DATE_MIDPOINT_MS - midpointMonoMs;
        if (!this.calibrated) {
            this.estimatedOffsetMs = candidateOffset;
            this.calibrated = true;
            return UpdateOutcome.INITIALIZED;
        }

        long delta = candidateOffset - this.estimatedOffsetMs;
        if (!allowBackwardJump && delta <= -DISCONTINUITY_THRESHOLD_MS) {
            // Cached intermediaries serving an older Date shift the estimate backward;
            // keep the established clock rather than letting a stale header poison it.
            return UpdateOutcome.IGNORED;
        }

        this.estimatedOffsetMs = candidateOffset;
        return Math.abs(delta) >= DISCONTINUITY_THRESHOLD_MS
            ? UpdateOutcome.DISCONTINUITY
            : UpdateOutcome.UPDATED;
    }

    boolean isCalibrated() {
        return this.calibrated;
    }

    long estimatedOffsetMs() {
        if (!this.calibrated) {
            throw new IllegalStateException("Server clock is not calibrated");
        }
        return this.estimatedOffsetMs;
    }

    long estimatedServerNow(long monotonicNowMs) {
        return monotonicNowMs + this.estimatedOffsetMs();
    }

    void reset() {
        this.calibrated = false;
        this.estimatedOffsetMs = 0L;
    }
}
