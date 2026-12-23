package com.github.lutzluca.btrbz.core.widgets.manager;

import java.util.Objects;
import lombok.Getter;
import lombok.experimental.Accessors;

/** Owns the manager's single commit boundary independently from the screen lifecycle API. */
final class WidgetManagerEditSession implements AutoCloseable {
    private final Runnable save;
    private boolean dirty;
    @Getter
    @Accessors(fluent = true)
    private boolean closed;

    WidgetManagerEditSession(Runnable save) {
        this.save = Objects.requireNonNull(save, "save");
    }

    boolean dirty() {
        return this.dirty;
    }

    void markDirty() {
        if (this.closed) {
            throw new IllegalStateException("Widget manager edit session is closed");
        }

        this.dirty = true;
    }

    void restoreDirty(boolean wasDirty) {
        if (this.closed) {
            throw new IllegalStateException("Widget manager edit session is closed");
        }

        this.dirty = wasDirty;
    }

    @Override
    public void close() {
        if (this.closed) {
            return;
        }

        this.closed = true;

        if (this.dirty) {
            this.save.run();
        }
    }
}
