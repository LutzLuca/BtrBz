package com.github.lutzluca.btrbz.data.conversions;

import com.github.lutzluca.btrbz.utils.Utils;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import lombok.extern.slf4j.Slf4j;

@Slf4j
final class RemoteNeuConversionIndexBuilder {

    private static final Gson GSON = new Gson();
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration JSON_REQUEST_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration ZIP_REQUEST_TIMEOUT = Duration.ofSeconds(60);
    private static final int LOG_SAMPLE_LIMIT = Integer.getInteger("btrbz.conversions.logSampleLimit", 0);
    private static final int MAX_ROMAN_LEVEL = 3999;
    private static final long MAX_JSON_RESPONSE_BYTES = 32L * 1024 * 1024;
    static final int BASELINE_ITEM_DATA_VERSION = 4903;
    static final int BUILDER_VERSION = 6;
    private static final HttpClient HTTP_CLIENT = HttpClient
        .newBuilder()
        .connectTimeout(CONNECT_TIMEOUT)
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build();

    private static final URI HYPIXEL_BAZAAR_URI = URI.create("https://api.hypixel.net/v2/skyblock/bazaar");
    private static final URI NEU_COMMIT_URI = URI.create(
        "https://api.github.com/repos/NotEnoughUpdates/NotEnoughUpdates-REPO/commits/master");
    private static final String NEU_ZIP_URL = "https://github.com/NotEnoughUpdates/NotEnoughUpdates-"
        + "REPO/archive/%s.zip";

    // Explicit overrides for active Bazaar product ids that cannot be matched via direct NEU items,
    // constants/bazaarstocks.json, colon-to-hyphen normalization, or ENCHANTMENT_<NAME>_<LVL> -> <NAME>;<LVL>.
    private static final Map<String, String> STATIC_NEU_ALIASES = Map.of();

    private RemoteNeuConversionIndexBuilder() {}

    record BuildResult(ConversionIndex index, boolean changed) {}

    static BuildResult build(ConversionIndex current) throws ConversionRefreshException {
        return build(current, BASELINE_ITEM_DATA_VERSION, false);
    }

    static BuildResult build(ConversionIndex current, boolean allowPartial) throws ConversionRefreshException {
        return build(current, BASELINE_ITEM_DATA_VERSION, allowPartial);
    }

    static BuildResult build(ConversionIndex current, int maxDataVersion) throws ConversionRefreshException {
        return build(current, maxDataVersion, false);
    }

    static BuildResult build(
        ConversionIndex current,
        int maxDataVersion,
        boolean allowPartial
    ) throws ConversionRefreshException {
        log.debug(
            "Checking remote Bazaar/NEU conversion sources (builderVersion={}, maxDataVersion={})",
            BUILDER_VERSION,
            maxDataVersion);
        var catalog = fetchBazaarCatalog();
        var productIds = catalog.activeProductIds();
        log.debug(
            "Fetched {} active product ids from the Hypixel Bazaar API (skipped {} inactive)",
            productIds.size(),
            catalog.skippedInactiveCount());
        var neuCommit = fetchNeuCommit();
        log.debug("Resolved NEU repository head commit {}", neuCommit);
        var canReuseEntries = shouldReuseNeuEntries(current, neuCommit, productIds, catalog.liveOrderProductIds());
        if (canReuseEntries) {
            var reusedProducts = reusableEntries(current, productIds);
            var prunedReused = pruneStaleDuplicateNames(reusedProducts, catalog.liveOrderProductIds());
            var nextPruned = combineRetainedPruned(current.prunedProductIds(), productIds, prunedReused);
            if (reusedProducts.keySet().equals(current.products().keySet())
                && nextPruned.equals(current.prunedProductIds())) {
                long overlays = current.products().values().stream().filter(entry -> entry.itemStack() != null).count();
                long legacy = current.products().values().stream()
                    .filter(entry -> entry.legacyItemStack() != null)
                    .count();
                log.debug(
                    "NEU commit and Bazaar product list unchanged; keeping current conversion index "
                        + "with {} products (overlays={}, legacy={})",
                    current.size(),
                    overlays,
                    legacy);
                return new BuildResult(current, false);
            }

            if (!prunedReused.isEmpty()) {
                log.info(
                    "Pruned {} stale duplicate Bazaar conversion entries from reused index: {}",
                    prunedReused.size(),
                    prunedReused);
            }
            var index = new ConversionIndex(
                ConversionIndex.SCHEMA_VERSION,
                BUILDER_VERSION,
                Instant.now().toString(),
                neuCommit,
                reusedProducts,
                Set.of(),
                nextPruned);
            return new BuildResult(index, true);
        }

        log.info(
            "Rebuilding Bazaar conversion index (products={}, reuseEntries=false, neuCommit={}, maxDataVersion={})",
            productIds.size(),
            neuCommit,
            maxDataVersion);

        var products = fetchNeuEntries(neuCommit, productIds, maxDataVersion);

        var prunedDuplicates = pruneStaleDuplicateNames(products, catalog.liveOrderProductIds());
        var expectedProductIds = prunedDuplicates.isEmpty()
            ? productIds
            : subtract(productIds, prunedDuplicates);
        if (!prunedDuplicates.isEmpty()) {
            log.info(
                "Pruned {} stale duplicate Bazaar conversion entries shadowed by live products: {}",
                prunedDuplicates.size(),
                prunedDuplicates);
        }

        var missingProductIds = validateCompleteIndex(expectedProductIds, products, allowPartial);
        var carriedForwardCount = carryForwardMissingEntries(current, products, missingProductIds);
        if (carriedForwardCount > 0) {
            log.warn(
                "Carried forward {} stale conversion entries from the active index; they remain marked as missing",
                carriedForwardCount);
        }

        var index = new ConversionIndex(
            ConversionIndex.SCHEMA_VERSION,
            BUILDER_VERSION,
            Instant.now().toString(),
            neuCommit,
            products,
            missingProductIds,
            prunedDuplicates);
        var counts = index.sourceCounts();
        long overlays = index.products().values().stream().filter(entry -> entry.itemStack() != null).count();
        long legacy = index.products().values().stream().filter(entry -> entry.legacyItemStack() != null).count();
        long covered = index.products().values().stream()
            .filter(entry -> entry.itemStack() != null || entry.legacyItemStack() != null)
            .count();
        log.info(
            "Built Bazaar conversion index from {} products: neu={}, derived={}, missing={}, overlays={}, "
                + "legacy={}, stackCoverage={}/{}, neuCommit={}",
            index.size(),
            counts.neu(),
            counts.derived(),
            index.missingProductIds().size(),
            overlays,
            legacy,
            covered,
            index.size(),
            neuCommit);
        return new BuildResult(index, true);
    }

    static boolean shouldReuseNeuEntries(
        ConversionIndex curr,
        String neuCommit,
        Set<String> productIds
    ) {
        return shouldReuseNeuEntries(curr, neuCommit, productIds, Set.of());
    }

    static boolean shouldReuseNeuEntries(
        ConversionIndex curr,
        String neuCommit,
        Set<String> productIds,
        Set<String> liveOrderProductIds
    ) {
        if (curr == null || curr.neuCommit().filter(neuCommit::equals).isEmpty()) {
            return false;
        }

        if (curr.builderVersion() != BUILDER_VERSION) {
            return false;
        }

        if (!curr.isComplete()) {
            return false;
        }

        // If previously pruned duplicates exist and any indexed product left the active catalog,
        // rebuild so pruned entries are re-evaluated against the remaining products.
        if (!curr.prunedProductIds().isEmpty() && !productIds.containsAll(curr.products().keySet())) {
            return false;
        }

        return productIds.stream().allMatch(productId -> curr.products().containsKey(productId)
            || curr.prunedProductIds().contains(productId) && !liveOrderProductIds.contains(productId));
    }

    static int carryForwardMissingEntries(
        ConversionIndex current,
        Map<String, ConversionProductEntry> products,
        Set<String> missingProductIds
    ) {
        if (current == null || missingProductIds.isEmpty()) {
            return 0;
        }

        var carriedForwardCount = 0;
        for (var productId : missingProductIds) {
            var currentEntry = current.products().get(productId);
            if (currentEntry != null && products.putIfAbsent(productId, currentEntry) == null) {
                carriedForwardCount++;
            }
        }
        return carriedForwardCount;
    }

    private static BazaarMarketCatalog fetchBazaarCatalog() throws ConversionRefreshException {
        try {
            var req = jsonRequest(HYPIXEL_BAZAAR_URI).GET().build();
            var resp = HTTP_CLIENT.send(req, HttpResponse.BodyHandlers.ofInputStream());
            if (resp.statusCode() != 200) {
                try (var _ = resp.body()) {
                    // Drain/close response stream before throwing.
                }
                throw new IOException("Request failed for " + HYPIXEL_BAZAAR_URI + ": HTTP " + resp.statusCode());
            }
            try (
                var stream = openBoundedResponseStream(resp.body(), resp.headers(), MAX_JSON_RESPONSE_BYTES);
                var reader = new JsonReader(new InputStreamReader(stream, StandardCharsets.UTF_8))
            ) {
                var catalog = parseBazaarCatalogStream(reader);
                if (catalog.activeProductIds().isEmpty()) {
                    throw new IOException("Hypixel Bazaar response contained no active products");
                }
                return catalog;
            }
        } catch (InterruptedException err) {
            Thread.currentThread().interrupt();
            throw new ConversionRefreshException(
                ConversionRefreshException.Phase.HypixelBazaar,
                "Interrupted while fetching " + HYPIXEL_BAZAAR_URI,
                err);
        } catch (IOException | RuntimeException err) {
            throw new ConversionRefreshException(ConversionRefreshException.Phase.HypixelBazaar, err.getMessage(), err);
        }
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

    static BazaarMarketCatalog parseBazaarCatalog(JsonObject products) {
        var active = new HashSet<String>();
        var liveOrders = new HashSet<String>();
        var skippedInactive = 0;
        for (var entry : products.entrySet()) {
            var productId = entry.getKey();
            var value = entry.getValue();
            if (value == null || !value.isJsonObject()) {
                active.add(productId);
                continue;
            }

            var product = value.getAsJsonObject();
            if (isInactiveBazaarProduct(product)) {
                skippedInactive++;
                continue;
            }

            active.add(productId);
            if (hasLiveMarketOrders(product)) {
                liveOrders.add(productId);
            }
        }
        return new BazaarMarketCatalog(Set.copyOf(active), Set.copyOf(liveOrders), skippedInactive);
    }

    static boolean isInactiveBazaarProduct(JsonObject product) {
        if (hasSummaryEntries(product, "buy_summary") || hasSummaryEntries(product, "sell_summary")) {
            return false;
        }
        var quickStatusElement = product.get("quick_status");
        if (quickStatusElement == null || !quickStatusElement.isJsonObject()) {
            return false;
        }

        var quickStatus = quickStatusElement.getAsJsonObject();
        return isZeroNumber(quickStatus, "sellPrice")
            && isZeroNumber(quickStatus, "sellVolume")
            && isZeroNumber(quickStatus, "sellMovingWeek")
            && isZeroNumber(quickStatus, "sellOrders")
            && isZeroNumber(quickStatus, "buyPrice")
            && isZeroNumber(quickStatus, "buyVolume")
            && isZeroNumber(quickStatus, "buyMovingWeek")
            && isZeroNumber(quickStatus, "buyOrders");
    }

    static boolean hasLiveMarketOrders(JsonObject product) {
        if (hasSummaryEntries(product, "buy_summary") || hasSummaryEntries(product, "sell_summary")) {
            return true;
        }
        var quickStatusElement = product.get("quick_status");
        if (quickStatusElement == null || !quickStatusElement.isJsonObject()) {
            return false;
        }

        var quickStatus = quickStatusElement.getAsJsonObject();
        return isPositiveNumber(quickStatus, "sellVolume")
            || isPositiveNumber(quickStatus, "sellOrders")
            || isPositiveNumber(quickStatus, "buyVolume")
            || isPositiveNumber(quickStatus, "buyOrders");
    }

    private static boolean hasSummaryEntries(JsonObject product, String key) {
        var element = product.get(key);
        if (element == null || !element.isJsonArray()) {
            return false;
        }
        for (var entry : element.getAsJsonArray()) {
            if (entry != null && entry.isJsonObject()) {
                return true;
            }
        }
        return false;
    }

    private static boolean isZeroNumber(JsonObject obj, String key) {
        var element = obj.get(key);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            return false;
        }
        return element.getAsDouble() == 0.0;
    }

    private static boolean isPositiveNumber(JsonObject obj, String key) {
        var element = obj.get(key);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            return false;
        }
        var value = element.getAsDouble();
        return Double.isFinite(value) && value > 0.0;
    }

    static Set<String> pruneStaleDuplicateNames(
        Map<String, ConversionProductEntry> products,
        Set<String> liveOrderProductIds
    ) {
        var idsByName = new HashMap<String, List<String>>();
        products.forEach((productId, entry) -> {
            var normalized = Utils.normalizeDisplayName(entry.strippedName());
            if (!normalized.isEmpty()) {
                idsByName.computeIfAbsent(normalized, _ -> new ArrayList<>()).add(productId);
            }
        });

        var pruned = new TreeSet<String>();
        for (var group : idsByName.values()) {
            if (group.size() <= 1) {
                continue;
            }

            var hasLive = group.stream().anyMatch(liveOrderProductIds::contains);
            if (!hasLive) {
                continue;
            }

            for (var productId : group) {
                if (!liveOrderProductIds.contains(productId)) {
                    pruned.add(productId);
                }
            }
        }

        pruned.forEach(products::remove);
        return Set.copyOf(pruned);
    }

    private static Set<String> subtract(Set<String> base, Set<String> removed) {
        var remaining = new HashSet<>(base);
        remaining.removeAll(removed);
        return remaining;
    }

    private static String fetchNeuCommit() throws ConversionRefreshException {
        try {
            var body = fetchString(NEU_COMMIT_URI, ConversionRefreshException.Phase.NeuCommit);
            var root = GSON.fromJson(body, JsonObject.class);
            if (root == null || !root.has("sha")) {
                throw new IOException("Invalid NEU commit response");
            }
            return root.get("sha").getAsString();
        } catch (IOException err) {
            throw new ConversionRefreshException(ConversionRefreshException.Phase.NeuCommit, err.getMessage(), err);
        }
    }

    private static Set<String> combineRetainedPruned(
        Set<String> previousPruned,
        Set<String> activeProductIds,
        Set<String> newlyPruned
    ) {
        var combined = new TreeSet<String>();
        for (var productId : previousPruned) {
            if (activeProductIds.contains(productId)) {
                combined.add(productId);
            }
        }
        combined.addAll(newlyPruned);
        return Set.copyOf(combined);
    }

    private static Map<String, ConversionProductEntry> reusableEntries(
        ConversionIndex current,
        Set<String> productIds
    ) {
        var entries = new LinkedHashMap<String, ConversionProductEntry>();
        new TreeSet<>(productIds).forEach(productId -> {
            var entry = current.products().get(productId);
            if (entry != null) {
                entries.put(productId, entry);
            }
        });
        log.debug("NEU commit unchanged; reusing {} conversion entries", entries.size());
        return entries;
    }

    private static Map<String, ConversionProductEntry> fetchNeuEntries(
        String commit,
        Set<String> productIds,
        int maxDataVersion
    )
        throws ConversionRefreshException {
        Path zipPath;
        try {
            zipPath = Files.createTempFile("btrbz-neu-", ".zip");
        } catch (IOException err) {
            throw new ConversionRefreshException(
                ConversionRefreshException.Phase.NeuZip,
                "Failed to create temporary NEU zip file",
                err);
        }

        try {
            log.info("Downloading NEU repository archive for commit {}", commit);
            var req = baseRequest(URI.create(String.format(NEU_ZIP_URL, commit)))
                .timeout(ZIP_REQUEST_TIMEOUT)
                .setHeader("Accept", "application/zip, application/octet-stream")
                .GET()
                .build();
            var resp = HTTP_CLIENT.send(req, HttpResponse.BodyHandlers.ofFile(zipPath));
            if (resp.statusCode() != 200) {
                throw new IOException("Failed to download NEU zip: HTTP " + resp.statusCode());
            }
            log.debug("Downloaded NEU repository archive ({} bytes)", Files.size(zipPath));

            try (var zip = new ZipFile(zipPath.toFile(), StandardCharsets.UTF_8)) {
                var zipIndex = indexZip(zip);
                var entriesBySuffix = zipIndex.entriesBySuffix();
                var overlaysByNeuId = zipIndex.overlaysByNeuId();
                var stockEntry = entriesBySuffix.get("constants/bazaarstocks.json");
                if (stockEntry == null) {
                    throw new IOException("NEU zip did not contain constants/bazaarstocks.json");
                }

                var stocks = readBazaarStocks(zip, stockEntry);
                var stockIds = new HashMap<String, String>();
                for (var stock : stocks) {
                    if (stock.stock != null && stock.id != null) {
                        stockIds.put(stock.stock, stock.id);
                    }
                }

                var productEntries = new LinkedHashMap<String, ConversionProductEntry>();
                var derivedFallbackExamples = new ArrayList<String>();
                var staticAliasCount = 0;
                var processed = 0;
                for (var productId : new TreeSet<>(productIds)) {
                    var productEntry = resolveEntry(
                        zip,
                        entriesBySuffix,
                        overlaysByNeuId,
                        stockIds,
                        productId,
                        maxDataVersion);
                    if (productEntry.isEmpty()) {
                        continue;
                    }

                    productEntries.put(productId, productEntry.get());

                    if (productEntry.get().source() instanceof ProductNameSource.Derived
                        && derivedFallbackExamples.size() < LOG_SAMPLE_LIMIT) {
                        derivedFallbackExamples.add("%s -> %s".formatted(productId, productEntry.get().strippedName()));
                    }
                    if (STATIC_NEU_ALIASES.containsKey(productId)) {
                        staticAliasCount++;
                    }
                    processed++;
                    if (processed % 250 == 0) {
                        log.debug(
                            "Processed {}/{} Bazaar products from the NEU repository",
                            processed,
                            productIds.size());
                    }
                }

                log.debug(
                    "Read {} Bazaar conversion entries from NEU commit {} "
                        + "(overlays={}, legacy={}, staticAliases={})",
                    productEntries.size(),
                    commit,
                    productEntries.values().stream().filter(entry -> entry.itemStack() != null).count(),
                    productEntries.values().stream().filter(entry -> entry.legacyItemStack() != null).count(),
                    staticAliasCount);
                if (!derivedFallbackExamples.isEmpty()) {
                    log.info(
                        "Derived Bazaar conversion names used during refresh; sample: {}",
                        derivedFallbackExamples);
                }
                return productEntries;
            }
        } catch (IOException err) {
            throw new ConversionRefreshException(ConversionRefreshException.Phase.NeuZip, err.getMessage(), err);
        } catch (InterruptedException err) {
            Thread.currentThread().interrupt();
            throw new ConversionRefreshException(ConversionRefreshException.Phase.NeuZip, err.getMessage(), err);
        } finally {
            try {
                Files.deleteIfExists(zipPath);
            } catch (IOException err) {
                log.warn("Failed to delete temporary NEU zip {}", zipPath, err);
            }
        }
    }

    static Set<String> validateCompleteIndex(
        Set<String> productIds,
        Map<String, ConversionProductEntry> products,
        boolean allowPartial
    ) throws ConversionRefreshException {
        var missing = new TreeSet<>(productIds);
        missing.removeAll(products.keySet());
        if (missing.isEmpty()) {
            return Set.of();
        }

        var sample = missing.stream().limit(LOG_SAMPLE_LIMIT).toList();
        log.warn(
            "Could not complete Bazaar conversion index refresh; {} products are missing NEU display metadata. "
                + "Sample: {}",
            missing.size(),
            sample);
        if (log.isDebugEnabled()) {
            log.debug("Missing Bazaar conversion products: {}", missing);
        }

        if (allowPartial) {
            return Set.copyOf(missing);
        }

        throw new ConversionRefreshException(
            ConversionRefreshException.Phase.Validate,
            "Built conversion index is incomplete: missing " + missing.size() + " products");
    }

    private static Optional<ConversionProductEntry> resolveEntry(
        ZipFile zip,
        Map<String, ZipEntry> entriesBySuffix,
        Map<String, List<ItemOverlayEntry>> overlaysByNeuId,
        Map<String, String> stockIds,
        String productId,
        int maxDataVersion
    ) throws IOException {
        var directEntry = tryNeuId(zip, entriesBySuffix, overlaysByNeuId, productId, productId, maxDataVersion);
        if (directEntry.isPresent()) {
            return directEntry;
        }

        var stockNeuId = stockIds.get(productId);
        if (stockNeuId != null && !stockNeuId.isBlank()) {
            var stockEntry = tryNeuId(zip, entriesBySuffix, overlaysByNeuId, productId, stockNeuId, maxDataVersion);
            if (stockEntry.isPresent()) {
                return stockEntry;
            }
        }

        if (productId.indexOf(':') >= 0) {
            var hyphenNeuId = productId.replace(':', '-');
            var hyphenEntry = tryNeuId(zip, entriesBySuffix, overlaysByNeuId, productId, hyphenNeuId, maxDataVersion);
            if (hyphenEntry.isPresent()) {
                return hyphenEntry;
            }
        }

        var enchantmentNeuId = neuEnchantmentId(productId);
        if (enchantmentNeuId.isPresent()) {
            var enchantmentEntry = tryNeuId(
                zip,
                entriesBySuffix,
                overlaysByNeuId,
                productId,
                enchantmentNeuId.get(),
                maxDataVersion);
            if (enchantmentEntry.isPresent()) {
                return enchantmentEntry;
            }
        }

        var aliasNeuId = STATIC_NEU_ALIASES.get(productId);
        if (aliasNeuId != null) {
            var aliasEntry = tryNeuId(zip, entriesBySuffix, overlaysByNeuId, productId, aliasNeuId, maxDataVersion);
            if (aliasEntry.isPresent()) {
                return aliasEntry;
            }
        }

        return derivedEnchantmentEntry(zip, overlaysByNeuId, productId, maxDataVersion);
    }

    private static Optional<ConversionProductEntry> tryNeuId(
        ZipFile zip,
        Map<String, ZipEntry> entriesBySuffix,
        Map<String, List<ItemOverlayEntry>> overlaysByNeuId,
        String productId,
        String neuId,
        int maxDataVersion
    ) throws IOException {
        var itemEntry = entriesBySuffix.get("items/" + neuId + ".json");
        if (itemEntry == null) {
            return Optional.empty();
        }
        return entryFromItem(zip, itemEntry, overlaysByNeuId, productId, neuId, maxDataVersion);
    }

    private static Optional<ConversionProductEntry> entryFromItem(
        ZipFile zip,
        ZipEntry itemEntry,
        Map<String, List<ItemOverlayEntry>> overlaysByNeuId,
        String productId,
        String neuId,
        int maxDataVersion
    ) throws IOException {
        var itemStack = readProductStack(
            zip,
            overlaysByNeuId,
            neuId,
            productId.startsWith("ENCHANTMENT_") ? "ENCHANTED_BOOK" : null,
            maxDataVersion).orElse(null);
        return readNeuItemData(zip, itemEntry)
            .map(item -> new ConversionProductEntry(
                item.formattedName(),
                new ProductNameSource.Neu(neuId),
                itemStack,
                item.legacyStack()));
    }

    private static Optional<ConversionProductEntry> derivedEnchantmentEntry(
        ZipFile zip,
        Map<String, List<ItemOverlayEntry>> overlaysByNeuId,
        String productId,
        int maxDataVersion
    ) throws IOException {
        var itemStack = readProductStack(
            zip,
            overlaysByNeuId,
            "ENCHANTED_BOOK",
            null,
            maxDataVersion).orElse(null);
        return deriveEnchantmentDisplayName(productId)
            .map(name -> new ConversionProductEntry(name, new ProductNameSource.Derived(), itemStack));
    }

    static Optional<String> neuEnchantmentId(String productId) {
        return parseEnchantmentProductId(productId)
            .map(parsed -> parsed.rawName() + ";" + parsed.level());
    }

    static Optional<String> deriveEnchantmentDisplayName(String productId) {
        return parseEnchantmentProductId(productId).map(parsed -> {
            var name = ConversionNames.titleCase(parsed.rawName().replace('_', ' '));
            var formattedLevel = parsed.level() == 0 ? "0" : ConversionNames.toRoman(parsed.level());
            return name + " " + formattedLevel;
        });
    }

    private static Optional<ParsedEnchantmentId> parseEnchantmentProductId(String productId) {
        if (productId == null || !productId.startsWith("ENCHANTMENT_")) {
            return Optional.empty();
        }

        var withoutPrefix = productId.substring("ENCHANTMENT_".length());
        var delimiter = withoutPrefix.lastIndexOf('_');
        if (delimiter <= 0 || delimiter == withoutPrefix.length() - 1) {
            return Optional.empty();
        }

        var levelText = withoutPrefix.substring(delimiter + 1);
        if (levelText.chars().anyMatch(ch -> !Character.isDigit(ch))) {
            return Optional.empty();
        }

        int level;
        try {
            level = Integer.parseInt(levelText);
        } catch (NumberFormatException _) {
            return Optional.empty();
        }

        if (level < 0 || level > MAX_ROMAN_LEVEL) {
            return Optional.empty();
        }

        return Optional.of(new ParsedEnchantmentId(withoutPrefix.substring(0, delimiter), level));
    }

    private static ZipIndex indexZip(ZipFile zip) {
        var entries = new HashMap<String, ZipEntry>();
        var overlays = new HashMap<String, List<ItemOverlayEntry>>();
        var enumeration = zip.entries();
        while (enumeration.hasMoreElements()) {
            var entry = enumeration.nextElement();
            var name = entry.getName();

            var overlayIdx = name.indexOf("itemsOverlay/");
            if (overlayIdx >= 0 && name.endsWith(".snbt")) {
                var relative = name.substring(overlayIdx + "itemsOverlay/".length());
                var separator = relative.indexOf('/');
                if (separator > 0 && separator < relative.length() - 1) {
                    try {
                        var dataVersion = Integer.parseInt(relative.substring(0, separator));
                        var neuId = relative.substring(separator + 1, relative.length() - ".snbt".length());
                        overlays.computeIfAbsent(neuId, _ -> new ArrayList<>())
                            .add(new ItemOverlayEntry(dataVersion, entry));
                    } catch (NumberFormatException err) {
                        log.debug("Ignoring NEU item overlay with invalid data version: {}", name, err);
                    }
                }
                continue;
            }

            var constantsIdx = name.indexOf("constants/");
            if (constantsIdx >= 0) {
                entries.put(name.substring(constantsIdx), entry);
                continue;
            }

            var itemIdx = name.indexOf("items/");
            if (itemIdx >= 0) {
                entries.put(name.substring(itemIdx), entry);
            }
        }
        return new ZipIndex(entries, overlays);
    }

    private static Optional<ProductStackData> readProductStack(
        ZipFile zip,
        Map<String, List<ItemOverlayEntry>> overlaysByNeuId,
        String neuId,
        String fallbackNeuId,
        int maxDataVersion
    ) throws IOException {
        var selected = selectItemOverlay(overlaysByNeuId.get(neuId), maxDataVersion);
        if (selected.isEmpty() && fallbackNeuId != null) {
            selected = selectItemOverlay(overlaysByNeuId.get(fallbackNeuId), maxDataVersion);
        }
        if (selected.isEmpty()) {
            return Optional.empty();
        }

        var overlay = selected.get();
        try (var stream = zip.getInputStream(overlay.entry())) {
            var stackSnbt = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            return Optional.of(new ProductStackData(overlay.dataVersion(), stackSnbt));
        }
    }

    private static Optional<ItemOverlayEntry> selectItemOverlay(
        List<ItemOverlayEntry> overlays,
        int maxDataVersion
    ) {
        if (overlays == null || overlays.isEmpty()) {
            return Optional.empty();
        }
        return overlays.stream()
            .filter(overlay -> overlay.dataVersion() <= maxDataVersion)
            .max((first, second) -> Integer.compare(first.dataVersion(), second.dataVersion()));
    }

    private static List<BazaarStock> readBazaarStocks(ZipFile zip, ZipEntry entry) throws IOException {
        try (Reader reader = new InputStreamReader(zip.getInputStream(entry), StandardCharsets.UTF_8)) {
            return GSON.fromJson(reader, new TypeToken<List<BazaarStock>>() {
            }.getType());
        }
    }

    private static Optional<NeuItemData> readNeuItemData(ZipFile zip, ZipEntry entry) throws IOException {
        try (Reader reader = new InputStreamReader(zip.getInputStream(entry), StandardCharsets.UTF_8)) {
            var item = GSON.fromJson(reader, JsonObject.class);
            if (item == null) {
                return Optional.empty();
            }

            var displayName = item.has("displayname")
                ? item.get("displayname").getAsString()
                : "";
            var formattedName = displayName;
            if (Utils.cleanDisplayName(displayName).equals("Enchanted Book")) {
                formattedName = null;
                if (item.has("lore") && item.get("lore").isJsonArray()) {
                    for (var lineElement : item.getAsJsonArray("lore")) {
                        var rawLine = lineElement.getAsString();
                        var stripped = Utils.cleanDisplayName(rawLine);
                        if (stripped.isBlank() || stripped.equals("Combinable in Anvil")) {
                            continue;
                        }
                        formattedName = formatEnchantedBookName(displayName, rawLine);
                        break;
                    }
                }
            }

            if (formattedName == null || Utils.cleanDisplayName(formattedName).isBlank()) {
                return Optional.empty();
            }

            LegacyProductStackData legacyStack = null;
            if (item.has("itemid") && item.has("nbttag")) {
                var itemId = item.get("itemid").getAsString();
                var nbtTag = item.get("nbttag").getAsString();
                int damage = item.has("damage") ? item.get("damage").getAsInt() : 0;
                if (!itemId.isBlank() && !nbtTag.isBlank()) {
                    legacyStack = new LegacyProductStackData(itemId, damage, nbtTag);
                }
            }
            return Optional.of(new NeuItemData(formattedName, legacyStack));
        }
    }

    static String formatEnchantedBookName(String genericBookName, String rawLoreName) {
        var strippedName = Utils.cleanDisplayName(rawLoreName);
        if (strippedName.isBlank()) {
            return "";
        }

        // NEU stores Bazaar enchantment books as a generic "Enchanted Book" item plus the
        // enchantment name in lore. For normal enchantments that lore name is always legacy
        // color code 9, even when the real Bazaar item rarity is common/uncommon/etc.
        // The generic book display name carries that rarity color, so borrow its leading
        // formatting only for the generic blue lore path. Non-blue lore names, mostly
        // ultimate enchantments like Bank/Chimera, carry deliberate formatting and stay as-is.
        if (startsWithLegacyColor(rawLoreName, '9')) {
            var genericPrefix = leadingLegacyFormats(genericBookName);
            return genericPrefix.isEmpty() ? strippedName : genericPrefix + strippedName;
        }

        return rawLoreName;
    }

    private static boolean startsWithLegacyColor(String value, char code) {
        return value != null
            && value.length() >= 2
            && value.charAt(0) == '§'
            && Character.toLowerCase(value.charAt(1)) == Character.toLowerCase(code);
    }

    private static String leadingLegacyFormats(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }

        var prefix = new StringBuilder();
        for (var i = 0; i + 1 < value.length(); i += 2) {
            if (value.charAt(i) != '§' || !isLegacyFormattingCode(value.charAt(i + 1))) {
                break;
            }
            prefix.append(value, i, i + 2);
        }
        return prefix.toString();
    }

    private static boolean isLegacyFormattingCode(char code) {
        return "0123456789abcdefklmnor".indexOf(Character.toLowerCase(code)) >= 0;
    }

    private static String fetchString(URI uri, ConversionRefreshException.Phase phase) throws IOException {
        try {
            var req = jsonRequest(uri).GET().build();
            var resp = HTTP_CLIENT.send(req, HttpResponse.BodyHandlers.ofInputStream());
            if (resp.statusCode() != 200) {
                try (var _ = resp.body()) {
                    // Drain/close response stream before throwing.
                }
                throw new IOException("Request failed for " + uri + ": HTTP " + resp.statusCode());
            }
            try (var stream = openBoundedResponseStream(resp.body(), resp.headers(), MAX_JSON_RESPONSE_BYTES)) {
                var out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int read;
                while ((read = stream.read(buf)) >= 0) {
                    out.write(buf, 0, read);
                }
                return out.toString(StandardCharsets.UTF_8);
            }
        } catch (InterruptedException err) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while fetching " + uri, err);
        } catch (IOException err) {
            throw new IOException(phase + " request failed: " + err.getMessage(), err);
        }
    }

    private static HttpRequest.Builder jsonRequest(URI uri) {
        return baseRequest(uri).header("Accept-Encoding", "gzip");
    }

    private static HttpRequest.Builder baseRequest(URI uri) {
        return HttpRequest
            .newBuilder(uri)
            .timeout(JSON_REQUEST_TIMEOUT)
            .header("Accept", "application/json")
            .header("User-Agent", "BtrBz conversion-index updater");
    }

    static InputStream openBoundedResponseStream(
        InputStream raw,
        HttpHeaders headers,
        long limit
    ) throws IOException {
        try {
            InputStream decoded = isGzipEncoded(headers)
                ? new GZIPInputStream(new BufferedInputStream(raw))
                : new BufferedInputStream(raw);
            return new BoundedInputStream(decoded, limit);
        } catch (IOException | RuntimeException err) {
            try {
                raw.close();
            } catch (IOException | RuntimeException suppressed) {
                err.addSuppressed(suppressed);
            }
            throw err;
        }
    }

    private static boolean isGzipEncoded(HttpHeaders headers) {
        for (String value : headers.allValues("Content-Encoding")) {
            if (value == null) {
                continue;
            }
            for (String token : value.split(",")) {
                String normalized = token.trim().toLowerCase(Locale.ROOT);
                if ("gzip".equals(normalized) || "x-gzip".equals(normalized)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static final class BoundedInputStream extends FilterInputStream {
        private final long limit;
        private long count;

        private BoundedInputStream(InputStream in, long limit) {
            super(in);
            this.limit = limit;
        }

        @Override
        public int read() throws IOException {
            int value = super.read();
            if (value >= 0) {
                this.count++;
                if (this.count > this.limit) {
                    throw new IOException("Response exceeds maximum size limit of " + this.limit + " bytes");
                }
            }
            return value;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = super.read(b, off, len);
            if (n > 0) {
                this.count += n;
                if (this.count > this.limit) {
                    throw new IOException("Response exceeds maximum size limit of " + this.limit + " bytes");
                }
            }
            return n;
        }
    }

    private record ZipIndex(
        Map<String, ZipEntry> entriesBySuffix,
        Map<String, List<ItemOverlayEntry>> overlaysByNeuId
    ) {}

    record BazaarMarketCatalog(
        Set<String> activeProductIds,
        Set<String> liveOrderProductIds,
        int skippedInactiveCount
    ) {}

    private record ParsedEnchantmentId(String rawName, int level) {}

    private static final class BazaarStock {
        String stock;
        String id;
    }

    private record NeuItemData(String formattedName, LegacyProductStackData legacyStack) {}

    private record ItemOverlayEntry(int dataVersion, ZipEntry entry) {}
}
