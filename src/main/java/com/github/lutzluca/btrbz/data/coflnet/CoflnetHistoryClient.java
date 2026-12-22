package com.github.lutzluca.btrbz.data.coflnet;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandler;
import java.net.http.HttpResponse.BodySubscriber;
import java.net.http.HttpResponse.BodySubscribers;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Flow;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.GZIPInputStream;
import org.jetbrains.annotations.Nullable;

/**
 * Plain-Java client for Coflnet public Bazaar history endpoints.
 *
 * <p>Owns request pacing, in-flight deduplication, bounded TTL caching, retry backoff,
 * response size limits, and subscriber cancellation without depending on Minecraft classes.
 */
public final class CoflnetHistoryClient implements AutoCloseable {
    private static final URI DEFAULT_BASE = URI.create("https://sky.coflnet.com/api/");
    private static final String USER_AGENT = "BtrBz";
    private static final int BODY_LIMIT = 4 * 1024 * 1024;
    private static final int MAX_PARSED_ROWS = 100_000;
    private static final int MAX_QUEUE_SIZE = 32;
    private static final int MAX_CACHE_ENTRIES = 64;
    private static final int MAX_CACHED_POINTS = 50_000;
    private static final int MAX_ATTEMPTS = 3;
    private static final long DEFAULT_TTL_SECONDS = 60;
    private static final long MAX_TTL_SECONDS = 86_400;
    private static final Duration MAX_COOLDOWN = Duration.ofHours(1);
    private static final Duration DEFAULT_MAX_RETRY_WAIT = Duration.ofSeconds(30);
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration DEFAULT_ATTEMPT_DEADLINE = Duration.ofSeconds(25);
    private static final long DEFAULT_MIN_INTERVAL_NANOS = TimeUnit.MILLISECONDS.toNanos(650);
    private static final long DEFAULT_RETRY_BASE_NANOS = TimeUnit.SECONDS.toNanos(2);

    private static final DateTimeFormatter SLASH_OFFSET = DateTimeFormatter.ofPattern(
        "M/d/uuuu HH:mm:ss XXX", Locale.ROOT).withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter SLASH_LOCAL = DateTimeFormatter.ofPattern(
        "M/d/uuuu HH:mm:ss", Locale.ROOT).withResolverStyle(ResolverStyle.STRICT);

    private final URI base;
    private final Clock clock;
    private final long minIntervalNanos;
    private final long retryBaseNanos;
    private final Duration attemptDeadline;
    private final Duration maxRetryWait;
    private final ExecutorService httpExecutor;
    private final HttpClient http;
    private final ScheduledExecutorService worker;
    private final ScheduledThreadPoolExecutor deadlines;
    private final ExecutorService callbacks;

    private final Map<URI, Job> inFlight = new HashMap<>();
    private final ArrayDeque<Job> queue = new ArrayDeque<>();
    private final Map<URI, CacheEntry> cache = new LinkedHashMap<>(16, 0.75f, true);
    private boolean pumpScheduled;
    private @Nullable Job active;
    private boolean hasPacingDeadline;
    private long nextRequestNanos;
    private int cachedPoints;
    private boolean closed;

    public CoflnetHistoryClient() {
        this(DEFAULT_BASE, Clock.systemUTC());
    }

    public CoflnetHistoryClient(URI base, Clock clock) {
        this(base, clock, DEFAULT_MIN_INTERVAL_NANOS, DEFAULT_RETRY_BASE_NANOS,
            DEFAULT_ATTEMPT_DEADLINE, DEFAULT_MAX_RETRY_WAIT);
    }

    CoflnetHistoryClient(
        URI base,
        Clock clock,
        long minIntervalNanos,
        long retryBaseNanos,
        Duration attemptDeadline,
        Duration maxRetryWait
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
        this.minIntervalNanos = Math.max(0, minIntervalNanos);
        this.retryBaseNanos = Math.max(0, retryBaseNanos);
        this.attemptDeadline = Objects.requireNonNull(attemptDeadline, "attemptDeadline");
        this.maxRetryWait = Objects.requireNonNull(maxRetryWait, "maxRetryWait");
        this.httpExecutor = Executors.newFixedThreadPool(2, runnable -> daemonThread(runnable, "coflnet-http"));
        this.http = HttpClient.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT)
            .followRedirects(HttpClient.Redirect.NEVER)
            .executor(this.httpExecutor)
            .build();
        this.worker = Executors.newSingleThreadScheduledExecutor(
            runnable -> daemonThread(runnable, "coflnet-history"));
        this.deadlines = new ScheduledThreadPoolExecutor(1,
            runnable -> daemonThread(runnable, "coflnet-deadline"));
        this.deadlines.setRemoveOnCancelPolicy(true);
        this.callbacks = Executors.newCachedThreadPool(runnable -> daemonThread(runnable, "coflnet-callback"));
    }

    public CoflnetRequest<HistoryResponse> history(String productId, HistoryQuery query, boolean refresh) {
        if (!isValidProductId(productId)) {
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
        return this.enqueue(uri, source, refresh);
    }

    private CoflnetRequest<HistoryResponse> enqueue(URI uri, HistorySource source, boolean refresh) {
        synchronized (this) {
            if (this.closed) {
                var failed = new CoflnetRequest<HistoryResponse>(() -> {});
                failed.fail(error(CoflnetException.Kind.CLOSED, uri, 0, "Client is closed", null));
                return failed;
            }
            Job existing = this.inFlight.get(uri);
            if (existing != null) {
                return this.subscribeLocked(existing);
            }
            CacheEntry cached = this.cache.get(uri);
            if (cached != null) {
                if (!this.clock.instant().isBefore(cached.expires())) {
                    this.evictCacheEntryLocked(uri);
                } else if (!refresh) {
                    var hit = new CoflnetRequest<HistoryResponse>(() -> {});
                    hit.succeed(cached.value());
                    return hit;
                }
            }
            if (this.queue.size() >= MAX_QUEUE_SIZE) {
                var rejected = new CoflnetRequest<HistoryResponse>(() -> {});
                rejected.fail(error(CoflnetException.Kind.QUEUE_FULL, uri, 0, "Request queue is full", null));
                return rejected;
            }
            Job job = new Job(uri, source);
            this.inFlight.put(uri, job);
            this.queue.addLast(job);
            CoflnetRequest<HistoryResponse> request = this.subscribeLocked(job);
            this.schedulePumpLocked();
            return request;
        }
    }

    private CoflnetRequest<HistoryResponse> subscribeLocked(Job job) {
        CoflnetRequest<HistoryResponse> request = new CoflnetRequest<>(() -> this.release(job));
        job.subscribers.add(request);
        return request;
    }

    private void release(Job job) {
        Attempt attemptToAbort = null;
        synchronized (this) {
            job.subscribers.removeIf(CoflnetRequest::isDone);
            if (!job.subscribers.isEmpty()) {
                return;
            }
            job.cancelled = true;
            this.inFlight.remove(job.uri, job);
            this.queue.remove(job);
            attemptToAbort = job.activeAttempt;
        }
        if (attemptToAbort != null) {
            attemptToAbort.cancel();
        }
    }

    private void schedulePumpLocked() {
        if (this.closed || this.pumpScheduled || this.active != null || this.queue.isEmpty()) {
            return;
        }
        long delay = this.remainingPacingNanosLocked(System.nanoTime());
        this.pumpScheduled = true;
        try {
            this.worker.schedule(this::pump, delay, TimeUnit.NANOSECONDS);
        } catch (RejectedExecutionException _) {
            this.pumpScheduled = false;
        }
    }

    private long remainingPacingNanosLocked(long now) {
        if (!this.hasPacingDeadline) {
            return 0L;
        }
        long remaining = this.nextRequestNanos - now;
        return remaining > 0L ? remaining : 0L;
    }

    private void pushPacingLocked(long delayNanos) {
        if (delayNanos <= 0L) {
            return;
        }
        long capped = Math.min(delayNanos, MAX_COOLDOWN.toNanos());
        long now = System.nanoTime();
        long current = this.remainingPacingNanosLocked(now);
        this.nextRequestNanos = now + Math.max(current, capped);
        this.hasPacingDeadline = true;
    }

    private void pump() {
        Job job;
        Attempt attempt;
        synchronized (this) {
            this.pumpScheduled = false;
            if (this.closed || this.active != null || this.queue.isEmpty()) {
                return;
            }
            if (this.remainingPacingNanosLocked(System.nanoTime()) > 0L) {
                this.schedulePumpLocked();
                return;
            }
            job = this.queue.removeFirst();
            if (job.cancelled) {
                this.schedulePumpLocked();
                return;
            }
            attempt = new Attempt();
            this.active = job;
            job.activeAttempt = attempt;
            this.pushPacingLocked(this.minIntervalNanos);
        }

        HistoryResponse result = null;
        Throwable failure = null;
        Instant checked = null;
        Instant expires = null;
        boolean retry = false;
        ScheduledFuture<?> deadline = null;

        try {
            HttpRequest request = HttpRequest.newBuilder(job.uri)
                .GET()
                .timeout(this.attemptDeadline)
                .header("Accept", "application/json")
                .header("Accept-Encoding", "gzip")
                .header("User-Agent", USER_AGENT)
                .build();

            Instant requestTime = this.clock.instant();
            CompletableFuture<HttpResponse<byte[]>> future = this.http.sendAsync(request, bodyHandler(attempt));
            if (!attempt.attach(future)) {
                return;
            }

            deadline = this.deadlines.schedule(
                attempt::timeout,
                Math.max(1L, this.attemptDeadline.toMillis()),
                TimeUnit.MILLISECONDS);

            HttpResponse<byte[]> response = future.get();
            if (attempt.isCancelled() || this.closed) {
                return;
            }
            if (attempt.isTimedOut()) {
                throw new AttemptTimeoutException("Coflnet request timed out", null);
            }

            int status = response.statusCode();
            checked = this.clock.instant();
            if (status == 429 || (status >= 500 && status <= 599)) {
                job.attempts++;
                long waitNanos = this.retryDelayNanos(response.headers(), checked, job.attempts);
                synchronized (this) {
                    this.pushPacingLocked(waitNanos);
                }
                retry = job.attempts < MAX_ATTEMPTS && waitNanos <= this.maxRetryWait.toNanos();
            }
            if (status != 200 && status != 204) {
                throw error(CoflnetException.Kind.HTTP, job.uri, status, "Coflnet HTTP " + status, null);
            }

            byte[] bytes = response.body();
            if (status == 204) {
                result = new HistoryResponse(List.of(), checked, null, null, job.source);
            } else {
                if (isGzipEncoded(response.headers())) {
                    bytes = decompressGzipBounded(bytes, BODY_LIMIT, job.uri);
                }
                result = parseHistory(bytes, job.source, checked, job.uri);
            }
            expires = cacheExpiry(response.headers(), requestTime, checked);
        } catch (CoflnetException exception) {
            failure = exception;
        } catch (AttemptTimeoutException exception) {
            if (!attempt.isCancelled() && !this.closed) {
                failure = error(CoflnetException.Kind.TIMEOUT, job.uri, 0, "Coflnet request timed out",
                    exception.getCause());
                retry = this.scheduleRetryAfterError(job);
            }
        } catch (CancellationException exception) {
            if (attempt.isTimedOut() && !attempt.isCancelled() && !this.closed) {
                failure = error(CoflnetException.Kind.TIMEOUT, job.uri, 0, "Coflnet request timed out", exception);
                retry = this.scheduleRetryAfterError(job);
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            if (!attempt.isCancelled() && !this.closed) {
                failure = error(CoflnetException.Kind.TRANSPORT, job.uri, 0, "Coflnet request interrupted", exception);
            }
        } catch (ExecutionException exception) {
            Throwable cause = unwrapCause(exception.getCause());
            if (cause instanceof BodyLimitExceededException) {
                failure = error(CoflnetException.Kind.BODY_LIMIT, job.uri, 200, "Response exceeds body limit", cause);
            } else if (attempt.isCancelled() || this.closed) {
                failure = null;
            } else if (attempt.isTimedOut() || cause instanceof HttpTimeoutException) {
                failure = error(CoflnetException.Kind.TIMEOUT, job.uri, 0, "Coflnet request timed out", cause);
                retry = this.scheduleRetryAfterError(job);
            } else {
                failure = error(CoflnetException.Kind.TRANSPORT, job.uri, 0, "Coflnet transport failure", cause);
                retry = this.scheduleRetryAfterError(job);
            }
        } catch (RuntimeException exception) {
            failure = error(CoflnetException.Kind.PARSING, job.uri, 0, "Invalid Coflnet response", exception);
        } finally {
            if (deadline != null) {
                deadline.cancel(false);
            }
            attempt.retire();

            List<CoflnetRequest<HistoryResponse>> toComplete = List.of();
            synchronized (this) {
                if (job.activeAttempt == attempt) {
                    job.activeAttempt = null;
                }
                this.active = null;
                if (!job.cancelled && !this.closed) {
                    if (retry) {
                        this.queue.addFirst(job);
                    } else {
                        this.inFlight.remove(job.uri, job);
                        if (failure == null && result != null && checked != null) {
                            if (expires != null && expires.isAfter(checked)
                                && result.points().size() <= MAX_CACHED_POINTS) {
                                this.putCacheLocked(job.uri, result, expires);
                            } else {
                                this.evictCacheEntryLocked(job.uri);
                            }
                        }
                        toComplete = List.copyOf(job.subscribers);
                        job.subscribers.clear();
                    }
                }
                this.schedulePumpLocked();
            }

            if (!toComplete.isEmpty()) {
                this.dispatchCompletions(toComplete, result, failure);
            }
        }
    }

    private boolean scheduleRetryAfterError(Job job) {
        job.attempts++;
        if (job.attempts >= MAX_ATTEMPTS) {
            return false;
        }
        long delay = this.backoffNanos(job.attempts);
        synchronized (this) {
            this.pushPacingLocked(delay);
        }
        return delay <= this.maxRetryWait.toNanos();
    }

    private long backoffNanos(int attempts) {
        if (this.retryBaseNanos <= 0L) {
            return 0L;
        }
        int shift = Math.clamp(attempts - 1, 0, 4);
        return this.retryBaseNanos << shift;
    }

    private void dispatchCompletions(
        List<CoflnetRequest<HistoryResponse>> subscribers,
        @Nullable HistoryResponse result,
        @Nullable Throwable failure
    ) {
        Runnable deliver = () -> {
            for (var subscriber : subscribers) {
                if (failure != null) {
                    subscriber.fail(failure);
                } else {
                    subscriber.succeed(result);
                }
            }
        };
        try {
            this.callbacks.execute(deliver);
        } catch (RejectedExecutionException _) {
            deliver.run();
        }
    }

    private static BodyHandler<byte[]> bodyHandler(Attempt attempt) {
        return responseInfo -> {
            if (attempt.isAborted()) {
                return BodySubscribers.mapping(BodySubscribers.discarding(), _ -> new byte[0]);
            }
            if (responseInfo.statusCode() != 200) {
                return BodySubscribers.mapping(BodySubscribers.discarding(), _ -> new byte[0]);
            }
            long declared = responseInfo.headers().firstValueAsLong("Content-Length").orElse(-1L);
            if (declared > BODY_LIMIT) {
                return new FailingBodySubscriber(new BodyLimitExceededException("Response exceeds body limit"));
            }
            return new BoundedBytesSubscriber(BODY_LIMIT, attempt);
        };
    }

    private void putCacheLocked(URI uri, HistoryResponse value, Instant expires) {
        int points = value.points().size();
        if (points > MAX_CACHED_POINTS) {
            this.evictCacheEntryLocked(uri);
            return;
        }
        CacheEntry previous = this.cache.put(uri, new CacheEntry(value, expires, points));
        this.cachedPoints += points - (previous == null ? 0 : previous.pointCount());
        while (this.cache.size() > MAX_CACHE_ENTRIES || this.cachedPoints > MAX_CACHED_POINTS) {
            URI oldest = this.cache.keySet().iterator().next();
            this.evictCacheEntryLocked(oldest);
        }
    }

    private void evictCacheEntryLocked(URI uri) {
        CacheEntry removed = this.cache.remove(uri);
        if (removed != null) {
            this.cachedPoints -= removed.pointCount();
        }
    }

    private long retryDelayNanos(HttpHeaders headers, Instant checked, int attempts) {
        String header = headers.firstValue("Retry-After").orElse(null);
        if (header != null && !header.isBlank()) {
            String trimmed = header.trim();
            long seconds = parseStrictNonNegativeLong(trimmed, -1L);
            if (seconds >= 0L) {
                return TimeUnit.SECONDS.toNanos(Math.min(MAX_COOLDOWN.toSeconds(), seconds));
            }
            try {
                Instant retryAt = ZonedDateTime.parse(trimmed, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
                if (!retryAt.isAfter(checked)) {
                    return 0L;
                }
                Duration delta = Duration.between(checked, retryAt);
                return delta.compareTo(MAX_COOLDOWN) > 0 ? MAX_COOLDOWN.toNanos() : delta.toNanos();
            } catch (RuntimeException _) {
                // Fall back to exponential backoff for unparseable Retry-After headers.
            }
        }
        return this.backoffNanos(attempts);
    }

    private static @Nullable Instant cacheExpiry(
        HttpHeaders headers,
        Instant requestTime,
        Instant responseTime
    ) {
        long minMaxAge = -1L;
        for (String line : headers.allValues("Cache-Control")) {
            if (line == null || line.isBlank()) {
                continue;
            }
            for (String directive : splitCacheControlDirectives(line)) {
                int equals = directive.indexOf('=');
                String name = (equals < 0 ? directive : directive.substring(0, equals))
                    .trim().toLowerCase(Locale.ROOT);
                if (name.isEmpty()) {
                    continue;
                }
                if ("no-store".equals(name) || "no-cache".equals(name)) {
                    return null;
                }
                if ("max-age".equals(name)) {
                    if (equals < 0) {
                        return null;
                    }
                    String raw = unquote(directive.substring(equals + 1).trim());
                    long parsed = parseStrictNonNegativeLong(raw, -1L);
                    if (parsed < 0L) {
                        return null;
                    }
                    minMaxAge = minMaxAge < 0L ? parsed : Math.min(minMaxAge, parsed);
                }
            }
        }

        long ttl = minMaxAge >= 0L ? minMaxAge : DEFAULT_TTL_SECONDS;
        long responseDelay = Math.max(0L, Duration.between(requestTime, responseTime).getSeconds());
        long ageValue = parseStrictNonNegativeLong(headers.firstValue("Age").orElse(null), 0L);
        long apparentAge = 0L;
        String dateHeader = headers.firstValue("Date").orElse(null);
        if (dateHeader != null && !dateHeader.isBlank()) {
            try {
                Instant date = ZonedDateTime.parse(dateHeader.trim(), DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
                apparentAge = Math.max(0L, Duration.between(date, responseTime).getSeconds());
            } catch (RuntimeException _) {
                apparentAge = 0L;
            }
        }
        long correctedAge = Math.max(apparentAge, saturatingAdd(ageValue, responseDelay));
        long effective = Math.min(MAX_TTL_SECONDS, Math.max(0L, ttl - correctedAge));
        return effective > 0L ? responseTime.plusSeconds(effective) : null;
    }

    private static List<String> splitCacheControlDirectives(String line) {
        var result = new ArrayList<String>();
        var current = new StringBuilder();
        boolean inQuotes = false;
        boolean escaped = false;
        for (int index = 0; index < line.length(); index++) {
            char ch = line.charAt(index);
            if (escaped) {
                current.append(ch);
                escaped = false;
            } else if (inQuotes) {
                if (ch == '\\') {
                    escaped = true;
                } else if (ch == '"') {
                    inQuotes = false;
                }
                current.append(ch);
            } else if (ch == '"') {
                inQuotes = true;
                current.append(ch);
            } else if (ch == ',') {
                String token = current.toString().trim();
                if (!token.isEmpty()) {
                    result.add(token);
                }
                current.setLength(0);
            } else {
                current.append(ch);
            }
        }
        String tail = current.toString().trim();
        if (!tail.isEmpty()) {
            result.add(tail);
        }
        return result;
    }

    private static String unquote(String value) {
        if (value.length() < 2 || !value.startsWith("\"") || !value.endsWith("\"")) {
            return value;
        }
        var out = new StringBuilder(value.length() - 2);
        boolean escaped = false;
        for (int index = 1; index < value.length() - 1; index++) {
            char ch = value.charAt(index);
            if (escaped) {
                out.append(ch);
                escaped = false;
            } else if (ch == '\\') {
                escaped = true;
            } else {
                out.append(ch);
            }
        }
        return out.toString();
    }

    private static HistoryResponse parseHistory(
        byte[] bytes,
        HistorySource source,
        Instant checked,
        URI uri
    ) {
        if (bytes == null || bytes.length == 0) {
            throw error(CoflnetException.Kind.PARSING, uri, 200, "Empty response body from Coflnet", null);
        }

        // Translate Coflnet's action-based fields into player order-side terminology:
        // Coflnet sell* -> buyOrder* (instant-sell side), buy* -> sellOffer* (instant-buy side).
        var points = new TreeMap<Instant, HistoryPoint>();
        int totalElements = 0;
        try (
            var reader = new JsonReader(new InputStreamReader(
                new ByteArrayInputStream(bytes), StandardCharsets.UTF_8))
        ) {
            if (reader.peek() != JsonToken.BEGIN_ARRAY) {
                throw error(CoflnetException.Kind.PARSING, uri, 200, "Expected JSON array from Coflnet", null);
            }
            reader.beginArray();
            while (reader.hasNext()) {
                totalElements++;
                if (totalElements > MAX_PARSED_ROWS) {
                    throw error(CoflnetException.Kind.BODY_LIMIT, uri, 200,
                        "Response exceeds maximum row limit", null);
                }
                if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                    reader.skipValue();
                    continue;
                }
                HistoryPoint point = readPoint(reader);
                if (point != null) {
                    points.merge(point.timestamp(), point, CoflnetHistoryClient::mergePoints);
                }
            }
            reader.endArray();
            if (reader.peek() != JsonToken.END_DOCUMENT) {
                throw error(CoflnetException.Kind.PARSING, uri, 200, "Unexpected trailing JSON data", null);
            }
        } catch (CoflnetException exception) {
            throw exception;
        } catch (IOException | RuntimeException exception) {
            throw error(CoflnetException.Kind.PARSING, uri, 200, "Invalid Coflnet JSON response", exception);
        }

        if (totalElements > 0 && points.isEmpty()) {
            throw error(CoflnetException.Kind.PARSING, uri, 200,
                "Coflnet response contained no valid history samples", null);
        }

        return new HistoryResponse(
            List.copyOf(points.values()),
            checked,
            points.isEmpty() ? null : points.firstKey(),
            points.isEmpty() ? null : points.lastKey(),
            source);
    }

    private static @Nullable HistoryPoint readPoint(JsonReader reader) throws IOException {
        Instant timestamp = null;
        Double buyOrderPrice = null;
        Double sellOfferPrice = null;
        Double minBuyOrderPrice = null;
        Double maxBuyOrderPrice = null;
        Double minSellOfferPrice = null;
        Double maxSellOfferPrice = null;
        Long buyOrderVolume = null;
        Long sellOfferVolume = null;
        Long buyOrderMovingWeek = null;
        Long sellOfferMovingWeek = null;

        reader.beginObject();
        while (reader.hasNext()) {
            String field = reader.nextName();
            switch (field) {
                case "timestamp" -> timestamp = parseTimestamp(readScalarAsString(reader));
                case "sell" -> buyOrderPrice = parsePositiveDouble(readScalarAsString(reader));
                case "buy" -> sellOfferPrice = parsePositiveDouble(readScalarAsString(reader));
                case "minSell" -> minBuyOrderPrice = parsePositiveDouble(readScalarAsString(reader));
                case "maxSell" -> maxBuyOrderPrice = parsePositiveDouble(readScalarAsString(reader));
                case "minBuy" -> minSellOfferPrice = parsePositiveDouble(readScalarAsString(reader));
                case "maxBuy" -> maxSellOfferPrice = parsePositiveDouble(readScalarAsString(reader));
                case "sellVolume" -> buyOrderVolume = parseNonNegativeCount(readScalarAsString(reader));
                case "buyVolume" -> sellOfferVolume = parseNonNegativeCount(readScalarAsString(reader));
                case "sellMovingWeek" -> buyOrderMovingWeek = parseNonNegativeCount(readScalarAsString(reader));
                case "buyMovingWeek" -> sellOfferMovingWeek = parseNonNegativeCount(readScalarAsString(reader));
                default -> reader.skipValue();
            }
        }
        reader.endObject();

        if (timestamp == null) {
            return null;
        }
        return new HistoryPoint(
            timestamp,
            buyOrderPrice,
            sellOfferPrice,
            minBuyOrderPrice,
            maxBuyOrderPrice,
            minSellOfferPrice,
            maxSellOfferPrice,
            buyOrderVolume,
            sellOfferVolume,
            buyOrderMovingWeek,
            sellOfferMovingWeek);
    }

    private static HistoryPoint mergePoints(HistoryPoint existing, HistoryPoint incoming) {
        return new HistoryPoint(
            existing.timestamp(),
            firstNonNull(existing.buyOrderPrice(), incoming.buyOrderPrice()),
            firstNonNull(existing.sellOfferPrice(), incoming.sellOfferPrice()),
            firstNonNull(existing.minBuyOrderPrice(), incoming.minBuyOrderPrice()),
            firstNonNull(existing.maxBuyOrderPrice(), incoming.maxBuyOrderPrice()),
            firstNonNull(existing.minSellOfferPrice(), incoming.minSellOfferPrice()),
            firstNonNull(existing.maxSellOfferPrice(), incoming.maxSellOfferPrice()),
            firstNonNull(existing.buyOrderVolume(), incoming.buyOrderVolume()),
            firstNonNull(existing.sellOfferVolume(), incoming.sellOfferVolume()),
            firstNonNull(existing.buyOrderMovingWeek(), incoming.buyOrderMovingWeek()),
            firstNonNull(existing.sellOfferMovingWeek(), incoming.sellOfferMovingWeek()));
    }

    private static <T> @Nullable T firstNonNull(@Nullable T first, @Nullable T second) {
        return first != null ? first : second;
    }

    private static @Nullable String readScalarAsString(JsonReader reader) throws IOException {
        JsonToken token = reader.peek();
        if (token == JsonToken.STRING || token == JsonToken.NUMBER) {
            return reader.nextString();
        }
        reader.skipValue();
        return null;
    }

    private static boolean isValidProductId(@Nullable String productId) {
        if (productId == null || productId.isEmpty() || productId.length() > 160) {
            return false;
        }
        for (int index = 0; index < productId.length(); index++) {
            char ch = productId.charAt(index);
            boolean allowed = (ch >= 'A' && ch <= 'Z')
                || (ch >= 'a' && ch <= 'z')
                || (ch >= '0' && ch <= '9')
                || ch == '_'
                || ch == ':'
                || ch == '-';
            if (!allowed) {
                return false;
            }
        }
        return true;
    }

    private static @Nullable Double parsePositiveDouble(@Nullable String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            double number = Double.parseDouble(value.trim());
            return Double.isFinite(number) && number > 0 ? number : null;
        } catch (NumberFormatException _) {
            return null;
        }
    }

    private static boolean isGzipEncoded(HttpHeaders headers) {
        for (String value : headers.allValues("Content-Encoding")) {
            if (value == null) {
                continue;
            }
            int start = 0;
            while (start <= value.length()) {
                int comma = value.indexOf(',', start);
                int end = comma < 0 ? value.length() : comma;
                String normalized = value.substring(start, end).trim().toLowerCase(Locale.ROOT);
                if ("gzip".equals(normalized) || "x-gzip".equals(normalized)) {
                    return true;
                }
                if (comma < 0) {
                    break;
                }
                start = comma + 1;
            }
        }
        return false;
    }

    private static byte[] decompressGzipBounded(byte[] compressed, int limit, URI uri) {
        if (compressed == null || compressed.length == 0) {
            throw error(CoflnetException.Kind.PARSING, uri, 200, "Empty gzip response body from Coflnet", null);
        }
        try (
            var in = new GZIPInputStream(new ByteArrayInputStream(compressed));
            var out = new ByteArrayOutputStream(Math.min(limit, Math.max(1024, compressed.length * 4)))
        ) {
            byte[] buf = new byte[8192];
            int total = 0;
            int read;
            while ((read = in.read(buf)) >= 0) {
                total += read;
                if (total > limit) {
                    throw error(CoflnetException.Kind.BODY_LIMIT, uri, 200, "Response exceeds body limit", null);
                }
                out.write(buf, 0, read);
            }
            return out.toByteArray();
        } catch (CoflnetException exception) {
            throw exception;
        } catch (IOException exception) {
            throw error(CoflnetException.Kind.PARSING, uri, 200, "Invalid gzip Coflnet response", exception);
        }
    }

    private static @Nullable Long parseNonNegativeCount(@Nullable String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        if (isAsciiDigits(trimmed)) {
            try {
                return Long.parseLong(trimmed);
            } catch (NumberFormatException _) {
                return null;
            }
        }
        try {
            BigDecimal decimal = new BigDecimal(trimmed);
            if (decimal.signum() < 0) {
                return null;
            }
            return decimal.longValueExact();
        } catch (ArithmeticException | NumberFormatException _) {
            return null;
        }
    }

    private static boolean isAsciiDigits(String value) {
        int len = value.length();
        if (len == 0) {
            return false;
        }
        for (int i = 0; i < len; i++) {
            char ch = value.charAt(i);
            if (ch < '0' || ch > '9') {
                return false;
            }
        }
        return true;
    }

    private static @Nullable Instant parseTimestamp(@Nullable String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        boolean hasSlash = trimmed.indexOf('/') >= 0;
        boolean hasOffset = hasTimezoneOffset(trimmed);
        if (hasSlash) {
            Instant parsed = hasOffset ? tryParseSlashOffset(trimmed) : tryParseSlashLocal(trimmed);
            if (parsed != null) {
                return parsed;
            }
            return hasOffset ? tryParseSlashLocal(trimmed) : tryParseSlashOffset(trimmed);
        }

        Instant parsed = hasOffset ? tryParseIsoOffset(trimmed) : tryParseIsoLocal(trimmed);
        if (parsed != null) {
            return parsed;
        }
        parsed = hasOffset ? tryParseIsoLocal(trimmed) : tryParseIsoOffset(trimmed);
        if (parsed != null) {
            return parsed;
        }
        parsed = tryParseSlashOffset(trimmed);
        return parsed != null ? parsed : tryParseSlashLocal(trimmed);
    }

    private static boolean hasTimezoneOffset(String value) {
        int len = value.length();
        if (len == 0) {
            return false;
        }
        char last = value.charAt(len - 1);
        if (last == 'Z' || last == 'z') {
            return true;
        }
        int sep = value.indexOf('T');
        if (sep < 0) {
            sep = value.indexOf('t');
        }
        if (sep < 0) {
            sep = value.indexOf(' ');
        }
        if (sep < 0) {
            return false;
        }
        for (int i = sep + 1; i < len; i++) {
            char ch = value.charAt(i);
            if (ch == '+' || ch == '-') {
                return true;
            }
        }
        return false;
    }

    private static @Nullable Instant tryParseIsoOffset(String value) {
        try {
            return OffsetDateTime.parse(value).toInstant();
        } catch (RuntimeException _) {
            return null;
        }
    }

    private static @Nullable Instant tryParseIsoLocal(String value) {
        try {
            return LocalDateTime.parse(value).toInstant(ZoneOffset.UTC);
        } catch (RuntimeException _) {
            return null;
        }
    }

    private static @Nullable Instant tryParseSlashOffset(String value) {
        try {
            return OffsetDateTime.parse(value, SLASH_OFFSET).toInstant();
        } catch (RuntimeException _) {
            return null;
        }
    }

    private static @Nullable Instant tryParseSlashLocal(String value) {
        try {
            return LocalDateTime.parse(value, SLASH_LOCAL).toInstant(ZoneOffset.UTC);
        } catch (RuntimeException _) {
            return null;
        }
    }

    private static long parseStrictNonNegativeLong(@Nullable String value, long fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        String trimmed = value.trim();
        for (int index = 0; index < trimmed.length(); index++) {
            char ch = trimmed.charAt(index);
            if (ch < '0' || ch > '9') {
                return fallback;
            }
        }
        try {
            return Long.parseLong(trimmed);
        } catch (NumberFormatException _) {
            return fallback;
        }
    }

    private static long saturatingAdd(long value, long delta) {
        try {
            return Math.addExact(value, delta);
        } catch (ArithmeticException _) {
            return Long.MAX_VALUE;
        }
    }

    private static Throwable unwrapCause(@Nullable Throwable cause) {
        Throwable current = cause;
        while (current instanceof ExecutionException && current.getCause() != null) {
            current = current.getCause();
        }
        return current == null ? new IOException("Unknown HTTP failure") : current;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static CoflnetException error(
        CoflnetException.Kind kind,
        URI uri,
        int status,
        String message,
        @Nullable Throwable cause
    ) {
        return new CoflnetException(kind, uri, status, message, cause);
    }

    private static Thread daemonThread(Runnable runnable, String name) {
        var thread = new Thread(runnable, name);
        thread.setDaemon(true);
        return thread;
    }

    @Override
    public void close() {
        List<Attempt> attemptsToAbort = new ArrayList<>();
        List<PendingFailure> toFail = new ArrayList<>();

        synchronized (this) {
            if (this.closed) {
                return;
            }
            this.closed = true;
            if (this.active != null) {
                this.active.cancelled = true;
                if (this.active.activeAttempt != null) {
                    attemptsToAbort.add(this.active.activeAttempt);
                }
            }
            for (Job job : List.copyOf(this.inFlight.values())) {
                job.cancelled = true;
                if (job.activeAttempt != null) {
                    attemptsToAbort.add(job.activeAttempt);
                }
                for (var subscriber : List.copyOf(job.subscribers)) {
                    toFail.add(new PendingFailure(subscriber, job.uri));
                }
                job.subscribers.clear();
            }
            this.inFlight.clear();
            this.queue.clear();
            this.cache.clear();
            this.cachedPoints = 0;
        }

        for (var attempt : attemptsToAbort) {
            attempt.cancel();
        }

        this.http.shutdownNow();
        this.worker.shutdownNow();
        this.deadlines.shutdownNow();
        this.httpExecutor.shutdownNow();

        if (!toFail.isEmpty()) {
            Runnable failAll = () -> {
                for (var pending : toFail) {
                    pending.request().fail(error(CoflnetException.Kind.CLOSED, pending.uri(), 0,
                        "Client is closed", null));
                }
            };
            try {
                this.callbacks.execute(failAll);
            } catch (RejectedExecutionException _) {
                failAll.run();
            }
        }
        this.callbacks.shutdown();
    }

    private record CacheEntry(HistoryResponse value, Instant expires, int pointCount) {}

    private record PendingFailure(CoflnetRequest<HistoryResponse> request, URI uri) {}

    private static final class Job {
        private final URI uri;
        private final HistorySource source;
        private final List<CoflnetRequest<HistoryResponse>> subscribers = new ArrayList<>();
        private volatile boolean cancelled;
        private @Nullable Attempt activeAttempt;
        private int attempts;

        private Job(URI uri, HistorySource source) {
            this.uri = uri;
            this.source = source;
        }
    }

    /** Isolates cancellation, timeout, and subscription state to one HTTP attempt. */
    private static final class Attempt {
        private final AtomicBoolean retired = new AtomicBoolean();
        private final AtomicBoolean cancelled = new AtomicBoolean();
        private final AtomicBoolean timedOut = new AtomicBoolean();
        private @Nullable CompletableFuture<HttpResponse<byte[]>> future;
        private @Nullable Flow.Subscription subscription;

        synchronized boolean attach(CompletableFuture<HttpResponse<byte[]>> future) {
            if (this.retired.get() || this.cancelled.get() || this.timedOut.get()) {
                future.cancel(true);
                return false;
            }
            this.future = future;
            return true;
        }

        synchronized boolean attachSubscription(Flow.Subscription subscription) {
            if (this.retired.get() || this.cancelled.get() || this.timedOut.get()) {
                subscription.cancel();
                return false;
            }
            this.subscription = subscription;
            return true;
        }

        void cancel() {
            this.cancelled.set(true);
            this.abortTransport();
        }

        void timeout() {
            if (this.retired.get()) {
                return;
            }
            this.timedOut.set(true);
            this.abortTransport();
        }

        void retire() {
            this.retired.set(true);
            CompletableFuture<HttpResponse<byte[]>> pendingFuture;
            Flow.Subscription activeSubscription;
            synchronized (this) {
                pendingFuture = this.future;
                activeSubscription = this.subscription;
                this.future = null;
                this.subscription = null;
            }
            if (pendingFuture != null && !pendingFuture.isDone()) {
                pendingFuture.cancel(true);
            }
            if (activeSubscription != null) {
                activeSubscription.cancel();
            }
        }

        private void abortTransport() {
            CompletableFuture<HttpResponse<byte[]>> pendingFuture;
            Flow.Subscription activeSubscription;
            synchronized (this) {
                pendingFuture = this.future;
                activeSubscription = this.subscription;
            }
            if (activeSubscription != null) {
                activeSubscription.cancel();
            }
            if (pendingFuture != null) {
                pendingFuture.cancel(true);
            }
        }

        boolean isCancelled() {
            return this.cancelled.get();
        }

        boolean isTimedOut() {
            return this.timedOut.get();
        }

        boolean isAborted() {
            return this.retired.get() || this.cancelled.get() || this.timedOut.get();
        }
    }

    private static final class BoundedBytesSubscriber implements BodySubscriber<byte[]> {
        private final int limit;
        private final Attempt attempt;
        private final CompletableFuture<byte[]> body = new CompletableFuture<>();
        private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        private @Nullable Flow.Subscription subscription;

        private BoundedBytesSubscriber(int limit, Attempt attempt) {
            this.limit = limit;
            this.attempt = attempt;
        }

        @Override
        public CompletionStage<byte[]> getBody() {
            return this.body;
        }

        @Override
        public void onSubscribe(Flow.Subscription subscription) {
            this.subscription = subscription;
            if (!this.attempt.attachSubscription(subscription)) {
                this.body.cancel(false);
                return;
            }
            subscription.request(1);
        }

        @Override
        public void onNext(List<ByteBuffer> items) {
            if (this.body.isDone()) {
                return;
            }
            if (this.attempt.isAborted()) {
                this.cancelSubscription();
                this.body.cancel(false);
                return;
            }
            for (var item : items) {
                int remaining = item.remaining();
                if (this.buffer.size() + remaining > this.limit) {
                    this.cancelSubscription();
                    this.body.completeExceptionally(new BodyLimitExceededException("Response exceeds body limit"));
                    return;
                }
                byte[] chunk = new byte[remaining];
                item.get(chunk);
                this.buffer.write(chunk, 0, chunk.length);
            }
            if (this.subscription != null) {
                this.subscription.request(1);
            }
        }

        @Override
        public void onError(Throwable throwable) {
            this.body.completeExceptionally(throwable);
        }

        @Override
        public void onComplete() {
            if (!this.body.isDone()) {
                this.body.complete(this.buffer.toByteArray());
            }
        }

        private void cancelSubscription() {
            if (this.subscription != null) {
                this.subscription.cancel();
            }
        }
    }

    private static final class FailingBodySubscriber implements BodySubscriber<byte[]> {
        private final CompletableFuture<byte[]> body;

        private FailingBodySubscriber(Throwable error) {
            this.body = CompletableFuture.failedFuture(error);
        }

        @Override
        public CompletionStage<byte[]> getBody() {
            return this.body;
        }

        @Override
        public void onSubscribe(Flow.Subscription subscription) {
            subscription.cancel();
        }

        @Override
        public void onNext(List<ByteBuffer> items) {}

        @Override
        public void onError(Throwable throwable) {}

        @Override
        public void onComplete() {}
    }

    private static final class BodyLimitExceededException extends IOException {
        private BodyLimitExceededException(String message) {
            super(message);
        }
    }

    private static final class AttemptTimeoutException extends IOException {
        private AttemptTimeoutException(String message, @Nullable Throwable cause) {
            super(message, cause);
        }
    }
}
