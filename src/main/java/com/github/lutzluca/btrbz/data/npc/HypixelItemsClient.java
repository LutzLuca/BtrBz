package com.github.lutzluca.btrbz.data.npc;

import com.github.lutzluca.btrbz.data.BoundedHttpStreams;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Streams and parses Hypixel /v2/resources/skyblock/items with bounded gzip decoding. */
public final class HypixelItemsClient {

    public static final URI DEFAULT_URI = URI.create("https://api.hypixel.net/v2/resources/skyblock/items");
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration BODY_READ_TIMEOUT = Duration.ofSeconds(20);
    private static final long MAX_RESPONSE_BYTES = 32L * 1024 * 1024;
    private static final ScheduledExecutorService BODY_TIMEOUT_SCHEDULER = createBodyTimeoutScheduler();

    private HypixelItemsClient() {}

    private static ScheduledExecutorService createBodyTimeoutScheduler() {
        var scheduler = new ScheduledThreadPoolExecutor(1, runnable -> {
            var thread = new Thread(runnable, "btrbz-http-body-timeout");
            thread.setDaemon(true);
            return thread;
        });
        scheduler.setRemoveOnCancelPolicy(true);
        return scheduler;
    }

    public static NpcItemCatalog fetch(HttpClient client, URI uri, Instant fetchedAt) throws IOException {
        return fetch(client, uri, fetchedAt, BODY_READ_TIMEOUT, BODY_TIMEOUT_SCHEDULER);
    }

    static NpcItemCatalog fetch(
        HttpClient client,
        URI uri,
        Instant fetchedAt,
        Duration bodyReadTimeout,
        ScheduledExecutorService timeoutScheduler
    ) throws IOException {
        var request = HttpRequest.newBuilder(uri)
            .timeout(REQUEST_TIMEOUT)
            .header("Accept", "application/json")
            .header("Accept-Encoding", "gzip")
            .header("User-Agent", "BtrBz npc-items updater")
            .GET()
            .build();
        try {
            var response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (var rawBody = response.body()) {
                if (response.statusCode() != 200) {
                    throw new IOException("Hypixel items request failed with HTTP " + response.statusCode());
                }
                var timedOut = new AtomicBoolean();
                ScheduledFuture<?> deadline = timeoutScheduler.schedule(() -> {
                    timedOut.set(true);
                    try {
                        rawBody.close();
                    } catch (IOException _) {
                        // Best-effort abort of stalled response body.
                    }
                }, Math.max(1L, bodyReadTimeout.toMillis()), TimeUnit.MILLISECONDS);
                try (
                    var stream = BoundedHttpStreams.openBounded(rawBody, response.headers(), MAX_RESPONSE_BYTES);
                    var reader = new JsonReader(new InputStreamReader(stream, StandardCharsets.UTF_8))
                ) {
                    return parseStream(reader, fetchedAt);
                } catch (IOException | RuntimeException err) {
                    if (timedOut.get()) {
                        throw new IOException(
                            "Timed out reading Hypixel SkyBlock items response body after "
                                + bodyReadTimeout.toMillis() + " ms",
                            err);
                    }
                    throw err;
                } finally {
                    deadline.cancel(false);
                }
            }
        } catch (InterruptedException err) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while fetching Hypixel SkyBlock items", err);
        }
    }

    public static NpcItemCatalog parseStream(JsonReader reader, Instant fetchedAt) throws IOException {
        if (reader.peek() != JsonToken.BEGIN_OBJECT) {
            throw new IOException("Invalid Hypixel items response");
        }
        boolean success = false;
        long lastUpdated = 0L;
        var items = new LinkedHashMap<String, NpcItemMetadata>();

        reader.beginObject();
        while (reader.hasNext()) {
            String field = reader.nextName();
            switch (field) {
                case "success" -> {
                    if (reader.peek() == JsonToken.BOOLEAN) {
                        success = reader.nextBoolean();
                    } else {
                        reader.skipValue();
                    }
                }
                case "lastUpdated" -> {
                    if (reader.peek() == JsonToken.NUMBER) {
                        lastUpdated = reader.nextLong();
                    } else {
                        reader.skipValue();
                    }
                }
                case "items" -> {
                    if (reader.peek() == JsonToken.BEGIN_ARRAY) {
                        parseItemsArray(reader, items);
                    } else {
                        reader.skipValue();
                    }
                }
                default -> reader.skipValue();
            }
        }
        reader.endObject();
        if (reader.peek() != JsonToken.END_DOCUMENT) {
            throw new IOException("Unexpected trailing content in Hypixel items response");
        }

        if (!success) {
            throw new IOException("Hypixel items response reported success=false");
        }
        if (items.isEmpty()) {
            throw new IOException("Hypixel items response contained no items");
        }
        return new NpcItemCatalog(lastUpdated, fetchedAt, items);
    }

    private static void parseItemsArray(
        JsonReader reader,
        Map<String, NpcItemMetadata> out
    ) throws IOException {
        reader.beginArray();
        while (reader.hasNext()) {
            if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                reader.skipValue();
                continue;
            }
            var parsed = parseItemObject(reader);
            if (parsed != null) {
                out.put(parsed.id(), parsed);
            }
        }
        reader.endArray();
    }

    private static NpcItemMetadata parseItemObject(JsonReader reader) throws IOException {
        String id = null;
        String name = null;
        Double npcSellPrice = null;
        String category = null;
        String tier = null;
        String soulbound = null;
        String museumCategory = null;
        Set<String> armorSets = Set.of();

        reader.beginObject();
        while (reader.hasNext()) {
            String key = reader.nextName();
            switch (key) {
                case "id" -> id = readNullableString(reader);
                case "name" -> name = readNullableString(reader);
                case "npc_sell_price" -> {
                    if (reader.peek() == JsonToken.NUMBER) {
                        double value = reader.nextDouble();
                        if (Double.isFinite(value) && value > 0.0) {
                            npcSellPrice = value;
                        }
                    } else {
                        reader.skipValue();
                    }
                }
                case "category" -> category = readNullableString(reader);
                case "tier" -> tier = readNullableString(reader);
                case "soulbound" -> soulbound = readNullableString(reader);
                case "museum_data" -> {
                    if (reader.peek() == JsonToken.BEGIN_OBJECT) {
                        var parsedMuseum = parseMuseumData(reader);
                        museumCategory = parsedMuseum.category();
                        armorSets = parsedMuseum.armorSets();
                    } else {
                        reader.skipValue();
                    }
                }
                default -> reader.skipValue();
            }
        }
        reader.endObject();

        if (id == null || id.isBlank()) {
            return null;
        }
        return new NpcItemMetadata(id, name, npcSellPrice, category, tier, soulbound, museumCategory, armorSets);
    }

    private static MuseumFields parseMuseumData(JsonReader reader) throws IOException {
        String category = null;
        var sets = new LinkedHashSet<String>();
        reader.beginObject();
        while (reader.hasNext()) {
            String key = reader.nextName();
            switch (key) {
                case "category" -> category = readNullableString(reader);
                case "armor_set_donation_xp" -> {
                    if (reader.peek() == JsonToken.BEGIN_OBJECT) {
                        reader.beginObject();
                        while (reader.hasNext()) {
                            String setId = reader.nextName();
                            reader.skipValue();
                            if (setId != null && !setId.isBlank()) {
                                sets.add(setId.trim());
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
        return new MuseumFields(category, sets.isEmpty() ? Set.of() : Set.copyOf(sets));
    }

    private static String readNullableString(JsonReader reader) throws IOException {
        if (reader.peek() == JsonToken.STRING) {
            return reader.nextString();
        }
        reader.skipValue();
        return null;
    }

    private record MuseumFields(String category, Set<String> armorSets) {}
}
