package com.github.lutzluca.btrbz.data;

import com.github.lutzluca.btrbz.data.BazaarMarketParser.ParsedMarketReply;
import com.github.lutzluca.btrbz.data.BoundedHttpClient.BodyPolicy;
import com.github.lutzluca.btrbz.data.BoundedHttpClient.HttpStatusException;
import com.github.lutzluca.btrbz.data.BoundedHttpClient.RequestHandle;
import java.net.URI;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;
import org.jspecify.annotations.Nullable;

/**
 * Single-flight streaming HTTP transport for periodic Hypixel Bazaar polling.
 * Supports conditional GET via {@code If-Modified-Since} and captures monotonic header timing
 * before streaming and parsing {@code 200 OK} bodies.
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
    private final LongSupplier monotonicClock;
    private final ThreadPoolExecutor worker;
    private final Runnable onSlotReleased;
    private final AtomicReference<@Nullable ActiveFlight> activeFlight = new AtomicReference<>();
    private final AtomicBoolean closed = new AtomicBoolean();

    record ResponseMetadata(
        @Nullable String lastModified,
        @Nullable Long lastModifiedEpochMs,
        @Nullable Long serverDateEpochMs,
        @Nullable Long ageSeconds,
        long sentAtMonoMs,
        long headersAtMonoMs
    ) {
        static ResponseMetadata empty(long sentAtMonoMs, long headersAtMonoMs) {
            return new ResponseMetadata(null, null, null, null, sentAtMonoMs, headersAtMonoMs);
        }
    }

    sealed interface FetchResult {
        ResponseMetadata metadata();

        record Modified(ParsedMarketReply reply, ResponseMetadata metadata) implements FetchResult {
            public Modified {
                Objects.requireNonNull(reply, "reply");
                Objects.requireNonNull(metadata, "metadata");
            }
        }

        record NotModified(ResponseMetadata metadata) implements FetchResult {
            public NotModified {
                Objects.requireNonNull(metadata, "metadata");
            }
        }
    }

    BazaarMarketClient(BoundedHttpClient httpClient) {
        this(httpClient, BazaarPoller::monotonicMillis);
    }

    BazaarMarketClient(BoundedHttpClient httpClient, LongSupplier monotonicClock) {
        this(
            httpClient,
            false,
            DEFAULT_URI,
            DEFAULT_HEADER_TIMEOUT,
            DEFAULT_TOTAL_TIMEOUT,
            MAX_BODY_BYTES,
            monotonicClock,
            () -> {});
    }

    BazaarMarketClient() {
        this(BazaarPoller::monotonicMillis);
    }

    BazaarMarketClient(LongSupplier monotonicClock) {
        this(
            new BoundedHttpClient(),
            true,
            DEFAULT_URI,
            DEFAULT_HEADER_TIMEOUT,
            DEFAULT_TOTAL_TIMEOUT,
            MAX_BODY_BYTES,
            monotonicClock,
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
        this(
            httpClient,
            ownsHttpClient,
            uri,
            headerTimeout,
            totalTimeout,
            maxBodyBytes,
            BazaarPoller::monotonicMillis,
            onSlotReleased);
    }

    BazaarMarketClient(
        BoundedHttpClient httpClient,
        boolean ownsHttpClient,
        URI uri,
        Duration headerTimeout,
        Duration totalTimeout,
        long maxBodyBytes,
        LongSupplier monotonicClock,
        Runnable onSlotReleased
    ) {
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient");
        this.ownsHttpClient = ownsHttpClient;
        this.uri = Objects.requireNonNull(uri, "uri");
        this.headerTimeout = Objects.requireNonNull(headerTimeout, "headerTimeout");
        this.bodyPolicy = BodyPolicy.totalTimeout(maxBodyBytes, Objects.requireNonNull(totalTimeout, "totalTimeout"),
            true);
        this.monotonicClock = Objects.requireNonNull(monotonicClock, "monotonicClock");
        this.onSlotReleased = Objects.requireNonNull(onSlotReleased, "onSlotReleased");
        this.worker = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(1), task -> {
            var thread = new Thread(task, "bazaar-http");
            thread.setDaemon(true);
            return thread;
        });
    }

    @Override
    public CompletableFuture<FetchResult> fetch(@Nullable String ifModifiedSince) {
        var flight = new ActiveFlight(ifModifiedSince);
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
            HttpRequest.Builder requestBuilder = HttpRequest.newBuilder(this.uri)
                .timeout(this.headerTimeout)
                .header("Accept", "application/json")
                .header("Accept-Encoding", "gzip")
                .header("User-Agent", USER_AGENT)
                .GET();
            if (flight.ifModifiedSince != null && !flight.ifModifiedSince.isBlank()) {
                requestBuilder.header("If-Modified-Since", flight.ifModifiedSince);
            }
            HttpRequest request = requestBuilder.build();
            long sentAtMonoMs = this.monotonicClock.getAsLong();
            FetchResult result = this.httpClient.execute(request, this.bodyPolicy, flight.handle, response -> {
                long headersAtMonoMs = this.monotonicClock.getAsLong();
                int status = response.statusCode();
                if (status == 304) {
                    return new FetchResult.NotModified(
                        extractMetadata(response.headers(), sentAtMonoMs, headersAtMonoMs));
                }
                if (status != 200) {
                    throw new HttpStatusException(status, response.uri());
                }
                ResponseMetadata metadata = extractMetadata(response.headers(), sentAtMonoMs, headersAtMonoMs);
                ParsedMarketReply reply = response.readJson(BazaarMarketParser::parseReply);
                return new FetchResult.Modified(reply, metadata);
            });
            flight.result.complete(result);
        } catch (Throwable err) {
            flight.result.completeExceptionally(err);
        } finally {
            if (this.activeFlight.compareAndSet(flight, null)) {
                this.onSlotReleased.run();
            }
        }
    }

    static ResponseMetadata extractMetadata(HttpHeaders headers, long sentAtMonoMs, long headersAtMonoMs) {
        String rawLastModified = headers.firstValue("Last-Modified").map(String::trim).orElse(null);
        Long lastModifiedEpochMs = parseHttpDateEpochMs(rawLastModified);
        String validLastModified = lastModifiedEpochMs != null ? rawLastModified : null;

        Long serverDateEpochMs = headers.firstValue("Date")
            .map(BazaarMarketClient::parseHttpDateEpochMs)
            .orElse(null);
        Long ageSeconds = headers.firstValue("Age")
            .map(BazaarMarketClient::parseNonNegativeLong)
            .orElse(null);
        return new ResponseMetadata(
            validLastModified,
            lastModifiedEpochMs,
            serverDateEpochMs,
            ageSeconds,
            sentAtMonoMs,
            headersAtMonoMs);
    }

    static @Nullable Long parseHttpDateEpochMs(@Nullable String rawValue) {
        if (rawValue == null || rawValue.isBlank()) {
            return null;
        }
        try {
            long epochMs = ZonedDateTime.parse(rawValue.trim(), DateTimeFormatter.RFC_1123_DATE_TIME)
                .toInstant()
                .toEpochMilli();
            return epochMs > 0L ? epochMs : null;
        } catch (DateTimeParseException _) {
            return null;
        }
    }

    private static @Nullable Long parseNonNegativeLong(@Nullable String rawValue) {
        if (rawValue == null || rawValue.isBlank()) {
            return null;
        }
        try {
            long parsed = Long.parseLong(rawValue.trim());
            return parsed >= 0L ? parsed : null;
        } catch (NumberFormatException _) {
            return null;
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
        final @Nullable String ifModifiedSince;
        final RequestHandle handle = new RequestHandle();
        final CompletableFuture<FetchResult> result = new CompletableFuture<>();

        private ActiveFlight(@Nullable String ifModifiedSince) {
            this.ifModifiedSince = ifModifiedSince;
        }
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
