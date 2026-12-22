package com.github.lutzluca.btrbz.core.widgets.cache;

import com.github.lutzluca.btrbz.cache.CacheToken;

import com.github.lutzluca.btrbz.utils.ClientTickDispatcher;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import lombok.Getter;
import lombok.experimental.Accessors;
import lombok.extern.slf4j.Slf4j;

/** Initialized, periodically polled purse owner with explicit unavailable state. */
@Slf4j
public final class PurseTracker implements AutoCloseable {
    private static final int POLL_TICKS = 5;

    private final Supplier<Optional<Double>> valueSupplier;
    private final BooleanSupplier shouldPoll;
    @Getter
    @Accessors(fluent = true)
    private final CacheToken changes = CacheToken.named("external.purse");

    @Getter
    @Accessors(fluent = true)
    private Optional<Double> value = Optional.empty();
    private boolean failureLogged;

    private ClientTickDispatcher.TaskHandle taskHandle;

    public PurseTracker(Supplier<Optional<Double>> valueSupplier) {
        this(valueSupplier, () -> true);
    }

    public PurseTracker(Supplier<Optional<Double>> valueSupplier, BooleanSupplier shouldPoll) {
        this.valueSupplier = Objects.requireNonNull(valueSupplier, "valueSupplier");
        this.shouldPoll = Objects.requireNonNull(shouldPoll, "shouldPoll");
        if (this.shouldPoll.getAsBoolean()) {
            this.readInitial();
        }
    }

    public void start() {
        if (this.taskHandle == null) {
            this.poll();
            this.taskHandle = ClientTickDispatcher.scheduleEvery(POLL_TICKS, _ -> this.poll());
        }
    }

    public boolean poll() {
        if (!this.shouldPoll.getAsBoolean()) {
            return false;
        }
        try {
            Optional<Double> next = valid(this.valueSupplier.get());
            this.failureLogged = false;

            if (next.equals(this.value)) {
                return false;
            }

            this.value = next;
            this.changes.invalidate("purse availability or value changed");

            return true;
        } catch (RuntimeException exception) {
            if (!this.failureLogged) {
                log.warn("Failed to poll purse; keeping the last value", exception);
            }

            this.failureLogged = true;

            return false;
        }
    }

    public boolean pollIfRunning() {
        if (this.taskHandle == null) {
            return false;
        }
        return this.poll();
    }

    @Override
    public void close() {
        if (this.taskHandle != null) {
            this.taskHandle.close();
        }

        this.taskHandle = null;
        if (this.value.isPresent()) {
            this.value = Optional.empty();
            this.changes.invalidate("purse tracker stopped");
        }
    }

    private void readInitial() {
        try {
            this.value = valid(this.valueSupplier.get());
        } catch (RuntimeException exception) {
            this.failureLogged = true;
            log.warn("Failed to initialize purse tracker; purse is unavailable", exception);
        }
    }

    private static Optional<Double> valid(Optional<Double> value) {
        if (value == null || value.isEmpty()) {
            return Optional.empty();
        }

        double amount = value.orElseThrow();

        return Double.isFinite(amount) && amount >= 0 ? Optional.of(amount) : Optional.empty();
    }
}
