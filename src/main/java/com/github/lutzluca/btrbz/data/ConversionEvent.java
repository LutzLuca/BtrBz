package com.github.lutzluca.btrbz.data;

import org.jetbrains.annotations.NotNull;

public record ConversionEvent(
    @NotNull Kind kind,
    boolean manual,
    boolean changed,
    @NotNull String message
) {
    public ConversionEvent(@NotNull Kind kind, boolean manual, @NotNull String message) {
        this(kind, manual, false, message);
    }

    public enum Kind {
        LoadFailure,
        RefreshAlreadyRunning,
        RefreshSuccess,
        PersistFailure,
        RefreshFailure
    }
}
