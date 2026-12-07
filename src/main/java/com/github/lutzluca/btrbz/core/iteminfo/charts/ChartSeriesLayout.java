package com.github.lutzluca.btrbz.core.iteminfo.charts;

import com.github.lutzluca.btrbz.data.coflnet.HistoryPoint;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;
import org.jetbrains.annotations.Nullable;

/** Pure series gap-splitting, gap detection, pixel-column downsampling, hover picking, and statistics. */
public final class ChartSeriesLayout {
    private ChartSeriesLayout() {}

    /** Computes the maximum gap allowed between adjacent connected samples. */
    public static long maxConnectedGapMillis(List<HistoryPoint> points, @Nullable Duration expectedCadence) {
        long cadence = expectedCadence == null ? 0L : expectedCadence.toMillis();
        if (cadence <= 0L) {
            cadence = inferCadenceMillis(points);
        }
        if (cadence <= 0L) {
            return Long.MAX_VALUE;
        }
        return cadence > Long.MAX_VALUE / 3 ? Long.MAX_VALUE : cadence * 3L;
    }

    /** Splits one series into contiguous runs, breaking on missing values or data gaps. */
    public static List<List<Sample>> contiguousRuns(
        List<HistoryPoint> points,
        Instant windowStart,
        Instant windowEnd,
        long maxGapMillis,
        Function<HistoryPoint, @Nullable Double> extractor
    ) {
        var runs = new ArrayList<List<Sample>>();
        var current = new ArrayList<Sample>();
        Instant previousTime = null;

        for (var point : points) {
            Instant time = point.timestamp();
            if (time.isBefore(windowStart) || time.isAfter(windowEnd)) {
                continue;
            }
            Double value = extractor.apply(point);
            if (value == null || !Double.isFinite(value)) {
                flushRun(runs, current);
                previousTime = null;
                continue;
            }
            if (previousTime != null) {
                long gap = time.toEpochMilli() - previousTime.toEpochMilli();
                if (gap <= 0L || gap > maxGapMillis) {
                    flushRun(runs, current);
                }
            }
            current.add(new Sample(time, value));
            previousTime = time;
        }
        flushRun(runs, current);
        return List.copyOf(runs);
    }

    /** Finds shared missing intervals strictly between visible samples where the gap exceeds {@code maxGapMillis}. */
    public static List<Gap> findSharedGaps(
        List<HistoryPoint> points,
        Instant windowStart,
        Instant windowEnd,
        long maxGapMillis,
        Predicate<HistoryPoint> hasVisibleValue
    ) {
        if (maxGapMillis == Long.MAX_VALUE) {
            return List.of();
        }
        var gaps = new ArrayList<Gap>();
        Instant previousTime = null;
        for (var point : points) {
            Instant time = point.timestamp();
            if (time.isBefore(windowStart) || time.isAfter(windowEnd) || !hasVisibleValue.test(point)) {
                continue;
            }
            if (previousTime != null && time.toEpochMilli() - previousTime.toEpochMilli() > maxGapMillis) {
                gaps.add(new Gap(previousTime, time));
            }
            previousTime = time;
        }
        return List.copyOf(gaps);
    }

    /** Reduces a dense run to at most 4 extrema-preserving points per pixel column. */
    public static List<Sample> downsampleRun(
        List<Sample> run,
        Instant windowStart,
        Instant windowEnd,
        int plotWidth
    ) {
        if (run.size() <= 2 || plotWidth <= 1 || !windowEnd.isAfter(windowStart)) {
            return run;
        }
        long startMs = windowStart.toEpochMilli();
        long spanMs = windowEnd.toEpochMilli() - startMs;
        var reduced = new ArrayList<Sample>(Math.min(run.size(), plotWidth * 2));
        var bucket = new ArrayList<Sample>();
        int currentColumn = Integer.MIN_VALUE;

        for (var sample : run) {
            double fraction = Math.clamp((double) (sample.time().toEpochMilli() - startMs) / spanMs, 0.0, 1.0);
            int column = (int) Math.round(fraction * (plotWidth - 1));
            if (column != currentColumn) {
                flushBucket(reduced, bucket);
                bucket.clear();
                currentColumn = column;
            }
            bucket.add(sample);
        }
        flushBucket(reduced, bucket);
        return List.copyOf(reduced);
    }

    /**
     * Picks a hovered sample only when {@code target} lies inside a connected run
     * ({@code gap <= maxConnectedGapMillis}) or within {@code isolatedToleranceMillis} of a visible sample.
     */
    public static Optional<HistoryPoint> pickVisible(
        List<HistoryPoint> points,
        Instant target,
        long maxConnectedGapMillis,
        long isolatedToleranceMillis,
        Predicate<HistoryPoint> hasVisibleValue
    ) {
        if (points.isEmpty() || target == null) {
            return Optional.empty();
        }
        int next = lowerBound(points, target);

        HistoryPoint before = null;
        int beforeIndex = -1;
        for (int index = next - 1; index >= 0; index--) {
            var candidate = points.get(index);
            if (hasVisibleValue.test(candidate)) {
                before = candidate;
                beforeIndex = index;
                break;
            }
        }
        HistoryPoint after = null;
        int afterIndex = -1;
        for (int index = next; index < points.size(); index++) {
            var candidate = points.get(index);
            if (hasVisibleValue.test(candidate)) {
                after = candidate;
                afterIndex = index;
                break;
            }
        }

        long targetMs = target.toEpochMilli();
        long distBefore = before == null ? Long.MAX_VALUE : targetMs - before.timestamp().toEpochMilli();
        long distAfter = after == null ? Long.MAX_VALUE : after.timestamp().toEpochMilli() - targetMs;

        // Direct proximity hit (isolated points or endpoints).
        long tol = Math.max(0L, isolatedToleranceMillis);
        HistoryPoint close = null;
        if (before != null && distBefore <= tol) {
            close = before;
        }
        if (after != null && distAfter <= tol && (close == null || distAfter < distBefore)) {
            close = after;
        }
        if (close != null) {
            return Optional.of(close);
        }

        // Between two adjacent connected samples: snap to closer endpoint, never across a null or time gap.
        if (before != null && after != null && afterIndex == beforeIndex + 1) {
            long gap = after.timestamp().toEpochMilli() - before.timestamp().toEpochMilli();
            if (gap > 0L && gap <= maxConnectedGapMillis) {
                return Optional.of(distBefore <= distAfter ? before : after);
            }
        }
        return Optional.empty();
    }

    /** Equal-weight statistics over visible non-null samples in {@code [windowStart, windowEnd]}. */
    public static Optional<RangeStats> stats(
        List<HistoryPoint> points,
        Instant windowStart,
        Instant windowEnd,
        Function<HistoryPoint, @Nullable Double> extractor
    ) {
        int count = 0;
        double sum = 0.0;
        double low = Double.POSITIVE_INFINITY;
        double high = Double.NEGATIVE_INFINITY;
        Double first = null;
        Double last = null;

        for (var point : points) {
            if (point.timestamp().isBefore(windowStart) || point.timestamp().isAfter(windowEnd)) {
                continue;
            }
            Double value = extractor.apply(point);
            if (value == null || !Double.isFinite(value)) {
                continue;
            }
            count++;
            sum += value;
            low = Math.min(low, value);
            high = Math.max(high, value);
            if (first == null) {
                first = value;
            }
            last = value;
        }
        if (count == 0) {
            return Optional.empty();
        }
        Double percent = count >= 2 && first != 0.0 ? (last - first) / first * 100.0 : null;
        return Optional.of(new RangeStats(count, low, high, sum / count, first, last, percent));
    }

    private static long inferCadenceMillis(List<HistoryPoint> points) {
        if (points.size() < 2) {
            return 0L;
        }
        long[] intervals = new long[points.size() - 1];
        int valid = 0;
        for (int index = 1; index < points.size(); index++) {
            long diff = points.get(index).timestamp().toEpochMilli()
                - points.get(index - 1).timestamp().toEpochMilli();
            if (diff > 0L) {
                intervals[valid++] = diff;
            }
        }
        if (valid == 0) {
            return 0L;
        }
        Arrays.sort(intervals, 0, valid);
        return intervals[(valid - 1) / 4];
    }

    private static void flushRun(List<List<Sample>> runs, List<Sample> current) {
        if (!current.isEmpty()) {
            runs.add(List.copyOf(current));
            current.clear();
        }
    }

    private static void flushBucket(List<Sample> out, List<Sample> bucket) {
        if (bucket.isEmpty()) {
            return;
        }
        if (bucket.size() <= 2) {
            out.addAll(bucket);
            return;
        }
        int low = 0;
        int high = 0;
        for (int index = 1; index < bucket.size(); index++) {
            double value = bucket.get(index).value();
            if (value < bucket.get(low).value()) {
                low = index;
            }
            if (value > bucket.get(high).value()) {
                high = index;
            }
        }
        int lastAdded = -1;
        for (int index : new int[]{0, Math.min(low, high), Math.max(low, high), bucket.size() - 1}) {
            if (index != lastAdded) {
                out.add(bucket.get(index));
                lastAdded = index;
            }
        }
    }

    private static int lowerBound(List<HistoryPoint> points, Instant target) {
        int low = 0;
        int high = points.size();
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (points.get(middle).timestamp().isBefore(target)) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        return low;
    }

    public record Sample(Instant time, double value) {}

    public record Gap(Instant start, Instant end) {}

    public record RangeStats(
        int samples,
        double low,
        double high,
        double average,
        double first,
        double last,
        @Nullable Double percentChange
    ) {}
}
