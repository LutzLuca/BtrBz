package com.github.lutzluca.btrbz.data.conversions;

import com.github.lutzluca.btrbz.data.BoundedHttpClient;
import com.github.lutzluca.btrbz.data.BoundedHttpClient.BodyPolicy;
import com.github.lutzluca.btrbz.data.BoundedHttpClient.RequestHandle;
import com.github.lutzluca.btrbz.data.BoundedHttpStreams;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.time.Duration;
import java.util.HashSet;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/** Fetches and streams the active Hypixel Bazaar product catalog with bounded gzip decoding. */
final class BazaarCatalogClient {

    private static final URI HYPIXEL_BAZAAR_URI = URI.create("https://api.hypixel.net/v2/skyblock/bazaar");
    private static final Duration JSON_REQUEST_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration JSON_BODY_TIMEOUT = Duration.ofSeconds(20);
    private static final long MAX_JSON_RESPONSE_BYTES = 32L * 1024 * 1024;
    private static final BodyPolicy CATALOG_BODY_POLICY = BodyPolicy.bodyTimeout(
        MAX_JSON_RESPONSE_BYTES, JSON_BODY_TIMEOUT, true);

    private BazaarCatalogClient() {}

    static BazaarMarketCatalog fetchBazaarCatalog(
        BoundedHttpClient httpClient,
        @Nullable RequestHandle handle
    ) throws ConversionRefreshException {
        try {
            var req = jsonRequest(HYPIXEL_BAZAAR_URI).GET().build();
            var catalog = httpClient.getJson(
                req, CATALOG_BODY_POLICY, handle, BazaarCatalogClient::parseBazaarCatalogStream);
            if (catalog.activeProductIds().isEmpty()) {
                throw new IOException("Hypixel Bazaar response contained no active products");
            }
            return catalog;
        } catch (IOException | RuntimeException err) {
            throw new ConversionRefreshException(
                ConversionRefreshException.Phase.HypixelBazaar, err.getMessage(), err);
        }
    }

    static HttpRequest.Builder jsonRequest(URI uri) {
        return baseRequest(uri).header("Accept-Encoding", "gzip");
    }

    static HttpRequest.Builder baseRequest(URI uri) {
        return HttpRequest
            .newBuilder(uri)
            .timeout(JSON_REQUEST_TIMEOUT)
            .header("Accept", "application/json")
            .header("User-Agent", "BtrBz conversion-index updater");
    }

    static BazaarMarketCatalog parseBazaarCatalogStream(JsonReader reader) throws IOException {
        if (reader.peek() != JsonToken.BEGIN_OBJECT) {
            throw new IOException("Invalid Hypixel Bazaar response");
        }
        BazaarMarketCatalog catalog = null;
        reader.beginObject();
        while (reader.hasNext()) {
            String key = reader.nextName();
            if ("products".equals(key)) {
                if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                    throw new IOException("Invalid Hypixel Bazaar response");
                }
                catalog = parseBazaarProductsStream(reader);
            } else {
                reader.skipValue();
            }
        }
        reader.endObject();
        if (reader.peek() != JsonToken.END_DOCUMENT) {
            throw new IOException("Trailing JSON content in Hypixel Bazaar response");
        }
        if (catalog == null) {
            throw new IOException("Invalid Hypixel Bazaar response");
        }
        return catalog;
    }

    private static BazaarMarketCatalog parseBazaarProductsStream(JsonReader reader) throws IOException {
        var active = new HashSet<String>();
        var liveOrders = new HashSet<String>();
        var skippedInactive = 0;

        reader.beginObject();
        while (reader.hasNext()) {
            String productId = reader.nextName();
            if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                reader.skipValue();
                active.add(productId);
                continue;
            }

            boolean hasBuySummary = false;
            boolean hasSellSummary = false;
            boolean hasQuickStatus = false;
            int zeroFieldsMask = 0;
            boolean hasPositiveLiveMetric = false;

            reader.beginObject();
            while (reader.hasNext()) {
                String field = reader.nextName();
                switch (field) {
                    case "buy_summary" -> hasBuySummary = readHasSummaryObjects(reader);
                    case "sell_summary" -> hasSellSummary = readHasSummaryObjects(reader);
                    case "quick_status" -> {
                        if (reader.peek() == JsonToken.BEGIN_OBJECT) {
                            hasQuickStatus = true;
                            reader.beginObject();
                            while (reader.hasNext()) {
                                String qsField = reader.nextName();
                                int bit = quickStatusBit(qsField);
                                if (bit >= 0 && reader.peek() == JsonToken.NUMBER) {
                                    double value = reader.nextDouble();
                                    if (value == 0.0) {
                                        zeroFieldsMask |= (1 << bit);
                                    } else if (Double.isFinite(value) && value > 0.0 && isLiveMetricBit(bit)) {
                                        hasPositiveLiveMetric = true;
                                    }
                                } else {
                                    reader.skipValue();
                                }
                            }
                            reader.endObject();
                        } else {
                            reader.skipValue();
                        }
                    }
                    default -> reader.skipValue();
                }
            }
            reader.endObject();

            boolean hasSummary = hasBuySummary || hasSellSummary;
            boolean inactive = !hasSummary && hasQuickStatus && zeroFieldsMask == 0xFF;
            if (inactive) {
                skippedInactive++;
                continue;
            }

            active.add(productId);
            if (hasSummary || (hasQuickStatus && hasPositiveLiveMetric)) {
                liveOrders.add(productId);
            }
        }
        reader.endObject();
        return new BazaarMarketCatalog(Set.copyOf(active), Set.copyOf(liveOrders), skippedInactive);
    }

    private static boolean readHasSummaryObjects(JsonReader reader) throws IOException {
        if (reader.peek() != JsonToken.BEGIN_ARRAY) {
            reader.skipValue();
            return false;
        }
        boolean found = false;
        reader.beginArray();
        while (reader.hasNext()) {
            if (reader.peek() == JsonToken.BEGIN_OBJECT) {
                found = true;
            }
            reader.skipValue();
        }
        reader.endArray();
        return found;
    }

    private static int quickStatusBit(String field) {
        return switch (field) {
            case "sellPrice" -> 0;
            case "sellVolume" -> 1;
            case "sellMovingWeek" -> 2;
            case "sellOrders" -> 3;
            case "buyPrice" -> 4;
            case "buyVolume" -> 5;
            case "buyMovingWeek" -> 6;
            case "buyOrders" -> 7;
            default -> -1;
        };
    }

    private static boolean isLiveMetricBit(int bit) {
        return bit == 1 || bit == 3 || bit == 5 || bit == 7;
    }

    static InputStream openBoundedResponseStream(
        InputStream raw,
        HttpHeaders headers,
        long limit
    ) throws IOException {
        return BoundedHttpStreams.openBounded(raw, headers, limit);
    }

    record BazaarMarketCatalog(
        Set<String> activeProductIds,
        Set<String> liveOrderProductIds,
        int skippedInactiveCount
    ) {}
}
