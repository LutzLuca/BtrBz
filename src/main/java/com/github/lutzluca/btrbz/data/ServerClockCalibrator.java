package com.github.lutzluca.btrbz.data;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Estimates the offset {@code serverEpochMs - monotonicMs} from floored 1-second HTTP Date headers
 * by intersecting a rolling window of monotonic validity intervals.
 */
final class ServerClockCalibrator {

    private static final int MAX_SAMPLES = 12;
    private static final long HTTP_DATE_QUANTUM_MS = 1_000L;
    private static final long POP_TOLERANCE_MS = 25L;
    private static final long MAX_RTT_WHEN_CALIBRATED_MS = 5_000L;
    private static final long DISCONTINUITY_THRESHOLD_MS = 2_000L;

    private final Deque<Interval> window = new ArrayDeque<>(MAX_SAMPLES);
    private boolean calibrated;
    private long intersectionLower;
    private long intersectionUpper;

    /**
     * Records one HTTP Date observation bracketed by monotonic send and header-arrival times.
     *
     * @return {@code true} if an existing calibration shifted sharply (for example after system sleep)
     */
    boolean record(long sentAtMonoMs, long headersAtMonoMs, long serverDateEpochMs) {
        if (serverDateEpochMs <= 0L || headersAtMonoMs < sentAtMonoMs) {
            return false;
        }
        long rttMs = headersAtMonoMs - sentAtMonoMs;
        long lower = serverDateEpochMs - headersAtMonoMs - POP_TOLERANCE_MS;
        long upper = serverDateEpochMs + HTTP_DATE_QUANTUM_MS - sentAtMonoMs + POP_TOLERANCE_MS;
        var sample = new Interval(lower, upper);

        if (this.calibrated && rttMs > MAX_RTT_WHEN_CALIBRATED_MS && intersectsWithAll(this.window, sample)) {
            return false;
        }

        boolean wasCalibrated = this.calibrated;
        long previousOffset = wasCalibrated ? this.estimatedOffsetMs() : 0L;

        while (!this.window.isEmpty() && !intersectsWithAll(this.window, sample)) {
            this.window.removeFirst();
        }
        this.window.addLast(sample);
        while (this.window.size() > MAX_SAMPLES) {
            this.window.removeFirst();
        }
        this.recomputeIntersection();

        return wasCalibrated
            && Math.abs(this.estimatedOffsetMs() - previousOffset) >= DISCONTINUITY_THRESHOLD_MS;
    }

    boolean isCalibrated() {
        return this.calibrated;
    }

    long estimatedOffsetMs() {
        if (!this.calibrated) {
            throw new IllegalStateException("Server clock is not calibrated");
        }
        return this.intersectionLower + ((this.intersectionUpper - this.intersectionLower) / 2L);
    }

    long estimatedServerNow(long monotonicNowMs) {
        return monotonicNowMs + this.estimatedOffsetMs();
    }

    long intervalWidthMs() {
        return this.calibrated ? this.intersectionUpper - this.intersectionLower : Long.MAX_VALUE;
    }

    void reset() {
        this.window.clear();
        this.calibrated = false;
        this.intersectionLower = 0L;
        this.intersectionUpper = 0L;
    }

    private void recomputeIntersection() {
        long maxLower = Long.MIN_VALUE;
        long minUpper = Long.MAX_VALUE;
        for (var interval : this.window) {
            if (interval.lower() > maxLower) {
                maxLower = interval.lower();
            }
            if (interval.upper() < minUpper) {
                minUpper = interval.upper();
            }
        }
        this.intersectionLower = maxLower;
        this.intersectionUpper = minUpper;
        this.calibrated = !this.window.isEmpty() && maxLower <= minUpper;
    }

    private static boolean intersectsWithAll(Deque<Interval> existing, Interval candidate) {
        long maxLower = candidate.lower();
        long minUpper = candidate.upper();
        for (var interval : existing) {
            if (interval.lower() > maxLower) {
                maxLower = interval.lower();
            }
            if (interval.upper() < minUpper) {
                minUpper = interval.upper();
            }
            if (maxLower > minUpper) {
                return false;
            }
        }
        return true;
    }

    private record Interval(long lower, long upper) {}
}
