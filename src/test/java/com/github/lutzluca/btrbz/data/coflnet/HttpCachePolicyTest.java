package com.github.lutzluca.btrbz.data.coflnet;

import java.net.http.HttpHeaders;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("HttpCachePolicy")
final class HttpCachePolicyTest {

    @Test
    void computesCacheExpiryWithAgeDateAndDirectives() {
        var req = Instant.parse("2026-01-01T12:00:00Z");
        var resp = Instant.parse("2026-01-01T12:00:02Z");

        // Default TTL minus response delay (60 - 2 = 58s).
        Assertions.assertEquals(
            resp.plusSeconds(58),
            HttpCachePolicy.cacheExpiry(headers(Map.of()), req, resp, 60, 86_400));

        // Takes minimum max-age across headers and subtracts Age + responseDelay.
        var combined = headers(Map.of(
            "Cache-Control", List.of("public, max-age=120", "max-age=\"90\", ext=\"max-age=1\""),
            "Age", List.of("10")));
        Assertions.assertEquals(
            resp.plusSeconds(78),
            HttpCachePolicy.cacheExpiry(combined, req, resp, 60, 86_400));

        // no-store / no-cache disable caching immediately.
        Assertions.assertNull(HttpCachePolicy.cacheExpiry(
            headers(Map.of("Cache-Control", List.of("max-age=120, no-store"))), req, resp, 60, 86_400));
        Assertions.assertNull(HttpCachePolicy.cacheExpiry(
            headers(Map.of("Cache-Control", List.of("no-cache"))), req, resp, 60, 86_400));
    }

    @Test
    void resolvesRetryAfterSecondsDatesCapsAndExponentialBackoff() {
        var checked = Instant.parse("2026-01-01T12:00:00Z");
        long base = TimeUnit.SECONDS.toNanos(2);
        var cap = Duration.ofHours(1);

        Assertions.assertEquals(
            TimeUnit.SECONDS.toNanos(15),
            HttpCachePolicy.retryDelayNanos(headers(Map.of("Retry-After", List.of("15"))), checked, 1, base, cap));
        Assertions.assertEquals(
            cap.toNanos(),
            HttpCachePolicy.retryDelayNanos(headers(Map.of("Retry-After", List.of("99999"))), checked, 1, base, cap));
        Assertions.assertEquals(
            TimeUnit.SECONDS.toNanos(30),
            HttpCachePolicy.retryDelayNanos(
                headers(Map.of("Retry-After", List.of("Thu, 01 Jan 2026 12:00:30 GMT"))),
                checked, 1, base, cap));
        Assertions.assertEquals(
            TimeUnit.SECONDS.toNanos(4),
            HttpCachePolicy.retryDelayNanos(headers(Map.of("Retry-After", List.of("invalid"))), checked, 2, base, cap));
    }

    @Test
    void detectsGzipAndXGzipAcrossMultipleEncodingTokens() {
        Assertions.assertTrue(HttpCachePolicy.isGzipEncoded(headers(Map.of("Content-Encoding", List.of("gzip")))));
        Assertions.assertTrue(
            HttpCachePolicy.isGzipEncoded(headers(Map.of("Content-Encoding", List.of("br, X-GZIP")))));
        Assertions.assertFalse(HttpCachePolicy.isGzipEncoded(headers(Map.of("Content-Encoding", List.of("deflate")))));
    }

    private static HttpHeaders headers(Map<String, List<String>> map) {
        return HttpHeaders.of(map, (_, _) -> true);
    }
}
