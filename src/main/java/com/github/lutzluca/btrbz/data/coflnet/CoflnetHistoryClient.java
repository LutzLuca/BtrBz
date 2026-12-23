package com.github.lutzluca.btrbz.data.coflnet;

import com.github.lutzluca.btrbz.data.coflnet.CoflnetRequestScheduler.CachedValue;
import com.github.lutzluca.btrbz.data.coflnet.CoflnetRequestScheduler.ResponseCache;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import org.jetbrains.annotations.Nullable;

/**
 * Plain-Java client for Coflnet public Bazaar history endpoints.
 *
 * <p>Delegates HTTP execution, pacing, deduplication, and retries to reusable Coflnet
 * infrastructure while owning Bazaar history routing, decoding, and bounded point caching.
 */
public final class CoflnetHistoryClient implements AutoCloseable {
    private static final URI DEFAULT_BASE = URI.create("https://sky.coflnet.com/api/");
    private static final String USER_AGENT = "BtrBz";
    private static final int BODY_LIMIT = 4 * 1024 * 1024;
    private static final int MAX_QUEUE_SIZE = 32;
    private static final int MAX_CACHE_ENTRIES = 64;
    private static final int MAX_CACHED_POINTS = 50_000;
    private static final int MAX_ATTEMPTS = 3;
    private static final long DEFAULT_TTL_SECONDS = 60;
    private static final long MAX_TTL_SECONDS = 86_400;
    private static final Duration MAX_COOLDOWN = Duration.ofHours(1);
    private static final Duration DEFAULT_MAX_RETRY_WAIT = Duration.ofSeconds(30);
    private static final Duration DEFAULT_ATTEMPT_DEADLINE = Duration.ofSeconds(25);
    private static final long DEFAULT_MIN_INTERVAL_NANOS = TimeUnit.MILLISECONDS.toNanos(650);
    private static final long DEFAULT_RETRY_BASE_NANOS = TimeUnit.SECONDS.toNanos(2);

    private final URI base;
    private final Clock clock;
    private final CoflnetRequestScheduler scheduler;
    private final WeightedHistoryCache cache;

    public CoflnetHistoryClient() {
        this(DEFAULT_BASE, Clock.systemUTC());
    }

    public CoflnetHistoryClient(URI base, Clock clock) {
        this(base, clock, DEFAULT_MIN_INTERVAL_NANOS, DEFAULT_RETRY_BASE_NANOS,
            DEFAULT_ATTEMPT_DEADLINE, DEFAULT_MAX_RETRY_WAIT, System::nanoTime, null,
            MAX_CACHE_ENTRIES, MAX_CACHED_POINTS);
    }

    CoflnetHistoryClient(
        URI base,
        Clock clock,
        long minIntervalNanos,
        long retryBaseNanos,
        Duration attemptDeadline,
        Duration maxRetryWait
    ) {
        this(base, clock, minIntervalNanos, retryBaseNanos, attemptDeadline, maxRetryWait,
            System::nanoTime, null, MAX_CACHE_ENTRIES, MAX_CACHED_POINTS);
    }

    CoflnetHistoryClient(
        URI base,
        Clock clock,
        long minIntervalNanos,
        long retryBaseNanos,
        Duration attemptDeadline,
        Duration maxRetryWait,
        LongSupplier nanoClock,
        @Nullable ScheduledExecutorService customDeadlines,
        int maxCacheEntries,
        int maxCachedPoints
    ) {
        Objects.requireNonNull(base, "base");
        String scheme = base.getScheme();
        if ((!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))
            || base.getHost() == null
            || base.getQuery() != null
            || base.getFragment() != null) {
            throw new IllegalArgumentException("Expected an HTTP API base URI");
        }
        String text = base.toString();
        this.base = URI.create(text.endsWith("/") ? text : text + "/");
        this.clock = Objects.requireNonNull(clock, "clock");
        var transport = new CoflnetTransport(clock, USER_AGENT, BODY_LIMIT, attemptDeadline, customDeadlines);
        this.scheduler = new CoflnetRequestScheduler(
            transport,
            clock,
            nanoClock,
            MAX_QUEUE_SIZE,
            MAX_ATTEMPTS,
            DEFAULT_TTL_SECONDS,
            MAX_TTL_SECONDS,
            MAX_COOLDOWN,
            maxRetryWait,
            minIntervalNanos,
            retryBaseNanos);
        this.cache = new WeightedHistoryCache(maxCacheEntries, maxCachedPoints);
        this.scheduler.registerCacheClear(this.cache::clear);
    }

    public CoflnetRequest<HistoryResponse> history(String productId, HistoryQuery query, boolean refresh) {
        if (!HistoryDecoder.isValidProductId(productId)) {
            throw new IllegalArgumentException("Invalid product ID");
        }
        Objects.requireNonNull(query, "query");

        HistorySource source = query.source();
        Instant now = this.clock.instant();
        if (source != HistorySource.Range
            && (!Duration.between(query.start(), query.end()).equals(source.duration())
                || query.end().isBefore(now.minusSeconds(60))
                || query.end().isAfter(now))) {
            source = HistorySource.Range;
        }

        String suffix = source == HistorySource.Range
            ? "?start=" + encode(query.start().toString()) + "&end=" + encode(query.end().toString())
            : "/" + source.routeSegment();
        URI uri = this.base.resolve("bazaar/" + encode(productId) + "/history" + suffix);
        HistorySource resolvedSource = source;
        return this.scheduler.enqueue(
            uri,
            HistoryResponse.class,
            refresh,
            (raw, requestUri) -> HistoryDecoder.decode(raw, resolvedSource, requestUri),
            this.cache);
    }

    @Override
    public void close() {
        this.scheduler.close();
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    /** Bounded LRU history cache guarded by the scheduler's monitor. */
    private static final class WeightedHistoryCache implements ResponseCache<HistoryResponse> {
        private final int maxEntries;
        private final int maxPoints;
        private final Map<URI, CacheEntry> entries = new LinkedHashMap<>(16, 0.75f, true);
        private int cachedPoints;

        private WeightedHistoryCache(int maxEntries, int maxPoints) {
            this.maxEntries = maxEntries;
            this.maxPoints = maxPoints;
        }

        @Override
        public @Nullable CachedValue<HistoryResponse> get(URI uri) {
            CacheEntry entry = this.entries.get(uri);
            return entry == null ? null : new CachedValue<>(entry.value(), entry.expires());
        }

        @Override
        public void put(URI uri, HistoryResponse value, Instant expires) {
            int points = value.points().size();
            if (points > this.maxPoints) {
                this.evict(uri);
                return;
            }
            CacheEntry previous = this.entries.put(uri, new CacheEntry(value, expires, points));
            this.cachedPoints += points - (previous == null ? 0 : previous.pointCount());
            while (this.entries.size() > this.maxEntries || this.cachedPoints > this.maxPoints) {
                URI oldest = this.entries.keySet().iterator().next();
                this.evict(oldest);
            }
        }

        @Override
        public void evict(URI uri) {
            CacheEntry removed = this.entries.remove(uri);
            if (removed != null) {
                this.cachedPoints -= removed.pointCount();
            }
        }

        private void clear() {
            this.entries.clear();
            this.cachedPoints = 0;
        }

        private record CacheEntry(HistoryResponse value, Instant expires, int pointCount) {}
    }
}
