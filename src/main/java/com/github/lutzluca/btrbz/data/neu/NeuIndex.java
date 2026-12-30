package com.github.lutzluca.btrbz.data.neu;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.jspecify.annotations.Nullable;

/**
 * Immutable, versioned local index of NotEnoughUpdates crafting recipes, Forge jobs, NPC shop
 * offers, and Bazaar stock aliases.
 */
public final class NeuIndex {

    public static final int SCHEMA_VERSION = 1;
    public static final int BUILDER_VERSION = 1;

    private static final NeuIndex EMPTY = new NeuIndex(
        SCHEMA_VERSION,
        0,
        Instant.EPOCH,
        Instant.EPOCH,
        null,
        List.of(),
        List.of(),
        List.of(),
        Map.of(),
        ParseSummary.EMPTY);

    private final int schemaVersion;
    private final int builderVersion;
    private final Instant generatedAt;
    private final Instant lastCheckedAt;
    private final @Nullable NeuAttribution attribution;
    private final List<NeuCraftingRecipe> craftingRecipes;
    private final List<NeuForgeRecipe> forgeRecipes;
    private final List<NeuNpcShopOffer> npcShopOffers;
    private final Map<String, String> stockToNeuId;
    private final ParseSummary parseSummary;

    private final Map<String, List<NeuCraftingRecipe>> craftingByOutput;
    private final Map<String, List<NeuForgeRecipe>> forgeByOutput;
    private final Map<String, List<NeuNpcShopOffer>> npcOffersByResult;
    private final Map<String, List<NeuNpcShopOffer>> npcOffersByMerchant;
    private final Map<String, List<String>> neuIdToStocks;
    private final Set<String> knownCanonicalIds;

    public record ParseSummary(
        int scannedItemFiles,
        int skippedMalformedItems,
        int skippedMalformedRecipes,
        int deduplicatedCraftingRecipes
    ) {

        public static final ParseSummary EMPTY = new ParseSummary(0, 0, 0, 0);

        public ParseSummary {
            if (scannedItemFiles < 0
                || skippedMalformedItems < 0
                || skippedMalformedRecipes < 0
                || deduplicatedCraftingRecipes < 0) {
                throw new IllegalArgumentException("Parse summary counts must not be negative");
            }
        }
    }

    public NeuIndex(
        int schemaVersion,
        int builderVersion,
        Instant generatedAt,
        Instant lastCheckedAt,
        @Nullable NeuAttribution attribution,
        List<NeuCraftingRecipe> craftingRecipes,
        List<NeuForgeRecipe> forgeRecipes,
        List<NeuNpcShopOffer> npcShopOffers,
        Map<String, String> stockToNeuId,
        ParseSummary parseSummary
    ) {
        if (schemaVersion != SCHEMA_VERSION) {
            throw new IllegalArgumentException("Unsupported NEU index schema version: " + schemaVersion);
        }
        if (builderVersion < 0) {
            throw new IllegalArgumentException("builderVersion must not be negative");
        }
        Objects.requireNonNull(generatedAt, "generatedAt");
        Objects.requireNonNull(lastCheckedAt, "lastCheckedAt");
        Objects.requireNonNull(parseSummary, "parseSummary");

        this.schemaVersion = schemaVersion;
        this.builderVersion = builderVersion;
        this.generatedAt = generatedAt;
        this.lastCheckedAt = lastCheckedAt;
        this.attribution = attribution;
        this.craftingRecipes = List.copyOf(craftingRecipes);
        this.forgeRecipes = List.copyOf(forgeRecipes);
        this.npcShopOffers = List.copyOf(npcShopOffers);
        this.parseSummary = parseSummary;

        var normalizedStocks = new TreeMap<String, String>();
        var reverseStocks = new TreeMap<String, TreeSet<String>>();
        var canonicalIds = new HashSet<String>();
        for (var entry : stockToNeuId.entrySet()) {
            String stock = entry.getKey();
            String neuId = entry.getValue();
            if (stock != null && !stock.isBlank() && neuId != null && !neuId.isBlank()) {
                String trimmedStock = stock.trim();
                String trimmedNeuId = neuId.trim();
                normalizedStocks.put(trimmedStock, trimmedNeuId);
                reverseStocks.computeIfAbsent(trimmedNeuId, _ -> new TreeSet<>()).add(trimmedStock);
                canonicalIds.add(trimmedNeuId);
            }
        }
        this.stockToNeuId = Collections.unmodifiableMap(normalizedStocks);

        var reverseImmutable = new LinkedHashMap<String, List<String>>(reverseStocks.size());
        for (var entry : reverseStocks.entrySet()) {
            reverseImmutable.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        this.neuIdToStocks = Collections.unmodifiableMap(reverseImmutable);

        var craftMap = new LinkedHashMap<String, List<NeuCraftingRecipe>>();
        for (var recipe : this.craftingRecipes) {
            craftMap.computeIfAbsent(recipe.outputItemId(), _ -> new ArrayList<>()).add(recipe);
            canonicalIds.add(recipe.outputItemId());
            for (var slot : recipe.gridSlots()) {
                canonicalIds.add(slot.ingredient().itemId());
            }
        }
        craftMap.replaceAll((_, list) -> List.copyOf(list));
        this.craftingByOutput = Collections.unmodifiableMap(craftMap);

        var forgeMap = new LinkedHashMap<String, List<NeuForgeRecipe>>();
        for (var recipe : this.forgeRecipes) {
            forgeMap.computeIfAbsent(recipe.outputItemId(), _ -> new ArrayList<>()).add(recipe);
            canonicalIds.add(recipe.outputItemId());
            for (var input : recipe.inputs()) {
                if (input.isItem()) {
                    canonicalIds.add(input.id());
                }
            }
        }
        forgeMap.replaceAll((_, list) -> List.copyOf(list));
        this.forgeByOutput = Collections.unmodifiableMap(forgeMap);

        var offerByResult = new LinkedHashMap<String, List<NeuNpcShopOffer>>();
        var offerByMerchant = new LinkedHashMap<String, List<NeuNpcShopOffer>>();
        for (var offer : this.npcShopOffers) {
            offerByResult.computeIfAbsent(offer.resultItemId(), _ -> new ArrayList<>()).add(offer);
            offerByMerchant.computeIfAbsent(offer.merchantId(), _ -> new ArrayList<>()).add(offer);
            canonicalIds.add(offer.resultItemId());
            for (var cost : offer.costs()) {
                if (cost.isItem()) {
                    canonicalIds.add(cost.id());
                }
            }
        }
        offerByResult.replaceAll((_, list) -> List.copyOf(list));
        offerByMerchant.replaceAll((_, list) -> List.copyOf(list));
        this.npcOffersByResult = Collections.unmodifiableMap(offerByResult);
        this.npcOffersByMerchant = Collections.unmodifiableMap(offerByMerchant);
        this.knownCanonicalIds = Set.copyOf(canonicalIds);
    }

    private NeuIndex(NeuIndex source, Instant checkedAt) {
        this.schemaVersion = source.schemaVersion;
        this.builderVersion = source.builderVersion;
        this.generatedAt = source.generatedAt;
        this.lastCheckedAt = Objects.requireNonNull(checkedAt, "checkedAt");
        this.attribution = source.attribution;
        this.craftingRecipes = source.craftingRecipes;
        this.forgeRecipes = source.forgeRecipes;
        this.npcShopOffers = source.npcShopOffers;
        this.stockToNeuId = source.stockToNeuId;
        this.parseSummary = source.parseSummary;
        this.craftingByOutput = source.craftingByOutput;
        this.forgeByOutput = source.forgeByOutput;
        this.npcOffersByResult = source.npcOffersByResult;
        this.npcOffersByMerchant = source.npcOffersByMerchant;
        this.neuIdToStocks = source.neuIdToStocks;
        this.knownCanonicalIds = source.knownCanonicalIds;
    }

    public static NeuIndex empty() {
        return EMPTY;
    }

    public int schemaVersion() {
        return this.schemaVersion;
    }

    public int builderVersion() {
        return this.builderVersion;
    }

    public Instant generatedAt() {
        return this.generatedAt;
    }

    public Instant lastCheckedAt() {
        return this.lastCheckedAt;
    }

    public Optional<NeuAttribution> attribution() {
        return Optional.ofNullable(this.attribution);
    }

    public Optional<String> neuCommit() {
        return this.attribution == null ? Optional.empty() : Optional.of(this.attribution.commit());
    }

    public List<NeuCraftingRecipe> craftingRecipes() {
        return this.craftingRecipes;
    }

    public List<NeuForgeRecipe> forgeRecipes() {
        return this.forgeRecipes;
    }

    public List<NeuNpcShopOffer> npcShopOffers() {
        return this.npcShopOffers;
    }

    public Map<String, String> stockToNeuId() {
        return this.stockToNeuId;
    }

    public ParseSummary parseSummary() {
        return this.parseSummary;
    }

    public boolean isEmpty() {
        return this.craftingRecipes.isEmpty()
            && this.forgeRecipes.isEmpty()
            && this.npcShopOffers.isEmpty();
    }

    public boolean hasRequiredFamilies() {
        return !this.craftingRecipes.isEmpty()
            && !this.forgeRecipes.isEmpty()
            && !this.npcShopOffers.isEmpty();
    }

    /**
     * Resolves a raw Hypixel, Bazaar, or NEU item ID to its canonical NEU item ID if present in
     * this index. Uses exact match first, then {@code bazaarstocks.json}, numeric colon-to-hyphen
     * normalization, and explicit {@code ENCHANTMENT_<NAME>_<LVL>} translation.
     */
    public Optional<String> resolveCanonicalId(@Nullable String rawId) {
        for (String candidate : NeuIdCandidates.candidatesForId(rawId, this.stockToNeuId)) {
            if (this.knownCanonicalIds.contains(candidate)) {
                return Optional.of(candidate);
            }
        }
        return Optional.empty();
    }

    public List<NeuCraftingRecipe> craftingRecipesFor(@Nullable String rawItemId) {
        return this.resolveCanonicalId(rawItemId)
            .map(id -> this.craftingByOutput.getOrDefault(id, List.of()))
            .orElse(List.of());
    }

    public List<NeuForgeRecipe> forgeRecipesFor(@Nullable String rawItemId) {
        return this.resolveCanonicalId(rawItemId)
            .map(id -> this.forgeByOutput.getOrDefault(id, List.of()))
            .orElse(List.of());
    }

    public List<NeuNpcShopOffer> npcShopOffersFor(@Nullable String rawItemId) {
        return this.resolveCanonicalId(rawItemId)
            .map(id -> this.npcOffersByResult.getOrDefault(id, List.of()))
            .orElse(List.of());
    }

    public List<NeuNpcShopOffer> npcShopOffersByMerchant(@Nullable String merchantId) {
        if (merchantId == null || merchantId.isBlank()) {
            return List.of();
        }
        String trimmed = merchantId.trim();
        var direct = this.npcOffersByMerchant.get(trimmed);
        if (direct != null) {
            return direct;
        }
        return this.npcOffersByMerchant.getOrDefault(trimmed.toUpperCase(Locale.ROOT), List.of());
    }

    /**
     * Returns all Bazaar stock IDs mapped to a canonical NEU ID (sorted). Preserves ambiguous
     * reverse mappings explicitly instead of collapsing them.
     */
    public List<String> bazaarStockIdsForNeuId(@Nullable String neuId) {
        if (neuId == null || neuId.isBlank()) {
            return List.of();
        }
        return this.neuIdToStocks.getOrDefault(neuId.trim(), List.of());
    }

    public NeuIndex withLastCheckedAt(Instant checkedAt) {
        return new NeuIndex(this, checkedAt);
    }
}
