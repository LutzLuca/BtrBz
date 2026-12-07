package com.github.lutzluca.btrbz.core.iteminfo.charts;

import com.github.lutzluca.btrbz.data.coflnet.HistoryPoint;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class ChartLayoutTest {
    @Test
    void yAxisTicksEncloseDataAndPreserveQuarterStepPrecision() {
        var axis = ChartScale.yAxis(202_100.0, 207_400.0, 4, false);
        Assertions.assertTrue(axis.min() <= 202_100.0);
        Assertions.assertTrue(axis.max() >= 207_400.0);
        Assertions.assertEquals(axis.min(), axis.ticks().getFirst().value(), 1e-6);
        Assertions.assertEquals(axis.max(), axis.ticks().getLast().value(), 1e-6);
        Assertions.assertEquals(List.of("202k", "204k", "206k", "208k"),
            axis.ticks().stream().map(ChartScale.YTick::label).toList());

        // 2.5 multiplier steps must keep both significant fractional digits (not round 0.25 -> 0.3).
        Assertions.assertEquals("0.25", ChartScale.formatAxisValue(0.25, 0.25, 1.0));
        Assertions.assertEquals("0.75", ChartScale.formatAxisValue(0.75, 0.25, 1.0));
        Assertions.assertEquals("1.25B", ChartScale.formatAxisValue(1_250_000_000.0, 250_000_000.0, 2_000_000_000.0));

        // Flat series produces a valid non-zero span enclosing the value.
        var flat = ChartScale.yAxis(150.0, 150.0, 4, false);
        Assertions.assertTrue(flat.min() < 150.0 && flat.max() > 150.0);
        Assertions.assertTrue(flat.min() >= 0.0);

        // Integer volume scale never produces fractional steps.
        var volume = ChartScale.yAxis(700_000.0, 1_350_000.0, 3, true);
        Assertions.assertTrue(volume.step() >= 1.0);
        Assertions.assertTrue(volume.min() <= 700_000.0);
        Assertions.assertTrue(volume.max() >= 1_350_000.0);
    }

    @Test
    void timeTicksRespectLocalClockBoundariesAndDisambiguateDstFallBack() {
        var berlin = ZoneId.of("Europe/Berlin");

        // Spring forward (2026-03-29): 02:00 does not exist, 03:00/06:00/09:00 remain on local clock boundaries.
        var springStart = Instant.parse("2026-03-28T23:00:00Z"); // 00:00 +01:00
        var springEnd = Instant.parse("2026-03-29T10:00:00Z"); // 12:00 +02:00
        var springTicks = ChartScale.timeTicks(springStart, springEnd, 4, berlin);
        var springLabels = springTicks.stream().map(ChartScale.TimeTick::label).toList();
        Assertions.assertTrue(springLabels.contains("03:00"));
        Assertions.assertTrue(springLabels.contains("06:00"));
        Assertions.assertTrue(springLabels.contains("09:00"));

        // Fall back (2026-10-25): 02:00 occurs twice and must be disambiguated with offsets.
        var fallStart = Instant.parse("2026-10-24T23:00:00Z"); // 01:00 +02:00
        var fallEnd = Instant.parse("2026-10-25T03:00:00Z"); // 04:00 +01:00
        var fallTicks = ChartScale.timeTicks(fallStart, fallEnd, 6, berlin);
        var fallLabels = fallTicks.stream().map(ChartScale.TimeTick::label).toList();
        Assertions.assertTrue(fallLabels.contains("02:00 +02:00"));
        Assertions.assertTrue(fallLabels.contains("02:00 +01:00"));
        Assertions.assertNotEquals(
            ChartScale.formatDetailTime(Instant.parse("2026-10-25T00:30:00Z"), berlin),
            ChartScale.formatDetailTime(Instant.parse("2026-10-25T01:30:00Z"), berlin));

        var weekStart = Instant.parse("2026-12-01T00:00:00Z");
        var daily = ChartScale.timeTicks(weekStart, weekStart.plus(Duration.ofDays(7)), 7, ZoneOffset.UTC);
        Assertions.assertFalse(daily.isEmpty());
    }

    @Test
    void splitsRunsFindsSharedGapsAndDownsamplesPreservingExtrema() {
        var base = Instant.parse("2026-12-01T00:00:00Z");
        var points = List.of(
            point(base, 100.0),
            point(base.plusSeconds(60), 110.0),
            point(base.plusSeconds(120), null),
            point(base.plusSeconds(180), 120.0),
            point(base.plusSeconds(1800), 130.0));

        long maxGap = ChartSeriesLayout.maxConnectedGapMillis(points, Duration.ofSeconds(60));
        var runs = ChartSeriesLayout.contiguousRuns(points, base, base.plusSeconds(2000), maxGap,
            HistoryPoint::buyOrderPrice);
        Assertions.assertEquals(3, runs.size());
        Assertions.assertEquals(2, runs.get(0).size());
        Assertions.assertEquals(1, runs.get(1).size());
        Assertions.assertEquals(1, runs.get(2).size());

        var gaps = ChartSeriesLayout.findSharedGaps(points, base, base.plusSeconds(2000), maxGap,
            point -> point.buyOrderPrice() != null);
        Assertions.assertEquals(1, gaps.size());
        Assertions.assertEquals(base.plusSeconds(180), gaps.getFirst().start());
        Assertions.assertEquals(base.plusSeconds(1800), gaps.getFirst().end());

        // Dense column preserves both the spike (500) and dip (10).
        var dense = List.of(
            new ChartSeriesLayout.Sample(base, 100.0),
            new ChartSeriesLayout.Sample(base.plusSeconds(1), 500.0),
            new ChartSeriesLayout.Sample(base.plusSeconds(2), 10.0),
            new ChartSeriesLayout.Sample(base.plusSeconds(3), 120.0));
        var reduced = ChartSeriesLayout.downsampleRun(dense, base, base.plusSeconds(3600), 100);
        Assertions.assertTrue(reduced.stream().anyMatch(sample -> sample.value() == 500.0));
        Assertions.assertTrue(reduced.stream().anyMatch(sample -> sample.value() == 10.0));
    }

    @Test
    void pickVisibleNeverSnapsAcrossWideGapsAndComputesRangeStats() {
        var base = Instant.parse("2026-12-01T00:00:00Z");
        var points = List.of(
            point(base, 100.0),
            point(base.plus(Duration.ofHours(2)), 110.0),
            point(base.plus(Duration.ofHours(10)), 150.0));

        long maxGap = Duration.ofHours(6).toMillis();
        long tightTol = Duration.ofMinutes(15).toMillis();

        // Midpoint of the 8-hour gap must NOT snap to either side.
        Assertions.assertTrue(ChartSeriesLayout.pickVisible(
            points, base.plus(Duration.ofHours(6)), maxGap, tightTol, _ -> true).isEmpty());
        // Midpoint of the connected 2-hour segment snaps cleanly.
        Assertions.assertEquals(base, ChartSeriesLayout.pickVisible(
            points, base.plus(Duration.ofMinutes(45)), maxGap, tightTol, _ -> true).orElseThrow().timestamp());
        // Tight hover right next to an edge point still snaps.
        Assertions.assertEquals(base.plus(Duration.ofHours(10)), ChartSeriesLayout.pickVisible(
            points, base.plus(Duration.ofHours(10)).minus(Duration.ofMinutes(5)), maxGap, tightTol, _ -> true)
            .orElseThrow().timestamp());

        var stats = ChartSeriesLayout.stats(points, base, base.plus(Duration.ofHours(10)), HistoryPoint::buyOrderPrice)
            .orElseThrow();
        Assertions.assertEquals(3, stats.samples());
        Assertions.assertEquals(100.0, stats.low());
        Assertions.assertEquals(150.0, stats.high());
        Assertions.assertEquals(120.0, stats.average());
        Assertions.assertEquals(50.0, stats.percentChange(), 1e-6);

        // An intermediate null sample breaks the run even when surrounding timestamps are within maxGap.
        var withNullBreak = List.of(
            point(base, 100.0),
            point(base.plus(Duration.ofHours(1)), null),
            point(base.plus(Duration.ofHours(2)), 110.0));
        Assertions.assertTrue(ChartSeriesLayout.pickVisible(
            withNullBreak,
            base.plus(Duration.ofHours(1)),
            maxGap,
            tightTol,
            p -> p.buyOrderPrice() != null).isEmpty());
    }

    private static HistoryPoint point(Instant time, Double buyOrderPrice) {
        return new HistoryPoint(time, buyOrderPrice, null, null, null, null, null, null, null, null, null);
    }
}
