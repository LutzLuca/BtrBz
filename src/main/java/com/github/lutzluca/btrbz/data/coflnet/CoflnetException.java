package com.github.lutzluca.btrbz.data.coflnet;

import java.net.URI;
import org.jspecify.annotations.Nullable;

/** Typed failure reported by {@link CoflnetHistoryClient}. */
public final class CoflnetException extends RuntimeException {
    private final Kind kind;
    private final URI uri;
    private final int statusCode;

    public CoflnetException(Kind kind, URI uri, int statusCode, String message, @Nullable Throwable cause) {
        super(message, cause);
        this.kind = kind;
        this.uri = uri;
        this.statusCode = statusCode;
    }

    public Kind kind() {
        return this.kind;
    }

    public URI uri() {
        return this.uri;
    }

    public int statusCode() {
        return this.statusCode;
    }

    public enum Kind {
        HTTP,
        TRANSPORT,
        TIMEOUT,
        PARSING,
        BODY_LIMIT,
        QUEUE_FULL,
        CLOSED
    }
}
