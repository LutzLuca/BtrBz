package com.github.lutzluca.btrbz.core.iteminfo;

import com.github.lutzluca.btrbz.data.coflnet.HistoryQuery;
import com.github.lutzluca.btrbz.data.coflnet.HistorySource;
import java.time.Duration;
import java.time.Instant;

/** Preset history windows supported by Item Info v1. */
public enum HistoryRange {
    Hour("1H", Duration.ofHours(1), HistorySource.Hour),
    Day("1D", Duration.ofDays(1), HistorySource.Day),
    Week("1W", Duration.ofDays(7), HistorySource.Week),
    Month("1M", Duration.ofDays(30), HistorySource.Range);

    private final String label;
    private final Duration duration;
    private final HistorySource source;

    HistoryRange(String label, Duration duration, HistorySource source) {
        this.label = label;
        this.duration = duration;
        this.source = source;
    }

    public String label() {
        return this.label;
    }

    public Duration duration() {
        return this.duration;
    }

    public HistorySource source() {
        return this.source;
    }

    public HistoryQuery query(Instant end) {
        return new HistoryQuery(end.minus(this.duration), end, this.source);
    }
}
