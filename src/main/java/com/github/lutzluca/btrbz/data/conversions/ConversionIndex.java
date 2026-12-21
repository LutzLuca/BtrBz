package com.github.lutzluca.btrbz.data.conversions;

import com.github.lutzluca.btrbz.data.IndexedProduct;
import com.github.lutzluca.btrbz.utils.Utils;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.Getter;
import lombok.experimental.Accessors;

@Accessors(fluent = true)
public final class ConversionIndex {

    public static final int SCHEMA_VERSION = 2;

    private static final ConversionIndex EMPTY = new ConversionIndex(
        SCHEMA_VERSION,
        0,
        Instant.EPOCH.toString(),
        null,
        Map.of(),
        Set.of());

    @Getter
    private final int schemaVersion;

    @Getter
    private final int builderVersion;

    @Getter
    private final String generatedAt;
    private final String neuCommit;

    @Getter
    private final Map<String, ConversionProductEntry> products;

    @Getter
    private final Set<String> missingProductIds;

    @Getter
    private final Set<String> prunedProductIds;
    private final Map<String, IndexedProduct> indexedProducts;
    private final List<IndexedProduct> allProductsList;
    private final SearchEntry[] searchEntries;
    private final Map<String, List<IndexedProduct>> normalizedNameIndex;

    public ConversionIndex(
        int schemaVersion,
        String generatedAt,
        String neuCommit,
        Map<String, ConversionProductEntry> products
    ) {
        this(schemaVersion, 0, generatedAt, neuCommit, products);
    }

    public ConversionIndex(
        int schemaVersion,
        int builderVersion,
        String generatedAt,
        String neuCommit,
        Map<String, ConversionProductEntry> products
    ) {
        this(schemaVersion, builderVersion, generatedAt, neuCommit, products, Set.of(), Set.of());
    }

    public ConversionIndex(
        int schemaVersion,
        int builderVersion,
        String generatedAt,
        String neuCommit,
        Map<String, ConversionProductEntry> products,
        Set<String> missingProductIds
    ) {
        this(schemaVersion, builderVersion, generatedAt, neuCommit, products, missingProductIds, Set.of());
    }

    public ConversionIndex(
        int schemaVersion,
        int builderVersion,
        String generatedAt,
        String neuCommit,
        Map<String, ConversionProductEntry> products,
        Set<String> missingProductIds,
        Set<String> prunedProductIds
    ) {
        if (schemaVersion != SCHEMA_VERSION) {
            throw new IllegalArgumentException("Unsupported conversion index schema version: " + schemaVersion);
        }
        if (builderVersion < 0) {
            throw new IllegalArgumentException("builderVersion must not be negative");
        }

        this.schemaVersion = schemaVersion;
        this.builderVersion = builderVersion;
        this.generatedAt = generatedAt == null || generatedAt.isBlank()
            ? Instant.now().toString()
            : generatedAt;
        this.neuCommit = neuCommit == null || neuCommit.isBlank() ? null : neuCommit;
        this.products = Collections.unmodifiableMap(new LinkedHashMap<>(
            products == null ? Map.of() : products));
        this.missingProductIds = Set.copyOf(
            missingProductIds == null ? Set.of() : missingProductIds);
        this.prunedProductIds = Set.copyOf(
            prunedProductIds == null ? Set.of() : prunedProductIds);
        var indexed = new LinkedHashMap<String, IndexedProduct>(this.products.size());
        var allList = new ArrayList<IndexedProduct>(this.products.size());
        var entries = new SearchEntry[this.products.size()];
        int idx = 0;
        for (var mapEntry : this.products.entrySet()) {
            var productId = mapEntry.getKey();
            var entry = mapEntry.getValue();
            var indexedProduct = toIndexedProduct(productId, entry);
            indexed.put(productId, indexedProduct);
            allList.add(indexedProduct);
            var normalizedName = Utils.normalizeDisplayName(indexedProduct.strippedName());
            entries[idx++] = new SearchEntry(
                indexedProduct,
                normalizedName,
                splitSingleSpaces(normalizedName));
        }
        this.indexedProducts = Collections.unmodifiableMap(indexed);
        this.allProductsList = List.copyOf(allList);
        this.searchEntries = entries;
        this.normalizedNameIndex = buildNameIndex(this.products, this.indexedProducts);
    }

    public static ConversionIndex empty() {
        return EMPTY;
    }

    public Optional<String> neuCommit() {
        return Optional.ofNullable(this.neuCommit);
    }

    public boolean isComplete() {
        return this.missingProductIds.isEmpty();
    }

    public int size() {
        return this.products.size();
    }

    public boolean isEmpty() {
        return this.products.isEmpty();
    }

    public Optional<IndexedProduct> product(String productId) {
        return Optional.ofNullable(this.indexedProducts.get(productId));
    }

    public Optional<ProductStackData> productStackData(String productId) {
        return Optional
            .ofNullable(this.products.get(productId))
            .map(ConversionProductEntry::itemStack);
    }

    public Optional<LegacyProductStackData> legacyProductStackData(String productId) {
        return Optional
            .ofNullable(this.products.get(productId))
            .map(ConversionProductEntry::legacyItemStack);
    }

    public List<IndexedProduct> allProducts() {
        return this.allProductsList;
    }

    /** Searches display names, with an exact product id accepted as a secondary convenience. */
    public List<IndexedProduct> searchProducts(String query) {
        var normalizedQuery = Utils.normalizeDisplayName(query);
        if (normalizedQuery.isEmpty()) {
            return List.of();
        }

        String[] queryTokens = splitSingleSpaces(normalizedQuery);
        var scratch = new EditDistanceScratch();
        var matches = new ArrayList<ProductSearchMatch>();
        for (var entry : this.searchEntries) {
            var match = ProductSearchMatch.match(entry, normalizedQuery, queryTokens, scratch);
            if (match != null) {
                matches.add(match);
            }
        }
        if (matches.isEmpty()) {
            return List.of();
        }
        matches.sort(ProductSearchMatch.ORDER);
        var result = new ArrayList<IndexedProduct>(matches.size());
        for (var match : matches) {
            result.add(match.product());
        }
        return List.copyOf(result);
    }

    public Optional<IndexedProduct> uniqueProductByName(String displayName) {
        var matches = this.effectiveMatchesByName(displayName);
        return matches.size() == 1
            ? Optional.of(matches.getFirst())
            : Optional.empty();
    }

    public boolean hasAmbiguousName(String displayName) {
        return this.effectiveMatchesByName(displayName).size() > 1;
    }

    private List<IndexedProduct> effectiveMatchesByName(String displayName) {
        var normalized = Utils.normalizeDisplayName(displayName);
        if (normalized.isEmpty()) {
            return List.of();
        }

        var matches = this.normalizedNameIndex.get(normalized);
        if (matches == null || matches.size() <= 1) {
            return matches == null ? List.of() : matches;
        }

        // Authoritative NEU-backed entries take precedence over synthesized Derived fallbacks
        // when legacy Bazaar product ids share a display name with an active reworked product.
        var neuMatches = matches.stream()
            .filter(product -> {
                var entry = this.products.get(product.productId());
                return entry != null && entry.source() instanceof ProductNameSource.Neu;
            })
            .toList();
        return neuMatches.isEmpty() ? matches : neuMatches;
    }

    public ConversionSourceCounts sourceCounts() {
        var neu = 0;
        var derived = 0;

        for (var entry : this.products.values()) {
            switch (entry.source()) {
                case ProductNameSource.Neu _ -> neu++;
                case ProductNameSource.Derived _ -> derived++;
            }
        }

        return new ConversionSourceCounts(neu, derived);
    }

    private static Map<String, List<IndexedProduct>> buildNameIndex(
        Map<String, ConversionProductEntry> products,
        Map<String, IndexedProduct> indexedProducts
    ) {
        var index = new HashMap<String, List<IndexedProduct>>();
        products.forEach((productId, entry) -> {
            var normalized = Utils.normalizeDisplayName(entry.strippedName());
            if (normalized.isEmpty()) {
                return;
            }
            index.computeIfAbsent(normalized, _ -> new ArrayList<>())
                .add(indexedProducts.get(productId));
        });
        index.replaceAll((_, refs) -> Collections.unmodifiableList(refs));
        return Collections.unmodifiableMap(index);
    }

    private static String[] splitSingleSpaces(String normalized) {
        if (normalized.isEmpty()) {
            return new String[0];
        }
        int tokens = 1;
        int len = normalized.length();
        for (int i = 0; i < len; i++) {
            if (normalized.charAt(i) == ' ') {
                tokens++;
            }
        }
        if (tokens == 1) {
            return new String[]{normalized};
        }
        String[] result = new String[tokens];
        int start = 0;
        int out = 0;
        for (int i = 0; i < len; i++) {
            if (normalized.charAt(i) == ' ') {
                result[out++] = normalized.substring(start, i);
                start = i + 1;
            }
        }
        result[out] = normalized.substring(start);
        return result;
    }

    private static IndexedProduct toIndexedProduct(String productId, ConversionProductEntry entry) {
        return new IndexedProduct(productId, entry.formattedName());
    }

    private record SearchEntry(IndexedProduct product, String normalizedName, String[] nameTokens) {}

    private static final class EditDistanceScratch {
        private int[] rowA = new int[32];
        private int[] rowB = new int[32];
        private int[] rowC = new int[32];

        void ensureCapacity(int size) {
            if (this.rowA.length < size) {
                int next = Math.max(size, this.rowA.length * 2);
                this.rowA = new int[next];
                this.rowB = new int[next];
                this.rowC = new int[next];
            }
        }
    }

    private record ProductSearchMatch(IndexedProduct product, int kind, int distance, String normalizedName) {

        private static final Comparator<ProductSearchMatch> ORDER = Comparator
            .comparingInt(ProductSearchMatch::kind)
            .thenComparingInt(ProductSearchMatch::distance)
            .thenComparing(ProductSearchMatch::normalizedName)
            .thenComparing(match -> match.product().productId());

        private static ProductSearchMatch match(
            SearchEntry entry,
            String query,
            String[] queryTokens,
            EditDistanceScratch scratch
        ) {
            var product = entry.product();
            var name = entry.normalizedName();
            if (name.equals(query)) {
                return new ProductSearchMatch(product, 0, 0, name);
            }
            if (name.startsWith(query)) {
                return new ProductSearchMatch(product, 1, 0, name);
            }
            if (name.contains(query)) {
                return new ProductSearchMatch(product, 2, 0, name);
            }
            if (product.productId().equalsIgnoreCase(query)) {
                return new ProductSearchMatch(product, 3, 0, name);
            }

            int distance = tokenDistance(queryTokens, entry.nameTokens(), scratch);
            return distance < 0 ? null : new ProductSearchMatch(product, 4, distance, name);
        }

        private static int tokenDistance(
            String[] queryTokens,
            String[] nameTokens,
            EditDistanceScratch scratch
        ) {
            int total = 0;
            for (var queryToken : queryTokens) {
                int limit = Math.max(1, queryToken.length() / 3);
                int closest = limit + 1;
                for (var nameToken : nameTokens) {
                    int d = editDistance(queryToken, nameToken, limit, scratch);
                    if (d < closest) {
                        closest = d;
                        if (closest == 0) {
                            break;
                        }
                    }
                }
                if (closest > limit) {
                    return -1;
                }
                total += closest;
            }
            return total;
        }

        /** Optimal-string-alignment distance, bounded so searches cannot become unexpectedly expensive. */
        private static int editDistance(String left, String right, int limit, EditDistanceScratch scratch) {
            int leftLen = left.length();
            int rightLen = right.length();
            if (Math.abs(leftLen - rightLen) > limit) {
                return limit + 1;
            }
            if (left.equals(right)) {
                return 0;
            }

            scratch.ensureCapacity(rightLen + 1);
            int[] previousPrevious = scratch.rowA;
            int[] previous = scratch.rowB;
            int[] current = scratch.rowC;
            for (int column = 0; column <= rightLen; column++) {
                previous[column] = column;
            }

            for (int row = 1; row <= leftLen; row++) {
                char leftChar = left.charAt(row - 1);
                char prevLeftChar = row > 1 ? left.charAt(row - 2) : 0;
                current[0] = row;
                int rowMinimum = row;
                for (int column = 1; column <= rightLen; column++) {
                    char rightChar = right.charAt(column - 1);
                    int substitution = leftChar == rightChar ? 0 : 1;
                    int val = Math.min(
                        Math.min(previous[column] + 1, current[column - 1] + 1),
                        previous[column - 1] + substitution);
                    if (row > 1
                        && column > 1
                        && leftChar == right.charAt(column - 2)
                        && prevLeftChar == rightChar) {
                        val = Math.min(val, previousPrevious[column - 2] + 1);
                    }
                    current[column] = val;
                    if (val < rowMinimum) {
                        rowMinimum = val;
                    }
                }
                if (rowMinimum > limit) {
                    return limit + 1;
                }
                int[] recycled = previousPrevious;
                previousPrevious = previous;
                previous = current;
                current = recycled;
            }
            return previous[rightLen] <= limit ? previous[rightLen] : limit + 1;
        }
    }
}
