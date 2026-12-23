package com.github.lutzluca.btrbz.core.iteminfo.charts;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/** Pure axis scaling, nice enclosing tick calculation, and DST-safe calendar-aligned time ticks. */
public final class ChartScale {
    private static final double[] NICE_MULTIPLIERS = {1.0, 2.0, 2.5, 5.0, 10.0};
    private static final DateTimeFormatter TIME_HM = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH);
    private static final DateTimeFormatter TIME_HM_OFFSET = DateTimeFormatter.ofPattern(
        "HH:mm XXX", Locale.ENGLISH);
    private static final DateTimeFormatter DATE_MD = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH);
    private static final DateTimeFormatter DETAIL_TIME = DateTimeFormatter.ofPattern(
        "MMM d, HH:mm", Locale.ENGLISH);
    private static final DateTimeFormatter DETAIL_TIME_OFFSET = DateTimeFormatter.ofPattern(
        "MMM d, HH:mm XXX", Locale.ENGLISH);

    private ChartScale() {}

    /**
     * Computes nice rounded Y-axis bounds and ticks that cleanly enclose {@code [dataMin, dataMax]}.
     */
    public static YAxis yAxis(double dataMin, double dataMax, int targetIntervals, boolean integerScale) {
        int intervals = Math.clamp(targetIntervals, 2, 8);
        if (!Double.isFinite(dataMin) || !Double.isFinite(dataMax) || dataMin > dataMax) {
            return new YAxis(0.0, 1.0, 1.0, List.of(
                new YTick(0.0, "0"),
                new YTick(1.0, "1")));
        }

        double low = dataMin;
        double high = dataMax;
        if (low == high) {
            double pad = integerScale
                ? Math.max(1.0, Math.ceil(Math.abs(low) * 0.05))
                : Math.max(0.1, Math.abs(low) * 0.02);
            low = Math.max(0.0, low - pad);
            high = high + pad;
        }

        double rawStep = (high - low) / intervals;
        double step = niceStep(rawStep, integerScale);
        double axisMin = Math.max(0.0, Math.floor(low / step) * step);
        double axisMax = Math.ceil(high / step) * step;
        if (axisMax <= axisMin) {
            axisMax = axisMin + step;
        }
        int count = (int) Math.round((axisMax - axisMin) / step);
        if (count > intervals + 2) {
            step = niceStep(rawStep * 1.35, integerScale);
            axisMin = Math.max(0.0, Math.floor(low / step) * step);
            axisMax = Math.ceil(high / step) * step;
            if (axisMax <= axisMin) {
                axisMax = axisMin + step;
            }
            count = (int) Math.round((axisMax - axisMin) / step);
        }

        var ticks = new ArrayList<YTick>(count + 1);
        for (int index = 0; index <= count; index++) {
            double value = index == count ? axisMax : axisMin + index * step;
            ticks.add(new YTick(value, formatAxisValue(value, step, axisMax)));
        }
        return new YAxis(axisMin, axisMax, step, List.copyOf(ticks));
    }

    /** Formats a compact Y-axis label with exact decimal precision derived from the scaled step. */
    public static String formatAxisValue(double value, double step, double axisMax) {
        if (Math.abs(value) < step * 1e-6) {
            return "0";
        }
        double reference = Math.max(Math.abs(axisMax), Math.abs(value));
        double divisor;
        String suffix;
        if (reference >= 1_000_000_000.0) {
            divisor = 1_000_000_000.0;
            suffix = "B";
        } else if (reference >= 1_000_000.0) {
            divisor = 1_000_000.0;
            suffix = "M";
        } else if (reference >= 1_000.0) {
            divisor = 1_000.0;
            suffix = "k";
        } else {
            divisor = 1.0;
            suffix = "";
        }

        int decimals = decimalsForScaledStep(step, divisor);
        if (decimals > 2 && divisor > 1.0) {
            divisor = 1.0;
            suffix = "";
            decimals = decimalsForScaledStep(step, 1.0);
        }

        BigDecimal scaled = BigDecimal.valueOf(value)
            .divide(BigDecimal.valueOf(divisor), decimals, RoundingMode.HALF_UP)
            .stripTrailingZeros();
        if (scaled.compareTo(BigDecimal.ZERO) == 0) {
            return "0";
        }
        return scaled.toPlainString() + suffix;
    }

    private static int decimalsForScaledStep(double step, double divisor) {
        if (!Double.isFinite(step) || step <= 0.0) {
            return 0;
        }
        BigDecimal scaled = BigDecimal.valueOf(step)
            .divide(BigDecimal.valueOf(divisor), 6, RoundingMode.HALF_UP)
            .stripTrailingZeros();
        return Math.clamp(scaled.scale(), 0, 4);
    }

    public static String formatCompactPrice(double value) {
        double abs = Math.abs(value);
        if (abs >= 1_000_000_000.0) {
            return trimTrailingZeros(String.format(Locale.ROOT, "%.2f", value / 1_000_000_000.0)) + "B";
        }
        if (abs >= 1_000_000.0) {
            return trimTrailingZeros(String.format(Locale.ROOT, "%.2f", value / 1_000_000.0)) + "M";
        }
        if (abs >= 10_000.0) {
            return trimTrailingZeros(String.format(Locale.ROOT, "%.1f", value / 1_000.0)) + "k";
        }
        return String.format(Locale.ROOT, "%,.1f", value);
    }

    public static String formatExactPrice(@Nullable Double value) {
        return value == null || !Double.isFinite(value)
            ? "Unavailable"
            : String.format(Locale.ROOT, "%,.1f", value);
    }

    public static String formatExactCount(@Nullable Long value) {
        return value == null ? "Unavailable" : String.format(Locale.ROOT, "%,d", value);
    }

    public static String formatDetailTime(Instant instant, ZoneId zone) {
        ZonedDateTime zoned = instant.atZone(zone);
        boolean ambiguous = isAmbiguousLocalTime(zoned.toLocalDateTime(), zone);
        return (ambiguous ? DETAIL_TIME_OFFSET : DETAIL_TIME).format(zoned);
    }

    /** Computes DST-safe calendar/clock-aligned X-axis ticks within {@code [start, end]}. */
    public static List<TimeTick> timeTicks(Instant start, Instant end, int maxTicks, ZoneId zone) {
        if (!end.isAfter(start) || maxTicks <= 0) {
            return List.of();
        }
        Duration span = Duration.between(start, end);
        long spanMinutes = Math.max(1L, span.toMinutes());

        if (span.toHours() <= 36) {
            long[] minuteSteps = {10, 15, 30, 60, 120, 180, 240, 360, 480, 720};
            long stepMinutes = minuteSteps[minuteSteps.length - 1];
            for (long candidate : minuteSteps) {
                if (spanMinutes / candidate <= maxTicks) {
                    stepMinutes = candidate;
                    break;
                }
            }
            return hourlyTicks(start, end, stepMinutes, zone);
        }

        long spanDays = Math.max(1L, span.toDays());
        int[] daySteps = {1, 2, 3, 5, 7, 10, 14};
        int stepDays = daySteps[daySteps.length - 1];
        for (int candidate : daySteps) {
            if (spanDays / candidate <= maxTicks) {
                stepDays = candidate;
                break;
            }
        }
        return dailyTicks(start, end, stepDays, zone);
    }

    private static List<TimeTick> hourlyTicks(Instant start, Instant end, long stepMinutes, ZoneId zone) {
        boolean showDateAtMidnight = Duration.between(start, end).toHours() >= 18;
        LocalDate startDate = start.atZone(zone).toLocalDate();
        LocalDate endDate = end.atZone(zone).toLocalDate();
        var rules = zone.getRules();
        var ticks = new ArrayList<TimeTick>();

        for (LocalDate day = startDate; !day.isAfter(endDate); day = day.plusDays(1)) {
            for (long minute = 0; minute < 24 * 60; minute += stepMinutes) {
                LocalDateTime local = LocalDateTime.of(day, LocalTime.of((int) (minute / 60), (int) (minute % 60)));
                var validOffsets = rules.getValidOffsets(local);
                if (validOffsets.isEmpty()) {
                    // Spring-forward gap: this local clock time did not exist.
                    continue;
                }
                boolean ambiguous = validOffsets.size() > 1;
                for (var offset : validOffsets) {
                    Instant instant = local.toInstant(offset);
                    if (instant.isBefore(start) || instant.isAfter(end)) {
                        continue;
                    }
                    ZonedDateTime zoned = instant.atZone(zone);
                    String label;
                    if (minute == 0 && showDateAtMidnight && !ambiguous) {
                        label = DATE_MD.format(zoned);
                    } else if (ambiguous) {
                        label = TIME_HM_OFFSET.format(zoned);
                    } else {
                        label = TIME_HM.format(zoned);
                    }
                    ticks.add(new TimeTick(instant, label));
                }
            }
        }
        return List.copyOf(ticks);
    }

    private static List<TimeTick> dailyTicks(Instant start, Instant end, int stepDays, ZoneId zone) {
        ZonedDateTime cursor = start.atZone(zone).truncatedTo(ChronoUnit.DAYS);
        if (cursor.toInstant().isBefore(start)) {
            cursor = cursor.plusDays(1);
        }

        var ticks = new ArrayList<TimeTick>();
        while (!cursor.toInstant().isAfter(end)) {
            ticks.add(new TimeTick(cursor.toInstant(), DATE_MD.format(cursor)));
            cursor = cursor.plusDays(stepDays);
        }
        return List.copyOf(ticks);
    }

    private static boolean isAmbiguousLocalTime(LocalDateTime local, ZoneId zone) {
        return zone.getRules().getValidOffsets(local).size() > 1;
    }

    private static double niceStep(double rawStep, boolean integerScale) {
        if (!Double.isFinite(rawStep) || rawStep <= 0.0) {
            return integerScale ? 1.0 : 0.1;
        }
        double magnitude = Math.pow(10.0, Math.floor(Math.log10(rawStep)));
        double normalized = rawStep / magnitude;
        double chosen = 10.0;
        for (double multiplier : NICE_MULTIPLIERS) {
            if (normalized <= multiplier + 1e-9) {
                chosen = multiplier;
                break;
            }
        }
        double step = chosen * magnitude;
        if (integerScale) {
            return Math.max(1.0, Math.ceil(step));
        }
        return Math.max(0.1, step);
    }

    private static String trimTrailingZeros(String value) {
        int end = value.length();
        while (end > 0 && value.charAt(end - 1) == '0') {
            end--;
        }
        if (end > 0 && value.charAt(end - 1) == '.') {
            end--;
        }
        return value.substring(0, end);
    }

    public record YTick(double value, String label) {}

    public record YAxis(double min, double max, double step, List<YTick> ticks) {
        public double normalize(double value) {
            double span = this.max - this.min;
            if (span <= 0.0) {
                return 0.5;
            }
            return Math.clamp((value - this.min) / span, 0.0, 1.0);
        }
    }

    public record TimeTick(Instant time, String label) {}
}
