package com.github.lutzluca.btrbz.data;

import com.github.lutzluca.btrbz.data.BazaarData.BazaarProduct;
import com.github.lutzluca.btrbz.data.BazaarData.MarketSnapshot;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.net.http.HttpClient;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;
import org.jspecify.annotations.Nullable;

/** Shared test helpers for constructing MarketSnapshots and test-scoped BoundedHttpClient instances. */
public final class BazaarTestFixtures {

    private BazaarTestFixtures() {}

    public static BoundedHttpClient boundedHttpClient(HttpClient httpClient, ScheduledExecutorService deadlines) {
        return new BoundedHttpClient(httpClient, deadlines, false, false);
    }

    public static MarketSnapshot snapshotFromJson(String json) {
        return snapshotFromJson(json, null);
    }

    public static MarketSnapshot snapshotFromJson(String json, @Nullable Instant sourceUpdatedAt) {
        return MarketSnapshot.fromProducts(productsFromJson(json), sourceUpdatedAt);
    }

    public static Map<String, BazaarProduct> productsFromJson(String json) {
        try (var reader = new JsonReader(new StringReader(json))) {
            if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                throw new IOException("Expected root JSON object");
            }
            Map<String, BazaarProduct> products = Map.of();
            reader.beginObject();
            while (reader.hasNext()) {
                String name = reader.nextName();
                if ("products".equals(name)) {
                    products = BazaarMarketParser.parseProductsObject(reader);
                } else {
                    reader.skipValue();
                }
            }
            reader.endObject();
            return products;
        } catch (IOException err) {
            throw new UncheckedIOException(err);
        }
    }
}
