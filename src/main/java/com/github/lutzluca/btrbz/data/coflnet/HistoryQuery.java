package com.github.lutzluca.btrbz.data.coflnet;

import java.time.Instant;
import java.util.Objects;

/** Requested UTC history window and preferred Coflnet route. */
public record HistoryQuery(Instant start, Instant end, HistorySource source) {
    public HistoryQuery(Instant start, Instant end) {
        this(start, end, HistorySource.Range);
    }

    public HistoryQuery {
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(end, "end");
        Objects.requireNonNull(source, "source");
        if (!start.isBefore(end)) {
            throw new IllegalArgumentException("History start must precede end");
        }
    }
}
