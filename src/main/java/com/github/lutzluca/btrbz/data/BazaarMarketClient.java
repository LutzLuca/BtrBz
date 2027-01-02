package com.github.lutzluca.btrbz.data;

import com.github.lutzluca.btrbz.data.BazaarMarketParser.ParsedMarketReply;
import com.github.lutzluca.btrbz.data.BoundedHttpClient.BodyPolicy;
import com.github.lutzluca.btrbz.data.BoundedHttpClient.RequestHandle;
import java.net.URI;
import java.net.http.HttpRequest;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;

/**
 * Single-flight streaming HTTP transport for periodic Hypixel Bazaar polling.
 * Runs blocking stream parsing on a dedicated worker thread while sharing the underlying
 * BoundedHttpClient and enforcing one absolute deadline per poll.
 */
final class BazaarMarketClient implements BazaarPoller.MarketFetcher {

    static final URI DEFAULT_URI = URI.create("https://api.hypixel.net/v2/skyblock/bazaar");
    static final long MAX_BODY_BYTES = 32L * 1024 * 1024;
    static final Duration DEFAULT_HEADER_TIMEOUT = Duration.ofSeconds(15);
    static final Duration DEFAULT_TOTAL_TIMEOUT = Duration.ofSeconds(25);
    private static final String USER_AGENT = "BtrBz bazaar poller";

    private final BoundedHttpClient httpClient;
    private final boolean ownsHttpClient;
    private final URI uri;
    private final Duration headerTimeout;
    private final BodyPolicy bodyPolicy;
    private final ThreadPoolExecutor worker;
    private final Runnable onSlotReleased;
    private final AtomicReference<@Nullable ActiveFlight> activeFlight = new AtomicReference<>();
    private final AtomicBoolean closed = new AtomicBoolean();

    BazaarMarketClient(BoundedHttpClient httpClient) {
        this(httpClient, false, DEFAULT_URI, DEFAULT_HEADER_TIMEOUT, DEFAULT_TOTAL_TIMEOUT, MAX_BODY_BYTES, () -> {});
    }

    BazaarMarketClient() {
        this(
            new BoundedHttpClient(),
            true,
            DEFAULT_URI,
            DEFAULT_HEADER_TIMEOUT,
            DEFAULT_TOTAL_TIMEOUT,
            MAX_BODY_BYTES,
            () -> {});
    }

    BazaarMarketClient(
        BoundedHttpClient httpClient,
        boolean ownsHttpClient,
        URI uri,
        Duration headerTimeout,
        Duration totalTimeout,
        long maxBodyBytes,
        Runnable onSlotReleased
    ) {
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient");
        this.ownsHttpClient = ownsHttpClient;
        this.uri = Objects.requireNonNull(uri, "uri");
        this.headerTimeout = Objects.requireNonNull(headerTimeout, "headerTimeout");
        this.bodyPolicy = BodyPolicy.totalTimeout(maxBodyBytes, Objects.requireNonNull(totalTimeout, "totalTimeout"),
            true);
        this.onSlotReleased = Objects.requireNonNull(onSlotReleased, "onSlotReleased");
        this.worker = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(1), task -> {
            var thread = new Thread(task, "bazaar-http");
            thread.setDaemon(true);
            return thread;
        });
    }

    @Override
    public CompletableFuture<ParsedMarketReply> fetch() {
        var flight = new ActiveFlight();
        if (this.closed.get() || !this.activeFlight.compareAndSet(null, flight)) {
            throw new RejectedExecutionException("Bazaar HTTP transport is closed or busy");
        }
        try {
            if (this.closed.get()) {
                throw new RejectedExecutionException("Bazaar HTTP transport is closed");
            }
            this.worker.execute(new RequestTask(flight));
        } catch (RuntimeException err) {
            flight.handle.cancel();
            if (this.activeFlight.compareAndSet(flight, null)) {
                this.onSlotReleased.run();
            }
            throw err;
        }
        return flight.result;
    }

    private void performRequest(ActiveFlight flight) {
        try {
            if (this.closed.get()) {
                flight.result.completeExceptionally(new RejectedExecutionException("Bazaar HTTP transport is closed"));
                return;
            }
            HttpRequest request = HttpRequest.newBuilder(this.uri)
                .timeout(this.headerTimeout)
                .header("Accept", "application/json")
                .header("Accept-Encoding", "gzip")
                .header("User-Agent", USER_AGENT)
                .GET()
                .build();
            ParsedMarketReply reply = this.httpClient.getJson(
                request, this.bodyPolicy, flight.handle, BazaarMarketParser::parseReply);
            flight.result.complete(reply);
        } catch (Throwable err) {
            flight.result.completeExceptionally(err);
        } finally {
            if (this.activeFlight.compareAndSet(flight, null)) {
                this.onSlotReleased.run();
            }
        }
    }

    @Override
    public void abortCurrentRequest() {
        var current = this.activeFlight.get();
        if (current != null) {
            current.handle.cancel();
        }
    }

    boolean hasActiveRequest() {
        return this.activeFlight.get() != null;
    }

    @Override
    public void close() {
        if (!this.closed.compareAndSet(false, true)) {
            return;
        }
        this.abortCurrentRequest();
        try {
            for (var dropped : this.worker.shutdownNow()) {
                if (dropped instanceof RequestTask task) {
                    task.cancelOnShutdown();
                }
            }
        } finally {
            if (this.ownsHttpClient) {
                this.httpClient.close();
            }
        }
    }

    private static final class ActiveFlight {
        final RequestHandle handle = new RequestHandle();
        final CompletableFuture<ParsedMarketReply> result = new CompletableFuture<>();
    }

    private final class RequestTask implements Runnable {
        private final ActiveFlight flight;

        private RequestTask(ActiveFlight flight) {
            this.flight = flight;
        }

        @Override
        public void run() {
            BazaarMarketClient.this.performRequest(this.flight);
        }

        private void cancelOnShutdown() {
            this.flight.handle.cancel();
            this.flight.result.completeExceptionally(
                new RejectedExecutionException("Bazaar HTTP transport is closed"));
            if (BazaarMarketClient.this.activeFlight.compareAndSet(this.flight, null)) {
                BazaarMarketClient.this.onSlotReleased.run();
            }
        }
    }
}
