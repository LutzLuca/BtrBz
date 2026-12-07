package com.github.lutzluca.btrbz.data.coflnet;

import java.time.Duration;
import org.jetbrains.annotations.Nullable;

/** Coflnet history endpoint and its documented sampling cadence. */
public enum HistorySource {
    Range(null, null, null),
    Hour(Duration.ofHours(1), Duration.ofSeconds(20), "hour"),
    Day(Duration.ofDays(1), Duration.ofMinutes(5), "day"),
    Week(Duration.ofDays(7), Duration.ofHours(2), "week");

    private final @Nullable Duration duration;
    private final @Nullable Duration cadence;
    private final @Nullable String routeSegment;

    HistorySource(@Nullable Duration duration, @Nullable Duration cadence, @Nullable String routeSegment) {
        this.duration = duration;
        this.cadence = cadence;
        this.routeSegment = routeSegment;
    }

    public @Nullable Duration duration() {
        return this.duration;
    }

    public @Nullable Duration cadence() {
        return this.cadence;
    }

    @Nullable
    String routeSegment() {
        return this.routeSegment;
    }
}
