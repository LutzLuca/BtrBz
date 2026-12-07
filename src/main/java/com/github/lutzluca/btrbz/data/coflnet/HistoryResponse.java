package com.github.lutzluca.btrbz.data.coflnet;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.Nullable;

/** Parsed Coflnet history samples ordered chronologically by timestamp. */
public record HistoryResponse(
    List<HistoryPoint> points,
    Instant checkedAt,
    @Nullable Instant coverageStart,
    @Nullable Instant coverageEnd,
    HistorySource source
) {
    public HistoryResponse {
        points = List.copyOf(points);
        Objects.requireNonNull(checkedAt, "checkedAt");
        Objects.requireNonNull(source, "source");
    }
}
