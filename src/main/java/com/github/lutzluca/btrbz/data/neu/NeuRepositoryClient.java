package com.github.lutzluca.btrbz.data.neu;

import com.github.lutzluca.btrbz.data.BoundedHttpStreams;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;

/**
 * Shared client for NotEnoughUpdates-REPO commits and ZIP archives. Coalesces concurrent
 * lookups and downloads, caches head commits with TTL + ETag 304, and reuses one temporary
 * archive safely across consumers via scoped {@link #withArchive} callbacks.
 */
@Slf4j
public final class NeuRepositoryClient implements AutoCloseable {

    public static final URI DEFAULT_COMMIT_URI = URI.create(
        "https://api.github.com/repos/NotEnoughUpdates/NotEnoughUpdates-REPO/commits/master");
    public static final String DEFAULT_ARCHIVE_URI_TEMPLATE = NeuAttribution.REPOSITORY_URL + "/archive/%s.zip";

    public static final Duration DEFAULT_COMMIT_TTL = Duration.ofMinutes(5);
    public static final Duration DEFAULT_ARCHIVE_REUSE_TTL = Duration.ofMinutes(5);
    public static final long DEFAULT_MAX_COMMIT_JSON_BYTES = 1L * 1024 * 1024;
    public static final long DEFAULT_MAX_ARCHIVE_ZIP_BYTES = 64L * 1024 * 1024;

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration COMMIT_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration ZIP_REQUEST_TIMEOUT = Duration.ofSeconds(60);
    private static final Duration ZIP_BODY_TIMEOUT = Duration.ofSeconds(90);
    private static final String USER_AGENT = "BtrBz neu-repository client";
    private static final Gson GSON = new Gson();

    private final Transport transport;
    private final Clock clock;
    private final @Nullable Path tempDir;
    private final Duration commitTtl;
    private final Duration archiveReuseTtl;
    private final long maxArchiveZipBytes;
    private final @Nullable ScheduledExecutorService ownedDeadlineScheduler;
    private final @Nullable HttpClient ownedHttpClient;

    private final Object lock = new Object();
    private final Map<String, CompletableFuture<CachedArchive>> inFlightDownloads = new HashMap<>();

    private boolean closed;
    private @Nullable String cachedCommit;
    private @Nullable String cachedCommitEtag;
    private @Nullable Instant cachedCommitFetchedAt;
    private @Nullable CompletableFuture<HeadCommitResolution> inFlightCommitCheck;
    private @Nullable CachedArchive cachedArchive;

    @FunctionalInterface
    public interface ArchiveReader<T> {
        T read(NeuArchiveZip archive, NeuAttribution attribution) throws IOException;
    }

    public sealed interface CommitCheckResult
        permits CommitCheckResult.Modified, CommitCheckResult.NotModified {

        record Modified(String commit, @Nullable String etag) implements CommitCheckResult {}

        record NotModified(@Nullable String etag) implements CommitCheckResult {}
    }

    public interface Transport extends AutoCloseable {

        CommitCheckResult fetchHeadCommit(@Nullable String ifNoneMatchEtag) throws IOException;

        void downloadArchive(String commit, Path destination, long maxBytes) throws IOException;

        @Override
        default void close() {}
    }

    public record HeadCommitResolution(String commit, boolean fromCache, boolean notModified) {}

    public NeuRepositoryClient() {
        var http = HttpClient.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT)
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
        var scheduler = BoundedHttpStreams.createDeadlineScheduler("btrbz-neu-http-timeout");
        this.transport = new HttpTransport(
            http, DEFAULT_COMMIT_URI, DEFAULT_ARCHIVE_URI_TEMPLATE, scheduler, COMMIT_TIMEOUT, ZIP_BODY_TIMEOUT);
        this.clock = Clock.systemUTC();
        this.tempDir = null;
        this.commitTtl = DEFAULT_COMMIT_TTL;
        this.archiveReuseTtl = DEFAULT_ARCHIVE_REUSE_TTL;
        this.maxArchiveZipBytes = DEFAULT_MAX_ARCHIVE_ZIP_BYTES;
        this.ownedDeadlineScheduler = scheduler;
        this.ownedHttpClient = http;
    }

    NeuRepositoryClient(
        Transport transport,
        Clock clock,
        @Nullable Path tempDir,
        Duration commitTtl,
        Duration archiveReuseTtl,
        long maxArchiveZipBytes
    ) {
        this.transport = Objects.requireNonNull(transport, "transport");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.tempDir = tempDir;
        this.commitTtl = Objects.requireNonNull(commitTtl, "commitTtl");
        this.archiveReuseTtl = Objects.requireNonNull(archiveReuseTtl, "archiveReuseTtl");
        this.maxArchiveZipBytes = maxArchiveZipBytes;
        this.ownedDeadlineScheduler = null;
        this.ownedHttpClient = null;
    }

    public String fetchHeadCommit(boolean bypassTtl) throws IOException {
        return this.resolveHeadCommit(bypassTtl).commit();
    }

    public HeadCommitResolution resolveHeadCommit(boolean bypassTtl) throws IOException {
        CompletableFuture<HeadCommitResolution> flight;
        boolean initiator = false;
        @Nullable
        String etagToSend = null;
        @Nullable
        String previousCommit = null;

        synchronized (this.lock) {
            if (this.closed) {
                throw new IOException("NEU repository client is closed");
            }
            if (!bypassTtl
                && this.cachedCommit != null
                && this.cachedCommitFetchedAt != null
                && this.clock.instant().isBefore(this.cachedCommitFetchedAt.plus(this.commitTtl))) {
                return new HeadCommitResolution(this.cachedCommit, true, false);
            }
            if (this.inFlightCommitCheck != null) {
                flight = this.inFlightCommitCheck;
            } else {
                flight = new CompletableFuture<>();
                this.inFlightCommitCheck = flight;
                initiator = true;
                etagToSend = this.cachedCommit != null ? this.cachedCommitEtag : null;
                previousCommit = this.cachedCommit;
            }
        }

        if (!initiator) {
            return awaitFlight(flight, "Interrupted while waiting for NEU head commit");
        }

        try {
            CommitCheckResult result = this.transport.fetchHeadCommit(etagToSend);
            Instant now = this.clock.instant();
            HeadCommitResolution resolution;

            synchronized (this.lock) {
                if (this.inFlightCommitCheck == flight) {
                    this.inFlightCommitCheck = null;
                }
                if (this.closed) {
                    var err = new IOException("NEU repository client is closed");
                    flight.completeExceptionally(err);
                    throw err;
                }
                resolution = switch (result) {
                    case CommitCheckResult.Modified mod -> {
                        String sha = validateCommitSha(mod.commit());
                        this.cachedCommit = sha;
                        this.cachedCommitEtag = normalizeBlank(mod.etag());
                        this.cachedCommitFetchedAt = now;
                        yield new HeadCommitResolution(sha, false, false);
                    }
                    case CommitCheckResult.NotModified notMod -> {
                        if (previousCommit == null) {
                            throw new IOException("Received HTTP 304 without a cached NEU commit");
                        }
                        if (notMod.etag() != null && !notMod.etag().isBlank()) {
                            this.cachedCommitEtag = notMod.etag().trim();
                        }
                        this.cachedCommitFetchedAt = now;
                        yield new HeadCommitResolution(previousCommit, true, true);
                    }
                };
            }

            flight.complete(resolution);
            return resolution;
        } catch (IOException | RuntimeException err) {
            synchronized (this.lock) {
                if (this.inFlightCommitCheck == flight) {
                    this.inFlightCommitCheck = null;
                }
            }
            flight.completeExceptionally(err);
            throw toIoException(err);
        }
    }

    public <T> T withArchive(String rawCommit, ArchiveReader<T> reader) throws IOException {
        Objects.requireNonNull(reader, "reader");
        String commit = validateCommitSha(rawCommit);
        CachedArchive reserved = this.acquireArchive(commit);
        boolean corruptArchive = false;
        try (var zip = new NeuArchiveZip(reserved.zipPath)) {
            NeuAttribution attribution = zip.readAttribution(reserved.commit);
            return reader.read(zip, attribution);
        } catch (IOException | RuntimeException err) {
            if (!Files.isRegularFile(reserved.zipPath) || err instanceof java.util.zip.ZipException) {
                corruptArchive = true;
            }
            throw toIoException(err);
        } finally {
            this.releaseArchive(reserved, corruptArchive);
        }
    }

    private CachedArchive acquireArchive(String commit) throws IOException {
        while (true) {
            CompletableFuture<CachedArchive> flight = null;
            boolean initiator = false;
            @Nullable
            Path expiredToDelete = null;

            synchronized (this.lock) {
                if (this.closed) {
                    throw new IOException("NEU repository client is closed");
                }
                if (this.cachedArchive != null) {
                    var existing = this.cachedArchive;
                    boolean usable = !existing.retired
                        && (existing.activeReaders > 0
                            || this.clock.instant().isBefore(existing.cachedAt.plus(this.archiveReuseTtl)))
                        && Files.isRegularFile(existing.zipPath);
                    if (usable && existing.commit.equals(commit)) {
                        existing.activeReaders++;
                        return existing;
                    }
                    if (!usable) {
                        existing.retired = true;
                        if (existing.activeReaders == 0) {
                            expiredToDelete = existing.zipPath;
                        }
                        this.cachedArchive = null;
                    }
                }

                flight = this.inFlightDownloads.get(commit);
                if (flight == null) {
                    flight = new CompletableFuture<>();
                    this.inFlightDownloads.put(commit, flight);
                    initiator = true;
                }
            }

            deleteQuietly(expiredToDelete);

            var activeFlight = Objects.requireNonNull(flight);
            if (!initiator) {
                CachedArchive completed = awaitFlight(activeFlight, "Interrupted while waiting for NEU archive");
                synchronized (this.lock) {
                    if (this.closed) {
                        throw new IOException("NEU repository client is closed");
                    }
                    if (!completed.retired && Files.isRegularFile(completed.zipPath)) {
                        completed.activeReaders++;
                        return completed;
                    }
                }
                continue;
            }

            @Nullable
            Path tempZip = null;
            @Nullable
            Path retiredOld = null;
            boolean installed = false;
            try {
                tempZip = this.createTempArchivePath();
                log.info("Downloading NEU repository archive for commit {}", commit);
                this.transport.downloadArchive(commit, tempZip, this.maxArchiveZipBytes);
                log.debug("Downloaded NEU repository archive ({} bytes)", Files.size(tempZip));

                var created = new CachedArchive(commit, tempZip, this.clock.instant());
                created.activeReaders = 1;

                synchronized (this.lock) {
                    this.inFlightDownloads.remove(commit, activeFlight);
                    if (this.closed) {
                        var err = new IOException("NEU repository client is closed");
                        activeFlight.completeExceptionally(err);
                        throw err;
                    }
                    if (this.cachedArchive != null) {
                        var old = this.cachedArchive;
                        old.retired = true;
                        if (old.activeReaders == 0) {
                            retiredOld = old.zipPath;
                        }
                    }
                    this.cachedArchive = created;
                    installed = true;
                }

                deleteQuietly(retiredOld);
                activeFlight.complete(created);
                return created;
            } catch (IOException | RuntimeException err) {
                synchronized (this.lock) {
                    this.inFlightDownloads.remove(commit, activeFlight);
                }
                if (!installed) {
                    deleteQuietly(tempZip);
                }
                activeFlight.completeExceptionally(err);
                throw toIoException(err);
            }
        }
    }

    private void releaseArchive(CachedArchive target, boolean retireOnError) {
        @Nullable
        Path toDelete = null;
        synchronized (this.lock) {
            if (retireOnError) {
                target.retired = true;
                if (this.cachedArchive == target) {
                    this.cachedArchive = null;
                }
            }
            target.activeReaders--;
            if (target.retired && target.activeReaders == 0) {
                toDelete = target.zipPath;
            }
        }
        deleteQuietly(toDelete);
    }

    private Path createTempArchivePath() throws IOException {
        if (this.tempDir != null) {
            Files.createDirectories(this.tempDir);
            return Files.createTempFile(this.tempDir, "btrbz-neu-", ".zip");
        }
        return Files.createTempFile("btrbz-neu-", ".zip");
    }

    @Override
    public void close() {
        @Nullable
        Path toDelete = null;
        @Nullable
        CompletableFuture<HeadCommitResolution> pendingCommit;
        List<CompletableFuture<CachedArchive>> pendingDownloads;
        synchronized (this.lock) {
            if (this.closed) {
                return;
            }
            this.closed = true;
            pendingCommit = this.inFlightCommitCheck;
            this.inFlightCommitCheck = null;
            pendingDownloads = new ArrayList<>(this.inFlightDownloads.values());
            this.inFlightDownloads.clear();
            if (this.cachedArchive != null) {
                this.cachedArchive.retired = true;
                if (this.cachedArchive.activeReaders == 0) {
                    toDelete = this.cachedArchive.zipPath;
                }
                this.cachedArchive = null;
            }
        }

        var closedErr = new IOException("NEU repository client is closed");
        if (pendingCommit != null) {
            pendingCommit.completeExceptionally(closedErr);
        }
        for (var download : pendingDownloads) {
            download.completeExceptionally(closedErr);
        }
        this.transport.close();
        if (this.ownedHttpClient != null) {
            this.ownedHttpClient.shutdownNow();
        }
        deleteQuietly(toDelete);
        if (this.ownedDeadlineScheduler != null) {
            this.ownedDeadlineScheduler.shutdownNow();
        }
    }

    public static String validateCommitSha(@Nullable String rawCommit) throws IOException {
        if (rawCommit == null || rawCommit.isBlank()) {
            throw new IOException("NEU commit SHA must not be blank");
        }
        String trimmed = rawCommit.trim();
        int len = trimmed.length();
        if (len < 7 || len > 64) {
            throw new IOException("Invalid NEU commit SHA length: " + trimmed);
        }
        for (int i = 0; i < len; i++) {
            char ch = trimmed.charAt(i);
            boolean hex = (ch >= '0' && ch <= '9')
                || (ch >= 'a' && ch <= 'f')
                || (ch >= 'A' && ch <= 'F');
            if (!hex) {
                throw new IOException("Invalid NEU commit SHA characters: " + trimmed);
            }
        }
        return trimmed;
    }

    private static <T> T awaitFlight(CompletableFuture<T> flight, String interruptMessage) throws IOException {
        try {
            return flight.get();
        } catch (InterruptedException err) {
            Thread.currentThread().interrupt();
            throw new IOException(interruptMessage, err);
        } catch (ExecutionException err) {
            throw toIoException(err.getCause() != null ? err.getCause() : err);
        }
    }

    private static IOException toIoException(Throwable err) {
        return err instanceof IOException ioErr ? ioErr : new IOException(err.getMessage(), err);
    }

    private static @Nullable String normalizeBlank(@Nullable String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static void deleteQuietly(@Nullable Path path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException err) {
            log.warn("Failed to delete temporary NEU archive {}", path, err);
        }
    }

    private static final class CachedArchive {

        final String commit;
        final Path zipPath;
        final Instant cachedAt;
        int activeReaders;
        boolean retired;

        private CachedArchive(String commit, Path zipPath, Instant cachedAt) {
            this.commit = commit;
            this.zipPath = zipPath;
            this.cachedAt = cachedAt;
        }
    }

    static final class HttpTransport implements Transport {

        private final HttpClient httpClient;
        private final URI commitUri;
        private final String archiveUriTemplate;
        private final ScheduledExecutorService deadlineScheduler;
        private final Duration commitBodyTimeout;
        private final Duration zipBodyTimeout;
        private final Set<Closeable> activeStreams = ConcurrentHashMap.newKeySet();
        private final AtomicBoolean closed = new AtomicBoolean();

        HttpTransport(
            HttpClient httpClient,
            URI commitUri,
            String archiveUriTemplate,
            ScheduledExecutorService deadlineScheduler,
            Duration commitBodyTimeout,
            Duration zipBodyTimeout
        ) {
            this.httpClient = httpClient;
            this.commitUri = commitUri;
            this.archiveUriTemplate = archiveUriTemplate;
            this.deadlineScheduler = deadlineScheduler;
            this.commitBodyTimeout = commitBodyTimeout;
            this.zipBodyTimeout = zipBodyTimeout;
        }

        @Override
        public CommitCheckResult fetchHeadCommit(@Nullable String ifNoneMatchEtag) throws IOException {
            if (this.closed.get()) {
                throw new IOException("NEU repository transport is closed");
            }
            var builder = HttpRequest.newBuilder(this.commitUri)
                .timeout(COMMIT_TIMEOUT)
                .header("Accept", "application/json")
                .header("Accept-Encoding", "gzip")
                .header("User-Agent", USER_AGENT);
            if (ifNoneMatchEtag != null && !ifNoneMatchEtag.isBlank()) {
                builder.header("If-None-Match", ifNoneMatchEtag);
            }

            try {
                var resp = this.httpClient.send(builder.GET().build(), HttpResponse.BodyHandlers.ofInputStream());
                try (var rawBody = resp.body()) {
                    this.trackStream(rawBody);
                    try {
                        String etag = resp.headers().firstValue("ETag").orElse(null);
                        if (resp.statusCode() == 304) {
                            return new CommitCheckResult.NotModified(etag);
                        }
                        if (resp.statusCode() != 200) {
                            throw new IOException("Failed to fetch NEU commit: HTTP " + resp.statusCode());
                        }
                        var deadline = BoundedHttpStreams.armBodyDeadline(
                            rawBody, this.commitBodyTimeout, this.deadlineScheduler);
                        try (
                            var stream = BoundedHttpStreams.openBounded(
                                rawBody, resp.headers(), DEFAULT_MAX_COMMIT_JSON_BYTES)
                        ) {
                            String body = readUtf8(stream);
                            checkFinished(deadline, this.closed.get(), "NEU commit metadata");
                            var root = GSON.fromJson(body, JsonObject.class);
                            if (root == null || !root.has("sha") || !root.get("sha").isJsonPrimitive()) {
                                throw new IOException("Invalid NEU commit response");
                            }
                            return new CommitCheckResult.Modified(root.get("sha").getAsString(), etag);
                        } catch (IOException | RuntimeException err) {
                            throw wrapBodyError(err, deadline, "NEU commit metadata");
                        } finally {
                            deadline.close();
                        }
                    } finally {
                        this.activeStreams.remove(rawBody);
                    }
                }
            } catch (InterruptedException err) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted while fetching NEU commit", err);
            }
        }

        @Override
        public void downloadArchive(String commit, Path destination, long maxBytes) throws IOException {
            if (this.closed.get()) {
                throw new IOException("NEU repository transport is closed");
            }
            var request = HttpRequest.newBuilder(URI.create(String.format(this.archiveUriTemplate, commit)))
                .timeout(ZIP_REQUEST_TIMEOUT)
                .header("Accept", "application/zip, application/octet-stream")
                .header("User-Agent", USER_AGENT)
                .GET()
                .build();

            try {
                var resp = this.httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
                try (var rawBody = resp.body()) {
                    this.trackStream(rawBody);
                    try {
                        if (resp.statusCode() != 200) {
                            throw new IOException("Failed to download NEU zip: HTTP " + resp.statusCode());
                        }
                        var deadline = BoundedHttpStreams.armBodyDeadline(
                            rawBody, this.zipBodyTimeout, this.deadlineScheduler);
                        try (
                            InputStream bounded = BoundedHttpStreams.openBoundedRaw(rawBody, maxBytes);
                            OutputStream out = Files.newOutputStream(destination)
                        ) {
                            bounded.transferTo(out);
                            checkFinished(deadline, this.closed.get(), "NEU archive zip");
                        } catch (IOException | RuntimeException err) {
                            throw wrapBodyError(err, deadline, "NEU archive zip");
                        } finally {
                            deadline.close();
                        }
                    } finally {
                        this.activeStreams.remove(rawBody);
                    }
                }
            } catch (InterruptedException err) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted while downloading NEU archive zip", err);
            }
        }

        private void trackStream(Closeable stream) throws IOException {
            this.activeStreams.add(stream);
            if (this.closed.get()) {
                this.activeStreams.remove(stream);
                throw new IOException("NEU repository transport is closed");
            }
        }

        @Override
        public void close() {
            if (!this.closed.compareAndSet(false, true)) {
                return;
            }
            for (var stream : List.copyOf(this.activeStreams)) {
                try {
                    stream.close();
                } catch (IOException _) {
                    // Best-effort abort of active response body during shutdown.
                }
            }
            this.activeStreams.clear();
        }

        private static String readUtf8(InputStream stream) throws IOException {
            var out = new ByteArrayOutputStream();
            stream.transferTo(out);
            return out.toString(StandardCharsets.UTF_8);
        }

        private static void checkFinished(
            BoundedHttpStreams.BodyDeadline deadline,
            boolean transportClosed,
            String label
        ) throws IOException {
            if (deadline.timedOut()) {
                throw new IOException("Timed out reading " + label + " after " + deadline.timeoutMs() + " ms");
            }
            if (transportClosed) {
                throw new IOException("NEU repository transport closed while reading " + label);
            }
        }

        private static IOException wrapBodyError(
            Throwable err,
            BoundedHttpStreams.BodyDeadline deadline,
            String label
        ) {
            if (deadline.timedOut()) {
                return new IOException("Timed out reading " + label + " after " + deadline.timeoutMs() + " ms", err);
            }
            return toIoException(err);
        }
    }
}
