package com.github.lutzluca.btrbz.data;

import com.github.lutzluca.btrbz.data.BazaarData.BazaarProduct;
import com.github.lutzluca.btrbz.data.BazaarData.MarketSnapshot;
import com.github.lutzluca.btrbz.data.BazaarData.OrderSummary;
import com.github.lutzluca.btrbz.data.BazaarData.ProductActivity;
import com.github.lutzluca.btrbz.data.BazaarData.SideActivity;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** Streaming JsonReader parser for Hypixel /v2/skyblock/bazaar responses. */
final class BazaarMarketParser {

    static final int MAX_PRODUCTS = 16_384;
    static final int MAX_SUMMARIES_PER_SIDE = 128;
    static final int MAX_TOTAL_SUMMARIES = 500_000;

    private BazaarMarketParser() {}

    record ParsedMarketReply(long lastUpdated, MarketSnapshot snapshot) {}

    static ParsedMarketReply parseReply(JsonReader reader) throws IOException {
        if (reader.peek() != JsonToken.BEGIN_OBJECT) {
            throw new IOException("Invalid Hypixel Bazaar response");
        }
        boolean seenSuccess = false;
        boolean success = false;
        boolean seenLastUpdated = false;
        long lastUpdated = -1L;
        Map<String, BazaarProduct> products = null;

        reader.beginObject();
        while (reader.hasNext()) {
            String field = reader.nextName();
            switch (field) {
                case "success" -> {
                    if (seenSuccess) {
                        throw new IOException("Duplicate 'success' field in Hypixel Bazaar response");
                    }
                    seenSuccess = true;
                    if (reader.peek() == JsonToken.BOOLEAN) {
                        success = reader.nextBoolean();
                    } else {
                        reader.skipValue();
                    }
                }
                case "lastUpdated" -> {
                    if (seenLastUpdated) {
                        throw new IOException("Duplicate 'lastUpdated' field in Hypixel Bazaar response");
                    }
                    seenLastUpdated = true;
                    if (reader.peek() == JsonToken.NUMBER) {
                        lastUpdated = reader.nextLong();
                    } else {
                        reader.skipValue();
                    }
                }
                case "products" -> {
                    if (products != null) {
                        throw new IOException("Duplicate 'products' field in Hypixel Bazaar response");
                    }
                    products = parseProductsObject(reader);
                }
                default -> reader.skipValue();
            }
        }
        reader.endObject();
        if (reader.peek() != JsonToken.END_DOCUMENT) {
            throw new IOException("Trailing JSON content in Hypixel Bazaar response");
        }
        if (!success) {
            throw new IOException("Hypixel Bazaar response reported success=false");
        }
        if (lastUpdated <= 0L) {
            throw new IOException("Hypixel Bazaar response missing valid lastUpdated timestamp");
        }
        if (products == null || products.isEmpty()) {
            throw new IOException("Hypixel Bazaar response contained no products");
        }
        return new ParsedMarketReply(
            lastUpdated,
            MarketSnapshot.fromTrustedProducts(products, Instant.ofEpochMilli(lastUpdated)));
    }

    static Map<String, BazaarProduct> parseProductsObject(JsonReader reader) throws IOException {
        if (reader.peek() != JsonToken.BEGIN_OBJECT) {
            throw new IOException("Invalid 'products' object in Hypixel Bazaar response");
        }
        var products = LinkedHashMap.<String, BazaarProduct>newLinkedHashMap(2560);
        var summaryScratch = new ArrayList<OrderSummary>(32);
        int totalSummaries = 0;

        reader.beginObject();
        while (reader.hasNext()) {
            String productId = reader.nextName();
            if (products.size() >= MAX_PRODUCTS) {
                throw new IOException("Hypixel Bazaar response exceeded maximum product count of " + MAX_PRODUCTS);
            }
            if (products.containsKey(productId)) {
                throw new IOException("Duplicate product key in Hypixel Bazaar response: " + productId);
            }
            if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                throw new IOException("Invalid product entry in Hypixel Bazaar response for " + productId);
            }
            var parsed = parseProductObject(reader, summaryScratch, totalSummaries);
            totalSummaries = parsed.totalSummaries();
            products.put(productId, parsed.product());
        }
        reader.endObject();
        return products;
    }

    private static ParsedProduct parseProductObject(
        JsonReader reader,
        List<OrderSummary> summaryScratch,
        int runningTotalSummaries
    ) throws IOException {
        boolean seenSellSummary = false;
        boolean seenBuySummary = false;
        boolean seenQuickStatus = false;
        List<OrderSummary> buyOrders = List.of();
        List<OrderSummary> sellOffers = List.of();
        @Nullable
        ProductActivity activity = null;
        int totalSummaries = runningTotalSummaries;

        reader.beginObject();
        while (reader.hasNext()) {
            String field = reader.nextName();
            switch (field) {
                case "sell_summary" -> {
                    if (seenSellSummary) {
                        throw new IOException("Duplicate 'sell_summary' field in Bazaar product");
                    }
                    seenSellSummary = true;
                    // Hypixel action-based naming: sell_summary contains open buy orders.
                    buyOrders = parseSummaryList(reader, summaryScratch, totalSummaries);
                    totalSummaries += buyOrders.size();
                }
                case "buy_summary" -> {
                    if (seenBuySummary) {
                        throw new IOException("Duplicate 'buy_summary' field in Bazaar product");
                    }
                    seenBuySummary = true;
                    // Hypixel action-based naming: buy_summary contains open sell offers.
                    sellOffers = parseSummaryList(reader, summaryScratch, totalSummaries);
                    totalSummaries += sellOffers.size();
                }
                case "quick_status" -> {
                    if (seenQuickStatus) {
                        throw new IOException("Duplicate 'quick_status' field in Bazaar product");
                    }
                    seenQuickStatus = true;
                    activity = parseQuickStatus(reader);
                }
                default -> reader.skipValue();
            }
        }
        reader.endObject();
        return new ParsedProduct(new BazaarProduct(buyOrders, sellOffers, activity), totalSummaries);
    }

    private static List<OrderSummary> parseSummaryList(
        JsonReader reader,
        List<OrderSummary> scratch,
        int runningTotalSummaries
    ) throws IOException {
        JsonToken token = reader.peek();
        if (token == JsonToken.NULL) {
            reader.nextNull();
            return List.of();
        }
        if (token != JsonToken.BEGIN_ARRAY) {
            throw new IOException("Expected summary array in Hypixel Bazaar response");
        }
        scratch.clear();
        reader.beginArray();
        while (reader.hasNext()) {
            if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                throw new IOException("Expected summary object in Hypixel Bazaar response");
            }
            if (scratch.size() >= MAX_SUMMARIES_PER_SIDE) {
                throw new IOException(
                    "Hypixel Bazaar product exceeded maximum summaries per side of " + MAX_SUMMARIES_PER_SIDE);
            }
            if (runningTotalSummaries + scratch.size() >= MAX_TOTAL_SUMMARIES) {
                throw new IOException(
                    "Hypixel Bazaar response exceeded maximum aggregate summaries of " + MAX_TOTAL_SUMMARIES);
            }
            scratch.add(parseSummaryObject(reader));
        }
        reader.endArray();
        return scratch.isEmpty() ? List.of() : List.copyOf(scratch);
    }

    private static OrderSummary parseSummaryObject(JsonReader reader) throws IOException {
        double pricePerUnit = 0.0;
        long amount = 0L;
        long orders = 0L;

        reader.beginObject();
        while (reader.hasNext()) {
            String field = reader.nextName();
            switch (field) {
                case "pricePerUnit" -> pricePerUnit = readDoubleAllowingQuotedNonFinite(reader);
                case "amount" -> amount = readLongOrDefault(reader);
                case "orders" -> orders = readLongOrDefault(reader);
                default -> reader.skipValue();
            }
        }
        reader.endObject();
        return new OrderSummary(pricePerUnit, amount, orders);
    }

    private static @Nullable ProductActivity parseQuickStatus(JsonReader reader) throws IOException {
        JsonToken token = reader.peek();
        if (token == JsonToken.NULL) {
            reader.nextNull();
            return null;
        }
        if (token != JsonToken.BEGIN_OBJECT) {
            throw new IOException("Expected quick_status object in Hypixel Bazaar response");
        }
        long sellOrders = 0L;
        long sellVolume = 0L;
        long sellMovingWeek = 0L;
        long buyOrders = 0L;
        long buyVolume = 0L;
        long buyMovingWeek = 0L;

        reader.beginObject();
        while (reader.hasNext()) {
            String field = reader.nextName();
            switch (field) {
                case "sellOrders" -> sellOrders = readLongOrDefault(reader);
                case "sellVolume" -> sellVolume = readLongOrDefault(reader);
                case "sellMovingWeek" -> sellMovingWeek = readLongOrDefault(reader);
                case "buyOrders" -> buyOrders = readLongOrDefault(reader);
                case "buyVolume" -> buyVolume = readLongOrDefault(reader);
                case "buyMovingWeek" -> buyMovingWeek = readLongOrDefault(reader);
                default -> reader.skipValue();
            }
        }
        reader.endObject();
        // Match Hypixel action-based naming to player order sides:
        // sell* describes open buy orders, buy* describes open sell offers.
        return new ProductActivity(
            new SideActivity(sellOrders, sellVolume, sellMovingWeek),
            new SideActivity(buyOrders, buyVolume, buyMovingWeek));
    }

    private static double readDoubleAllowingQuotedNonFinite(JsonReader reader) throws IOException {
        JsonToken token = reader.peek();
        if (token == JsonToken.NUMBER) {
            return reader.nextDouble();
        }
        if (token == JsonToken.STRING) {
            String raw = reader.nextString();
            return switch (raw) {
                case "NaN" -> Double.NaN;
                case "Infinity" -> Double.POSITIVE_INFINITY;
                case "-Infinity" -> Double.NEGATIVE_INFINITY;
                default -> {
                    try {
                        yield Double.parseDouble(raw);
                    } catch (NumberFormatException err) {
                        throw new IOException("Invalid numeric string in Bazaar summary: " + raw, err);
                    }
                }
            };
        }
        if (token == JsonToken.NULL) {
            reader.nextNull();
            return 0.0;
        }
        throw new IOException("Expected numeric pricePerUnit in Bazaar summary, found " + token);
    }

    private static long readLongOrDefault(JsonReader reader) throws IOException {
        JsonToken token = reader.peek();
        if (token == JsonToken.NUMBER) {
            return reader.nextLong();
        }
        if (token == JsonToken.NULL) {
            reader.nextNull();
            return 0L;
        }
        throw new IOException("Expected integer field in Bazaar response, found " + token);
    }

    private record ParsedProduct(BazaarProduct product, int totalSummaries) {}
}
