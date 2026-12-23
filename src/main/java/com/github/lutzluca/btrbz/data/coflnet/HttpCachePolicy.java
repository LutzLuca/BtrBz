package com.github.lutzluca.btrbz.data.coflnet;

import java.net.http.HttpHeaders;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.Nullable;

/** Pure HTTP cache-expiry, Retry-After, backoff, and content-encoding policy shared across Coflnet endpoints. */
final class HttpCachePolicy {

    private HttpCachePolicy() {}

    static long retryDelayNanos(
        HttpHeaders headers,
        Instant checked,
        int attempts,
        long retryBaseNanos,
        Duration maxCooldown
    ) {
        String header = headers.firstValue("Retry-After").orElse(null);
        if (header != null && !header.isBlank()) {
            String trimmed = header.trim();
            long seconds = parseStrictNonNegativeLong(trimmed, -1L);
            if (seconds >= 0L) {
                return TimeUnit.SECONDS.toNanos(Math.min(maxCooldown.toSeconds(), seconds));
            }
            try {
                Instant retryAt = ZonedDateTime.parse(trimmed, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
                if (!retryAt.isAfter(checked)) {
                    return 0L;
                }
                Duration delta = Duration.between(checked, retryAt);
                return delta.compareTo(maxCooldown) > 0 ? maxCooldown.toNanos() : delta.toNanos();
            } catch (RuntimeException _) {
                // Fall back to exponential backoff for unparseable Retry-After headers.
            }
        }
        return backoffNanos(attempts, retryBaseNanos);
    }

    static long backoffNanos(int attempts, long retryBaseNanos) {
        if (retryBaseNanos <= 0L) {
            return 0L;
        }
        int shift = Math.clamp(attempts - 1, 0, 4);
        return retryBaseNanos << shift;
    }

    static @Nullable Instant cacheExpiry(
        HttpHeaders headers,
        Instant requestTime,
        Instant responseTime,
        long defaultTtlSeconds,
        long maxTtlSeconds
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

        long ttl = minMaxAge >= 0L ? minMaxAge : defaultTtlSeconds;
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
        long effective = Math.min(maxTtlSeconds, Math.max(0L, ttl - correctedAge));
        return effective > 0L ? responseTime.plusSeconds(effective) : null;
    }

    static boolean isGzipEncoded(HttpHeaders headers) {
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

    static long parseStrictNonNegativeLong(@Nullable String value, long fallback) {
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
}
