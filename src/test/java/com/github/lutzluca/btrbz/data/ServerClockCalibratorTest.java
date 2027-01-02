package com.github.lutzluca.btrbz.data;

import com.github.lutzluca.btrbz.data.ServerClockCalibrator.UpdateOutcome;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class ServerClockCalibratorTest {

    @Test
    void computesSingleSampleMidpointAndTracksNormalUpdates() {
        var calibrator = new ServerClockCalibrator();
        long trueOffset = 1_798_911_000_520L;

        // sent=1000, headers=1020 -> midpoint=1010; serverDate=1798911001000 -> offset=1798911000490 (within 30 ms)
        Assertions.assertEquals(
            UpdateOutcome.INITIALIZED,
            calibrator.record(1_000L, 1_020L, 1_798_911_001_000L, true));
        Assertions.assertTrue(calibrator.isCalibrated());
        Assertions.assertTrue(Math.abs(calibrator.estimatedOffsetMs() - trueOffset) <= 500L);

        Assertions.assertEquals(
            UpdateOutcome.UPDATED,
            calibrator.record(21_600L, 21_620L, 1_798_911_022_000L, true));
        Assertions.assertTrue(Math.abs(calibrator.estimatedOffsetMs() - trueOffset) <= 500L);
    }

    @Test
    void detectsForwardSleepResumeDiscontinuityAndIgnoresStaleBackwardJumps() {
        var calibrator = new ServerClockCalibrator();
        long offsetBeforeSleep = 1_700_000_000_000L;
        Assertions.assertEquals(
            UpdateOutcome.INITIALIZED,
            calibrator.record(1_000L, 1_020L, offsetBeforeSleep + 1_000L, true));

        // Cached proxy serving a 60s-old Date while Age > 1 shifts offset backward; must be ignored.
        Assertions.assertEquals(
            UpdateOutcome.IGNORED,
            calibrator.record(21_000L, 21_020L, offsetBeforeSleep + 21_000L - 60_000L, false));
        Assertions.assertTrue(Math.abs(calibrator.estimatedOffsetMs() - (offsetBeforeSleep + 490L)) <= 10L);

        // Laptop slept 5 minutes while monotonic clock paused; server epoch jumped +300_000 ms forward.
        long offsetAfterSleep = offsetBeforeSleep + 300_000L;
        Assertions.assertEquals(
            UpdateOutcome.DISCONTINUITY,
            calibrator.record(22_000L, 22_030L, offsetAfterSleep + 22_000L, false));
        Assertions.assertTrue(Math.abs(calibrator.estimatedOffsetMs() - offsetAfterSleep) <= 600L);
    }

    @Test
    void ignoresAllSlowSamplesOnceCalibrated() {
        var calibrator = new ServerClockCalibrator();
        long baseOffset = 1_700_000_000_000L;
        Assertions.assertEquals(
            UpdateOutcome.INITIALIZED,
            calibrator.record(1_000L, 1_020L, baseOffset + 1_000L, true));
        long initialOffset = calibrator.estimatedOffsetMs();

        // Both consistent and contradictory slow requests (> 5s RTT) are ignored once calibrated.
        Assertions.assertEquals(
            UpdateOutcome.IGNORED,
            calibrator.record(20_000L, 28_000L, baseOffset + 24_000L, true));
        Assertions.assertEquals(
            UpdateOutcome.IGNORED,
            calibrator.record(40_000L, 48_000L, baseOffset + 340_000L, true));
        Assertions.assertEquals(initialOffset, calibrator.estimatedOffsetMs());
    }
}
