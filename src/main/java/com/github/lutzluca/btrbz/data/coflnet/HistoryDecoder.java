package com.github.lutzluca.btrbz.data.coflnet;

import com.github.lutzluca.btrbz.data.coflnet.CoflnetTransport.RawResponse;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;
import org.jetbrains.annotations.Nullable;

/** Streaming JSON decoder and input validation for Coflnet Bazaar history endpoints. */
final class HistoryDecoder {

    private static final int MAX_PARSED_ROWS = 100_000;

    private static final DateTimeFormatter SLASH_OFFSET = DateTimeFormatter.ofPattern(
        "M/d/uuuu HH:mm:ss XXX", Locale.ROOT).withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter SLASH_LOCAL = DateTimeFormatter.ofPattern(
        "M/d/uuuu HH:mm:ss", Locale.ROOT).withResolverStyle(ResolverStyle.STRICT);

    private HistoryDecoder() {}

    static HistoryResponse decode(RawResponse raw, HistorySource source, URI uri) {
        if (raw.statusCode() == 204) {
            return new HistoryResponse(List.of(), raw.checkedAt(), null, null, source);
        }
        return parseHistory(raw.body(), source, raw.checkedAt(), uri);
    }

    static boolean isValidProductId(@Nullable String productId) {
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

    private static HistoryResponse parseHistory(
        byte[] bytes,
        HistorySource source,
        Instant checked,
        URI uri
    ) {
        if (bytes == null || bytes.length == 0) {
            throw new CoflnetException(
                CoflnetException.Kind.PARSING, uri, 200, "Empty response body from Coflnet", null);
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
                throw new CoflnetException(
                    CoflnetException.Kind.PARSING, uri, 200, "Expected JSON array from Coflnet", null);
            }
            reader.beginArray();
            while (reader.hasNext()) {
                totalElements++;
                if (totalElements > MAX_PARSED_ROWS) {
                    throw new CoflnetException(
                        CoflnetException.Kind.BODY_LIMIT, uri, 200, "Response exceeds maximum row limit", null);
                }
                if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                    reader.skipValue();
                    continue;
                }
                HistoryPoint point = readPoint(reader);
                if (point != null) {
                    points.merge(point.timestamp(), point, HistoryDecoder::mergePoints);
                }
            }
            reader.endArray();
            if (reader.peek() != JsonToken.END_DOCUMENT) {
                throw new CoflnetException(
                    CoflnetException.Kind.PARSING, uri, 200, "Unexpected trailing JSON data", null);
            }
        } catch (CoflnetException exception) {
            throw exception;
        } catch (IOException | RuntimeException exception) {
            throw new CoflnetException(
                CoflnetException.Kind.PARSING, uri, 200, "Invalid Coflnet JSON response", exception);
        }

        if (totalElements > 0 && points.isEmpty()) {
            throw new CoflnetException(
                CoflnetException.Kind.PARSING, uri, 200, "Coflnet response contained no valid history samples", null);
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
}
