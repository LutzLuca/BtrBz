package com.github.lutzluca.btrbz;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.Delayed;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assertions;

/** Deterministic manual scheduler for unit tests (zero wall-clock sleeps). */
public final class ManualScheduledExecutor implements ScheduledExecutorService {
    private final BlockingQueue<ManualTask> pending = new LinkedBlockingQueue<>();
    private final List<ManualTask> recorded = new ArrayList<>();
    private volatile boolean shutdown;

    public List<ManualTask> recordedTasks() {
        synchronized (this.recorded) {
            return List.copyOf(this.recorded);
        }
    }

    public ManualTask awaitNext(long timeout, TimeUnit unit) throws InterruptedException {
        var task = this.pending.poll(timeout, unit);
        Assertions.assertNotNull(task, "Expected a scheduled task");
        return task;
    }

    public void fireNext(long timeout, TimeUnit unit) throws InterruptedException {
        var task = this.awaitNext(timeout, unit);
        if (!task.isCancelled()) {
            task.run();
        }
    }

    @Override
    public ScheduledFuture<?> schedule(Runnable command, long delay, TimeUnit unit) {
        var task = new ManualTask(command, this.pending);
        synchronized (this.recorded) {
            this.recorded.add(task);
        }
        this.pending.add(task);
        return task;
    }

    @Override
    public <V> ScheduledFuture<V> schedule(Callable<V> callable, long delay, TimeUnit unit) {
        throw new UnsupportedOperationException();
    }

    @Override
    public ScheduledFuture<?> scheduleAtFixedRate(Runnable command, long initialDelay, long period, TimeUnit unit) {
        throw new UnsupportedOperationException();
    }

    @Override
    public ScheduledFuture<?> scheduleWithFixedDelay(
        Runnable command,
        long initialDelay,
        long delay,
        TimeUnit unit
    ) {
        throw new UnsupportedOperationException();
    }

    @Override
    public void shutdown() {
        this.shutdown = true;
    }

    @Override
    public List<Runnable> shutdownNow() {
        this.shutdown = true;
        var drained = new ArrayList<ManualTask>();
        this.pending.drainTo(drained);
        var remaining = new ArrayList<Runnable>(drained.size());
        for (var task : drained) {
            task.cancel(true);
            remaining.add(task.command);
        }
        return remaining;
    }

    @Override
    public boolean isShutdown() {
        return this.shutdown;
    }

    @Override
    public boolean isTerminated() {
        return this.shutdown;
    }

    @Override
    public boolean awaitTermination(long timeout, TimeUnit unit) {
        return true;
    }

    @Override
    public <T> Future<T> submit(Callable<T> task) {
        throw new UnsupportedOperationException();
    }

    @Override
    public <T> Future<T> submit(Runnable task, T result) {
        throw new UnsupportedOperationException();
    }

    @Override
    public Future<?> submit(Runnable task) {
        throw new UnsupportedOperationException();
    }

    @Override
    public <T> List<Future<T>> invokeAll(Collection<? extends Callable<T>> tasks) {
        throw new UnsupportedOperationException();
    }

    @Override
    public <T> List<Future<T>> invokeAll(Collection<? extends Callable<T>> tasks, long timeout, TimeUnit unit) {
        throw new UnsupportedOperationException();
    }

    @Override
    public <T> T invokeAny(Collection<? extends Callable<T>> tasks) {
        throw new UnsupportedOperationException();
    }

    @Override
    public <T> T invokeAny(Collection<? extends Callable<T>> tasks, long timeout, TimeUnit unit) {
        throw new UnsupportedOperationException();
    }

    @Override
    public void execute(Runnable command) {
        var _ = this.schedule(command, 0, TimeUnit.NANOSECONDS);
    }

    public static final class ManualTask implements ScheduledFuture<Object> {
        private final Runnable command;
        private final BlockingQueue<ManualTask> queue;
        private volatile boolean cancelled;
        private volatile boolean done;

        private ManualTask(Runnable command, BlockingQueue<ManualTask> queue) {
            this.command = command;
            this.queue = queue;
        }

        public void run() {
            this.done = true;
            this.command.run();
        }

        @Override
        public long getDelay(TimeUnit unit) {
            return 0;
        }

        @Override
        public int compareTo(Delayed other) {
            return 0;
        }

        @Override
        public boolean cancel(boolean mayInterruptIfRunning) {
            this.cancelled = true;
            this.queue.remove(this);
            return true;
        }

        @Override
        public boolean isCancelled() {
            return this.cancelled;
        }

        @Override
        public boolean isDone() {
            return this.cancelled || this.done;
        }

        @Override
        public Object get() {
            return null;
        }

        @Override
        public Object get(long timeout, TimeUnit unit) {
            return null;
        }
    }
}
