package com.github.lutzluca.btrbz.data.neu;

import com.github.lutzluca.btrbz.utils.Utils;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.TreeMap;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;

/**
 * Deterministic single-pass parser extracting crafting recipes, Forge jobs, NPC shop offers,
 * Bazaar stock aliases, and MIT attribution from a bounded {@link NeuArchiveZip}.
 */
@Slf4j
public final class NeuIndexParser {

    private static final Gson GSON = new Gson();
    private static final String[] GRID_SLOTS = {"A1", "A2", "A3", "B1", "B2", "B3", "C1", "C2", "C3"};
    private static final int ANOMALY_LOG_SAMPLE_LIMIT = 8;

    private NeuIndexParser() {}

    public static NeuIndex parse(NeuArchiveZip archive, String commit, Instant now) throws IOException {
        return parse(archive, archive.readAttribution(commit), now);
    }

    public static NeuIndex parse(
        NeuArchiveZip archive,
        NeuAttribution attribution,
        Instant now
    ) throws IOException {
        Objects.requireNonNull(archive, "archive");
        Objects.requireNonNull(attribution, "attribution");
        Objects.requireNonNull(now, "now");

        Map<String, String> stockToNeuId = parseBazaarStocks(archive);

        var craftingRecipes = new ArrayList<NeuCraftingRecipe>();
        var forgeRecipes = new ArrayList<NeuForgeRecipe>();
        var npcShopOffers = new ArrayList<NeuNpcShopOffer>();
        var anomalySamples = new ArrayList<String>();
        var seenCraftingIndex = new HashMap<NeuCraftingRecipe.DeduplicationKey, Integer>();

        int scannedItemFiles = 0;
        int skippedMalformedItems = 0;
        int skippedMalformedRecipes = 0;
        int deduplicatedCraftingRecipes = 0;

        for (String itemPath : archive.itemJsonPaths()) {
            scannedItemFiles++;
            var entry = archive.entry(itemPath);
            if (entry.isEmpty()) {
                continue;
            }
            // Fatal I/O or archive budget errors propagate and abort the build.
            String rawJson = archive.readEntryUtf8(entry.get());

            JsonObject item;
            try {
                item = GSON.fromJson(rawJson, JsonObject.class);
            } catch (RuntimeException _) {
                skippedMalformedItems++;
                recordAnomaly(anomalySamples, itemPath + ": malformed JSON");
                continue;
            }
            if (item == null) {
                skippedMalformedItems++;
                recordAnomaly(anomalySamples, itemPath + ": null JSON");
                continue;
            }

            String internalName = readString(item, "internalname").orElse(itemIdFromPath(itemPath)).strip();
            if (internalName.isBlank()) {
                skippedMalformedItems++;
                recordAnomaly(anomalySamples, itemPath + ": blank internalname");
                continue;
            }

            @Nullable
            String craftText = readString(item, "crafttext").orElse(null);
            @Nullable
            String slayerReq = readString(item, "slayer_req").orElse(null);
            @Nullable
            String reputationReq = readString(item, "reputation_req").orElse(null);

            if (item.has("recipe") && !item.get("recipe").isJsonNull()) {
                var el = item.get("recipe");
                var parsed = el.isJsonObject()
                    ? parseCraftingRecipe(el.getAsJsonObject(), internalName, craftText, slayerReq, reputationReq)
                    : Optional.<NeuCraftingRecipe>empty();
                if (parsed.isPresent()) {
                    if (!addOrMergeCraftingRecipe(craftingRecipes, seenCraftingIndex, parsed.get())) {
                        deduplicatedCraftingRecipes++;
                    }
                } else {
                    skippedMalformedRecipes++;
                    recordAnomaly(anomalySamples, itemPath + ": invalid top-level recipe");
                }
            }

            if (item.has("recipes") && !item.get("recipes").isJsonNull()) {
                var recipesEl = item.get("recipes");
                if (!recipesEl.isJsonArray()) {
                    skippedMalformedRecipes++;
                    recordAnomaly(anomalySamples, itemPath + ": 'recipes' is not an array");
                } else {
                    JsonArray recipesArray = recipesEl.getAsJsonArray();
                    MerchantMeta merchant = null;
                    for (int i = 0; i < recipesArray.size(); i++) {
                        JsonElement el = recipesArray.get(i);
                        if (el == null || !el.isJsonObject()) {
                            skippedMalformedRecipes++;
                            recordAnomaly(anomalySamples, itemPath + ": recipes[" + i + "] not an object");
                            continue;
                        }
                        JsonObject recipeObj = el.getAsJsonObject();
                        switch (readString(recipeObj, "type").orElse("")) {
                            case "crafting" -> {
                                var parsed = parseCraftingRecipe(
                                    recipeObj, internalName, craftText, slayerReq, reputationReq);
                                if (parsed.isPresent()) {
                                    if (!addOrMergeCraftingRecipe(craftingRecipes, seenCraftingIndex, parsed.get())) {
                                        deduplicatedCraftingRecipes++;
                                    }
                                } else {
                                    skippedMalformedRecipes++;
                                    recordAnomaly(anomalySamples, itemPath + ": invalid crafting recipes[" + i + "]");
                                }
                            }
                            case "forge" -> {
                                var parsed = parseForgeRecipe(recipeObj, internalName, craftText);
                                if (parsed.isPresent()) {
                                    forgeRecipes.add(parsed.get());
                                } else {
                                    skippedMalformedRecipes++;
                                    recordAnomaly(anomalySamples, itemPath + ": invalid forge recipes[" + i + "]");
                                }
                            }
                            case "npc_shop" -> {
                                if (merchant == null) {
                                    merchant = extractMerchantMeta(item, internalName);
                                }
                                var parsed = parseNpcShopOffer(recipeObj, merchant);
                                if (parsed.isPresent()) {
                                    npcShopOffers.add(parsed.get());
                                } else {
                                    skippedMalformedRecipes++;
                                    recordAnomaly(anomalySamples, itemPath + ": invalid npc_shop recipes[" + i + "]");
                                }
                            }
                            default -> {
                                // Ignore non-indexed NEU recipe types (drops, katgrade, trade, etc.).
                            }
                        }
                    }
                }
            }
        }

        validateRequiredFamilies(craftingRecipes, forgeRecipes, npcShopOffers, scannedItemFiles);

        craftingRecipes.sort(Comparator.comparing(NeuCraftingRecipe::outputItemId));
        forgeRecipes.sort(Comparator.comparing(NeuForgeRecipe::outputItemId));
        npcShopOffers.sort(Comparator
            .comparing(NeuNpcShopOffer::resultItemId)
            .thenComparing(NeuNpcShopOffer::merchantId));

        if (!anomalySamples.isEmpty()) {
            log.warn(
                "NEU index parser skipped {} malformed items and {} malformed recipes (sample: {})",
                skippedMalformedItems,
                skippedMalformedRecipes,
                anomalySamples);
        }

        var summary = new NeuIndex.ParseSummary(
            scannedItemFiles,
            skippedMalformedItems,
            skippedMalformedRecipes,
            deduplicatedCraftingRecipes);

        return new NeuIndex(
            NeuIndex.SCHEMA_VERSION,
            NeuIndex.BUILDER_VERSION,
            now,
            now,
            attribution,
            craftingRecipes,
            forgeRecipes,
            npcShopOffers,
            stockToNeuId,
            summary);
    }

    private static boolean addOrMergeCraftingRecipe(
        List<NeuCraftingRecipe> craftingRecipes,
        Map<NeuCraftingRecipe.DeduplicationKey, Integer> seenCraftingIndex,
        NeuCraftingRecipe candidate
    ) {
        var key = candidate.deduplicationKey();
        Integer existingIndex = seenCraftingIndex.get(key);
        if (existingIndex == null) {
            seenCraftingIndex.put(key, craftingRecipes.size());
            craftingRecipes.add(candidate);
            return true;
        }
        var existing = craftingRecipes.get(existingIndex);
        if (existing.supercraftable() == null && candidate.supercraftable() != null) {
            craftingRecipes.set(
                existingIndex,
                new NeuCraftingRecipe(
                    existing.outputItemId(),
                    existing.outputCount(),
                    existing.gridSlots(),
                    existing.requirement(),
                    existing.slayerRequirement(),
                    existing.reputationRequirement(),
                    candidate.supercraftable()));
        }
        return false;
    }

    private static void validateRequiredFamilies(
        List<NeuCraftingRecipe> crafting,
        List<NeuForgeRecipe> forge,
        List<NeuNpcShopOffer> npcShop,
        int scannedItemFiles
    ) throws IOException {
        if (scannedItemFiles == 0) {
            throw new IOException("NEU archive contained no item JSON files");
        }
        if (crafting.isEmpty()) {
            throw new IOException("NEU archive parsed zero valid crafting recipes");
        }
        if (forge.isEmpty()) {
            throw new IOException("NEU archive parsed zero valid Forge recipes");
        }
        if (npcShop.isEmpty()) {
            throw new IOException("NEU archive parsed zero valid NPC shop offers");
        }
    }

    private static Optional<NeuCraftingRecipe> parseCraftingRecipe(
        JsonObject obj,
        String defaultOutputId,
        @Nullable String craftText,
        @Nullable String slayerReq,
        @Nullable String reputationReq
    ) {
        String outputId = readString(obj, "overrideOutputId").orElse(defaultOutputId).strip();
        if (outputId.isBlank()) {
            return Optional.empty();
        }

        int outputCount = 1;
        if (obj.has("count") && !obj.get("count").isJsonNull()) {
            var parsed = readExactInt(obj.get("count"), 1);
            if (parsed.isEmpty()) {
                return Optional.empty();
            }
            outputCount = parsed.getAsInt();
        }

        var slots = new ArrayList<NeuCraftingRecipe.Slot>();
        for (int i = 0; i < GRID_SLOTS.length; i++) {
            JsonElement slotEl = obj.get(GRID_SLOTS[i]);
            if (slotEl == null || slotEl.isJsonNull()) {
                continue;
            }
            if (!slotEl.isJsonPrimitive() || !slotEl.getAsJsonPrimitive().isString()) {
                return Optional.empty();
            }
            String token = slotEl.getAsString().strip();
            if (token.isEmpty()) {
                continue;
            }
            var ingredient = parseIngredientToken(token);
            if (ingredient.isEmpty()) {
                return Optional.empty();
            }
            slots.add(new NeuCraftingRecipe.Slot(i, ingredient.get()));
        }
        if (slots.isEmpty()) {
            return Optional.empty();
        }

        @Nullable
        Boolean supercraftable = null;
        if (obj.has("supercraftable") && !obj.get("supercraftable").isJsonNull()) {
            JsonElement el = obj.get("supercraftable");
            if (!el.isJsonPrimitive() || !el.getAsJsonPrimitive().isBoolean()) {
                return Optional.empty();
            }
            supercraftable = el.getAsBoolean();
        }

        try {
            return Optional.of(new NeuCraftingRecipe(
                outputId, outputCount, slots, craftText, slayerReq, reputationReq, supercraftable));
        } catch (IllegalArgumentException | ArithmeticException _) {
            return Optional.empty();
        }
    }

    private static Optional<NeuForgeRecipe> parseForgeRecipe(
        JsonObject obj,
        String defaultOutputId,
        @Nullable String craftText
    ) {
        String outputId = readString(obj, "overrideOutputId").orElse(defaultOutputId).strip();
        if (outputId.isBlank()) {
            return Optional.empty();
        }

        int outputCount = 1;
        if (obj.has("count") && !obj.get("count").isJsonNull()) {
            var parsed = readExactInt(obj.get("count"), 1);
            if (parsed.isEmpty()) {
                return Optional.empty();
            }
            outputCount = parsed.getAsInt();
        }

        var duration = readExactInt(obj.get("duration"), 0);
        if (duration.isEmpty()) {
            return Optional.empty();
        }

        var inputs = parseCostArray(obj.get("inputs"));
        if (inputs.isEmpty()) {
            return Optional.empty();
        }

        try {
            return Optional.of(new NeuForgeRecipe(
                outputId, outputCount, inputs.get(), duration.getAsInt(), craftText));
        } catch (IllegalArgumentException _) {
            return Optional.empty();
        }
    }

    private static Optional<NeuNpcShopOffer> parseNpcShopOffer(JsonObject obj, MerchantMeta merchant) {
        var costs = parseCostArray(obj.get("cost"));
        if (costs.isEmpty()) {
            return Optional.empty();
        }

        var result = readString(obj, "result").flatMap(NeuIndexParser::parseIngredientToken);
        if (result.isEmpty()) {
            return Optional.empty();
        }

        try {
            return Optional.of(new NeuNpcShopOffer(
                merchant.id(),
                merchant.displayName(),
                merchant.island(),
                merchant.coordinates(),
                result.get().itemId(),
                result.get().count(),
                costs.get()));
        } catch (IllegalArgumentException _) {
            return Optional.empty();
        }
    }

    private static Optional<List<NeuCost>> parseCostArray(@Nullable JsonElement el) {
        if (el == null || !el.isJsonArray()) {
            return Optional.empty();
        }
        JsonArray array = el.getAsJsonArray();
        if (array.isEmpty()) {
            return Optional.empty();
        }
        var costs = new ArrayList<NeuCost>(array.size());
        for (JsonElement item : array) {
            if (item == null || !item.isJsonPrimitive() || !item.getAsJsonPrimitive().isString()) {
                return Optional.empty();
            }
            var parsed = parseCostToken(item.getAsString());
            if (parsed.isEmpty()) {
                return Optional.empty();
            }
            costs.add(parsed.get());
        }
        return Optional.of(List.copyOf(costs));
    }

    static Optional<NeuCraftingRecipe.Ingredient> parseIngredientToken(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return Optional.empty();
        }
        String trimmed = rawToken.strip();
        int colon = trimmed.lastIndexOf(':');
        if (colon < 0) {
            return Optional.of(new NeuCraftingRecipe.Ingredient(trimmed, 1));
        }
        String itemId = trimmed.substring(0, colon).strip();
        String qtyText = trimmed.substring(colon + 1).strip();
        if (itemId.isEmpty() || qtyText.isEmpty()) {
            return Optional.empty();
        }
        var exactInt = parseExactInt(qtyText, 1);
        return exactInt.isPresent()
            ? Optional.of(new NeuCraftingRecipe.Ingredient(itemId, exactInt.getAsInt()))
            : Optional.empty();
    }

    static Optional<NeuCost> parseCostToken(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return Optional.empty();
        }
        String trimmed = rawToken.strip();
        String id;
        double amount;

        int colon = trimmed.lastIndexOf(':');
        if (colon < 0) {
            id = trimmed;
            amount = 1.0;
        } else {
            id = trimmed.substring(0, colon).strip();
            String qtyText = trimmed.substring(colon + 1).strip();
            if (id.isEmpty() || qtyText.isEmpty()) {
                return Optional.empty();
            }
            if (NeuCost.classify(id) == NeuCost.CostKind.Item) {
                var parsedInt = parseExactInt(qtyText, 1);
                if (parsedInt.isEmpty()) {
                    return Optional.empty();
                }
                amount = parsedInt.getAsInt();
            } else {
                var parsed = parseUnsignedDouble(qtyText);
                if (parsed.isEmpty()) {
                    return Optional.empty();
                }
                amount = parsed.getAsDouble();
            }
        }

        if (id.isEmpty()) {
            return Optional.empty();
        }
        try {
            return Optional.of(NeuCost.of(id, amount));
        } catch (IllegalArgumentException _) {
            return Optional.empty();
        }
    }

    private static OptionalDouble parseUnsignedDouble(String text) {
        if (text.isEmpty()) {
            return OptionalDouble.empty();
        }
        boolean seenDot = false;
        boolean seenDigit = false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch >= '0' && ch <= '9') {
                seenDigit = true;
            } else if (ch == '.' && !seenDot) {
                seenDot = true;
            } else {
                return OptionalDouble.empty();
            }
        }
        if (!seenDigit) {
            return OptionalDouble.empty();
        }
        try {
            double value = Double.parseDouble(text);
            return Double.isFinite(value) && value >= 0.0 ? OptionalDouble.of(value) : OptionalDouble.empty();
        } catch (NumberFormatException _) {
            return OptionalDouble.empty();
        }
    }

    private static OptionalInt readExactInt(@Nullable JsonElement el, int min) {
        if (el == null || !el.isJsonPrimitive() || !el.getAsJsonPrimitive().isNumber()) {
            return OptionalInt.empty();
        }
        return parseExactInt(el.getAsJsonPrimitive().getAsString().strip(), min);
    }

    private static OptionalInt parseExactInt(String text, int min) {
        if (text.isEmpty()) {
            return OptionalInt.empty();
        }
        int start = 0;
        boolean negative = text.charAt(0) == '-';
        if (negative) {
            if (min >= 0 || text.length() == 1) {
                return OptionalInt.empty();
            }
            start = 1;
        }
        int dot = text.indexOf('.', start);
        String intPart = dot < 0 ? text.substring(start) : text.substring(start, dot);
        if (dot >= 0) {
            for (int i = dot + 1; i < text.length(); i++) {
                if (text.charAt(i) != '0') {
                    return OptionalInt.empty();
                }
            }
        }
        if (intPart.isEmpty() && (dot < 0 || dot == text.length() - 1)) {
            return OptionalInt.empty();
        }
        for (int i = 0; i < intPart.length(); i++) {
            char ch = intPart.charAt(i);
            if (ch < '0' || ch > '9') {
                return OptionalInt.empty();
            }
        }
        if (intPart.isEmpty()) {
            return 0 >= min ? OptionalInt.of(0) : OptionalInt.empty();
        }
        try {
            int value = Integer.parseInt(negative ? "-" + intPart : intPart);
            return value >= min ? OptionalInt.of(value) : OptionalInt.empty();
        } catch (NumberFormatException _) {
            return OptionalInt.empty();
        }
    }

    private static MerchantMeta extractMerchantMeta(JsonObject item, String internalName) {
        String rawDisplay = readString(item, "displayname").orElse(internalName);
        String cleanedName = Utils.cleanDisplayName(rawDisplay).strip();
        if (cleanedName.isBlank()) {
            cleanedName = internalName;
        }
        @Nullable
        String island = readString(item, "island").orElse(null);

        NeuNpcShopOffer.@Nullable Coordinates coords = null;
        var x = readExactInt(item.get("x"), Integer.MIN_VALUE);
        var y = readExactInt(item.get("y"), Integer.MIN_VALUE);
        var z = readExactInt(item.get("z"), Integer.MIN_VALUE);
        if (x.isPresent() && y.isPresent() && z.isPresent()) {
            coords = new NeuNpcShopOffer.Coordinates(x.getAsInt(), y.getAsInt(), z.getAsInt());
        }
        return new MerchantMeta(internalName, cleanedName, island, coords);
    }

    private static Map<String, String> parseBazaarStocks(NeuArchiveZip archive) throws IOException {
        var stockEntry = archive.entry("constants/bazaarstocks.json");
        if (stockEntry.isEmpty()) {
            return Map.of();
        }
        String raw = archive.readEntryUtf8(stockEntry.get());
        JsonElement parsed;
        try {
            parsed = GSON.fromJson(raw, JsonElement.class);
        } catch (RuntimeException err) {
            throw new IOException("Malformed constants/bazaarstocks.json: " + err.getMessage(), err);
        }
        if (parsed == null || !parsed.isJsonArray()) {
            throw new IOException("constants/bazaarstocks.json must be a JSON array");
        }
        var map = new TreeMap<String, String>();
        for (JsonElement element : parsed.getAsJsonArray()) {
            if (element == null || !element.isJsonObject()) {
                throw new IOException("constants/bazaarstocks.json contains a non-object entry");
            }
            JsonObject obj = element.getAsJsonObject();
            var stock = readString(obj, "stock");
            var id = readString(obj, "id");
            if (stock.isPresent() && id.isPresent()) {
                map.put(stock.get(), id.get());
            }
        }
        return Map.copyOf(map);
    }

    private static Optional<String> readString(JsonObject obj, String field) {
        JsonElement el = obj.get(field);
        if (el == null || !el.isJsonPrimitive() || !el.getAsJsonPrimitive().isString()) {
            return Optional.empty();
        }
        String value = el.getAsString().strip();
        return value.isEmpty() ? Optional.empty() : Optional.of(value);
    }

    private static String itemIdFromPath(String itemPath) {
        int start = itemPath.startsWith("items/") ? "items/".length() : 0;
        int end = itemPath.endsWith(".json") ? itemPath.length() - ".json".length() : itemPath.length();
        return end > start ? itemPath.substring(start, end) : "";
    }

    private static void recordAnomaly(List<String> samples, String detail) {
        if (samples.size() < ANOMALY_LOG_SAMPLE_LIMIT) {
            samples.add(detail);
        }
    }

    private record MerchantMeta(
        String id,
        String displayName,
        @Nullable String island,
        NeuNpcShopOffer.@Nullable Coordinates coordinates
    ) {}
}
