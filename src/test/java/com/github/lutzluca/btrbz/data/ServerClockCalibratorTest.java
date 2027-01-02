package com.github.lutzluca.btrbz.data;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class ServerClockCalibratorTest {

    @Test
    void narrowsFlooredOneSecondDatesAcrossMultiplePhases() {
        var calibrator = new ServerClockCalibrator();
        long trueOffset = 1_798_911_000_520L;

        // Simulate 7 requests hitting varied sub-second phases (spanning .000 to .950) with 20 ms RTT.
        long[] sendTimes = {1_000L, 21_610L, 42_150L, 62_830L, 83_470L, 104_090L, 124_420L};
        for (long sentAt : sendTimes) {
            long headersAt = sentAt + 20L;
            long serverMid = sentAt + 10L + trueOffset;
            long flooredDate = (serverMid / 1_000L) * 1_000L;
            Assertions.assertFalse(calibrator.record(sentAt, headersAt, flooredDate));
        }

        Assertions.assertTrue(calibrator.isCalibrated());
        Assertions.assertTrue(Math.abs(calibrator.estimatedOffsetMs() - trueOffset) <= 80L,
            "Expected calibrated offset near trueOffset, error=" + (calibrator.estimatedOffsetMs() - trueOffset));
        Assertions.assertTrue(calibrator.intervalWidthMs() <= 300L,
            "Expected narrowed interval width, got " + calibrator.intervalWidthMs());
    }

    @Test
    void absorbsSmallPopClockJitterWithoutResetting() {
        var calibrator = new ServerClockCalibrator();
        long trueOffset = 1_700_000_000_500L;
        calibrator.record(1_000L, 1_020L, ((1_010L + trueOffset) / 1_000L) * 1_000L);
        calibrator.record(21_480L, 21_500L, ((21_490L + trueOffset) / 1_000L) * 1_000L);
        long widthBefore = calibrator.intervalWidthMs();

        // Hit a POP 20 ms faster than the primary POP.
        boolean discontinuity = calibrator.record(
            41_500L, 41_520L, ((41_510L + trueOffset + 20L) / 1_000L) * 1_000L);
        Assertions.assertFalse(discontinuity);
        Assertions.assertTrue(calibrator.intervalWidthMs() <= widthBefore);
    }

    @Test
    void detectsSleepResumeDiscontinuityAndRecalibratesImmediately() {
        var calibrator = new ServerClockCalibrator();
        long offsetBeforeSleep = 1_700_000_000_000L;
        calibrator.record(1_000L, 1_020L, offsetBeforeSleep + 1_000L);
        calibrator.record(21_500L, 21_520L, offsetBeforeSleep + 21_000L);

        // Laptop slept 5 minutes while monotonic clock paused; server epoch jumped +300_000 ms.
        long offsetAfterSleep = offsetBeforeSleep + 300_000L;
        boolean discontinuity = calibrator.record(22_000L, 22_030L, offsetAfterSleep + 22_000L);
        Assertions.assertTrue(discontinuity);
        Assertions.assertTrue(Math.abs(calibrator.estimatedOffsetMs() - offsetAfterSleep) <= 600L);
    }

    @Test
    void ignoresSlowConsistentSamplesSoTightBoundsAreRetained() {
        var calibrator = new ServerClockCalibrator();
        long trueOffset = 1_700_000_000_500L;
        calibrator.record(1_000L, 1_010L, ((1_005L + trueOffset) / 1_000L) * 1_000L);
        calibrator.record(21_495L, 21_505L, ((21_500L + trueOffset) / 1_000L) * 1_000L);
        long tightWidth = calibrator.intervalWidthMs();

        // 12-second stalled request that is still consistent should not widen or displace bounds.
        for (int i = 0; i < 15; i++) {
            long sent = 40_000L + i * 20_000L;
            long headers = sent + 12_000L;
            long date = ((sent + 6_000L + trueOffset) / 1_000L) * 1_000L;
            Assertions.assertFalse(calibrator.record(sent, headers, date));
        }
        Assertions.assertEquals(tightWidth, calibrator.intervalWidthMs());
    }
}
