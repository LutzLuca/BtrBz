package com.github.lutzluca.btrbz.data.conversions;

import com.google.gson.stream.JsonReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.StringReader;
import java.net.http.HttpHeaders;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class RemoteNeuConversionIndexBuilderTest {

    @ParameterizedTest(name = "{0}")
    @MethodSource("reuseCases")
    void reusesOnlyCompleteCurrentEntriesAtTheSameCommit(
        String description,
        ConversionIndex current,
        String nextCommit,
        Set<String> products,
        boolean expected
    ) {
        Assertions.assertEquals(expected, ConversionIndexReconciler.shouldReuseNeuEntries(
            current, nextCommit, products, Set.of(), RemoteNeuConversionIndexBuilder.BUILDER_VERSION));
    }

    private static Stream<Arguments> reuseCases() {
        var entries = Map.of("NEU_PRODUCT",
            new ConversionProductEntry("Neu Product", new ProductNameSource.Neu("NEU_PRODUCT")));
        var current = indexWithNeuCommit("abc", entries);
        return Stream.of(
            Arguments.of("matching commit with covered products",
                current, "abc", Set.of("NEU_PRODUCT"), true),
            Arguments.of("new product despite matching commit",
                current, "abc", Set.of("NEU_PRODUCT", "NEW_NEU_PRODUCT"), false),
            Arguments.of("changed commit",
                indexWithNeuCommit("old", entries), "new", Set.of("NEU_PRODUCT"), false),
            Arguments.of("changed builder version",
                new ConversionIndex(ConversionIndex.SCHEMA_VERSION, 0, "now", "abc", entries),
                "abc", Set.of("NEU_PRODUCT"), false),
            Arguments.of("incomplete current index",
                new ConversionIndex(ConversionIndex.SCHEMA_VERSION,
                    RemoteNeuConversionIndexBuilder.BUILDER_VERSION, "now", "abc",
                    entries, Set.of("MISSING_PRODUCT")),
                "abc", Set.of("NEU_PRODUCT"), false));
    }

    @Test
    void reusesPrunedEntriesUntilTheyBecomeLiveOrCatalogShrinks() {
        var entries = Map.of(
            "ENCHANTMENT_LOOTING_NEW_7",
            new ConversionProductEntry("Looting VII", new ProductNameSource.Neu("LOOTING_NEW;7")));
        var current = new ConversionIndex(
            ConversionIndex.SCHEMA_VERSION,
            RemoteNeuConversionIndexBuilder.BUILDER_VERSION,
            "now",
            "abc",
            entries,
            Set.of(),
            Set.of("ENCHANTMENT_LOOTING_7"));

        Assertions.assertTrue(ConversionIndexReconciler.shouldReuseNeuEntries(
            current,
            "abc",
            Set.of("ENCHANTMENT_LOOTING_NEW_7", "ENCHANTMENT_LOOTING_7"),
            Set.of("ENCHANTMENT_LOOTING_NEW_7"),
            RemoteNeuConversionIndexBuilder.BUILDER_VERSION));
        Assertions.assertFalse(ConversionIndexReconciler.shouldReuseNeuEntries(
            current,
            "abc",
            Set.of("ENCHANTMENT_LOOTING_NEW_7", "ENCHANTMENT_LOOTING_7"),
            Set.of("ENCHANTMENT_LOOTING_NEW_7", "ENCHANTMENT_LOOTING_7"),
            RemoteNeuConversionIndexBuilder.BUILDER_VERSION));
        Assertions.assertFalse(ConversionIndexReconciler.shouldReuseNeuEntries(
            current,
            "abc",
            Set.of("ENCHANTMENT_LOOTING_7"),
            Set.of(),
            RemoteNeuConversionIndexBuilder.BUILDER_VERSION));
    }

    @ParameterizedTest(name = "partial index allowed={0}")
    @ValueSource(booleans = {false, true})
    void enforcesThePartialIndexPolicy(boolean allowPartial) throws Exception {
        var productIds = Set.of("KNOWN", "MISSING");
        var products = Map.of("KNOWN",
            new ConversionProductEntry("Known", new ProductNameSource.Neu("KNOWN")));

        if (allowPartial) {
            Assertions.assertEquals(Set.of("MISSING"),
                ConversionIndexReconciler.validateCompleteIndex(productIds, products, true, 0));
        } else {
            Assertions.assertThrows(ConversionRefreshException.class,
                () -> ConversionIndexReconciler.validateCompleteIndex(productIds, products, false, 0));
        }
    }

    @Test
    void carriesForwardOnlyMissingEntriesWithoutOverwritingFreshMappings() {
        var stale = new ConversionProductEntry("Stale", new ProductNameSource.Neu("STALE"));
        var current = indexWithNeuCommit("old", Map.of(
            "UPDATED", new ConversionProductEntry("Old Updated", new ProductNameSource.Neu("OLD_UPDATED")),
            "STALE", stale,
            "REMOVED", new ConversionProductEntry("Removed", new ProductNameSource.Neu("REMOVED"))));
        var freshUpdated = new ConversionProductEntry(
            "Fresh Updated", new ProductNameSource.Neu("FRESH_UPDATED"));
        var products = new LinkedHashMap<>(Map.of("UPDATED", freshUpdated));

        var carriedForward = ConversionIndexReconciler.carryForwardMissingEntries(
            current, products, Set.of("STALE"));

        Assertions.assertEquals(1, carriedForward);
        Assertions.assertEquals(Map.of("UPDATED", freshUpdated, "STALE", stale), products);
    }

    @ParameterizedTest(name = "{0}, {1} -> {2}")
    @CsvSource(delimiter = '|', value = {
        "\u00a7fEnchanted Book | \u00a79Quick Bite I | \u00a7fQuick Bite I",
        "\u00a7aEnchanted Book | \u00a79Quick Bite V | \u00a7aQuick Bite V",
        "\u00a7fEnchanted Book | \u00a7d\u00a7lBank III | \u00a7d\u00a7lBank III"
    })
    void formatsEnchantedBookNames(String genericBookName, String loreName, String expected) {
        Assertions.assertEquals(expected,
            NeuRepositoryArchive.formatEnchantedBookName(genericBookName, loreName));
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
        "ENCHANTMENT_CHAMPION_10, Champion X",
        "ENCHANTMENT_WITHER_HUNTER_0, Wither Hunter 0",
        "ESSENCE_WITHER,",
        "ENCHANTMENT_COUNTER_STRIKE_X,"
    })
    void derivesOnlyValidEnchantmentDisplayNames(String productId, String expected) {
        Assertions.assertEquals(Optional.ofNullable(expected),
            NeuRepositoryArchive.deriveEnchantmentDisplayName(productId));
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
        "ENCHANTMENT_LOOTING_NEW_7, LOOTING_NEW;7",
        "ENCHANTMENT_SMOLDERING_6, SMOLDERING;6",
        "ESSENCE_WITHER,",
        "ENCHANTMENT_COUNTER_STRIKE_X,"
    })
    void derivesNeuEnchantmentIds(String productId, String expected) {
        Assertions.assertEquals(Optional.ofNullable(expected),
            NeuRepositoryArchive.neuEnchantmentId(productId));
    }

    @Test
    void filtersInactiveBazaarProductsWhileKeepingQuietActiveProducts() throws Exception {
        String payload = """
            {
              "success": true,
              "products": {
                "ENCHANTMENT_LOOTING_7": {
                  "buy_summary": [],
                  "sell_summary": [],
                  "quick_status": {
                    "sellPrice": 0.0, "sellVolume": 0, "sellMovingWeek": 0, "sellOrders": 0,
                    "buyPrice": 0.0, "buyVolume": 0, "buyMovingWeek": 0, "buyOrders": 0
                  }
                },
                "ENCHANTMENT_LOOTING_NEW_7": {
                  "buy_summary": [{"amount": 1, "pricePerUnit": 25000000.0, "orders": 1}],
                  "sell_summary": [],
                  "quick_status": {
                    "sellPrice": 22000000.0, "sellVolume": 10, "sellMovingWeek": 100, "sellOrders": 5,
                    "buyPrice": 25000000.0, "buyVolume": 20, "buyMovingWeek": 200, "buyOrders": 10
                  }
                },
                "ENCHANTMENT_ULTIMATE_NO_PAIN_NO_GAIN_3": {
                  "buy_summary": [],
                  "sell_summary": [],
                  "quick_status": {
                    "sellPrice": 0.0, "sellVolume": 0, "sellMovingWeek": 5, "sellOrders": 0,
                    "buyPrice": 0.0, "buyVolume": 0, "buyMovingWeek": 0, "buyOrders": 0
                  }
                }
              }
            }
            """;

        var catalog = BazaarCatalogClient.parseBazaarCatalogStream(
            new JsonReader(new StringReader(payload)));

        Assertions.assertEquals(
            Set.of("ENCHANTMENT_LOOTING_NEW_7", "ENCHANTMENT_ULTIMATE_NO_PAIN_NO_GAIN_3"),
            catalog.activeProductIds());
        Assertions.assertEquals(Set.of("ENCHANTMENT_LOOTING_NEW_7"), catalog.liveOrderProductIds());
        Assertions.assertEquals(1, catalog.skippedInactiveCount());
    }

    @Test
    void doesNotTreatMalformedOrMissingMarketFieldsAsLiveOrders() throws Exception {
        String payload = """
            {
              "products": {
                "MALFORMED_SUMMARY": {
                  "buy_summary": [null],
                  "sell_summary": [],
                  "quick_status": {
                    "sellPrice": 1.0
                  }
                },
                "NEGATIVE_ORDERS": {
                  "buy_summary": [],
                  "sell_summary": [],
                  "quick_status": {
                    "sellVolume": -1, "sellOrders": 0, "buyVolume": 0, "buyOrders": 0
                  }
                }
              }
            }
            """;

        var catalog = BazaarCatalogClient.parseBazaarCatalogStream(
            new JsonReader(new StringReader(payload)));

        Assertions.assertEquals(Set.of("MALFORMED_SUMMARY", "NEGATIVE_ORDERS"), catalog.activeProductIds());
        Assertions.assertTrue(catalog.liveOrderProductIds().isEmpty());
    }

    @Test
    void rejectsTrailingJsonAfterBazaarCatalogObject() {
        String payload = "{\"products\":{}} {\"extra\":true}";
        Assertions.assertThrows(IOException.class, () -> BazaarCatalogClient.parseBazaarCatalogStream(
            new JsonReader(new StringReader(payload))));
    }

    @Test
    void prunesOnlyZeroOrderDuplicatesWhilePreservingAllLiveProducts() {
        var products = new LinkedHashMap<String, ConversionProductEntry>();
        products.put("ENCHANTMENT_LOOTING_7",
            new ConversionProductEntry("Looting VII", new ProductNameSource.Derived()));
        products.put("ENCHANTMENT_LOOTING_NEW_7",
            new ConversionProductEntry("\u00a75Looting VII", new ProductNameSource.Neu("LOOTING_NEW;7")));
        products.put("ENCHANTED_HAY_BLOCK",
            new ConversionProductEntry("\u00a7aEnchanted Hay Bale", new ProductNameSource.Neu("ENCHANTED_HAY_BLOCK")));
        products.put("ENCHANTED_HAY_BALE",
            new ConversionProductEntry("\u00a79Enchanted Hay Bale", new ProductNameSource.Neu("ENCHANTED_HAY_BALE")));
        products.put("BOTH_LIVE_OLD",
            new ConversionProductEntry("Shared Book I", new ProductNameSource.Derived()));
        products.put("BOTH_LIVE_NEW",
            new ConversionProductEntry("Shared Book I", new ProductNameSource.Neu("SHARED_BOOK;1")));
        products.put("QUIET_UNIQUE",
            new ConversionProductEntry("Quiet Unique", new ProductNameSource.Neu("QUIET_UNIQUE")));

        var pruned = ConversionIndexReconciler.pruneStaleDuplicateNames(
            products,
            Set.of("ENCHANTMENT_LOOTING_NEW_7", "ENCHANTED_HAY_BALE", "BOTH_LIVE_OLD", "BOTH_LIVE_NEW"));

        Assertions.assertEquals(Set.of("ENCHANTED_HAY_BLOCK", "ENCHANTMENT_LOOTING_7"), pruned);
        Assertions.assertEquals(
            Set.of(
                "ENCHANTMENT_LOOTING_NEW_7",
                "ENCHANTED_HAY_BALE",
                "BOTH_LIVE_OLD",
                "BOTH_LIVE_NEW",
                "QUIET_UNIQUE"),
            products.keySet());
    }

    @Test
    void closesRawStreamWhenGzipHeaderDecodingFails() {
        var closed = new AtomicBoolean(false);
        var raw = new ByteArrayInputStream(new byte[]{0x01, 0x02}) {
            @Override
            public void close() throws IOException {
                closed.set(true);
                super.close();
            }
        };
        var headers = HttpHeaders.of(Map.of("Content-Encoding", List.of("gzip")), (k, v) -> true);

        Assertions.assertThrows(IOException.class,
            () -> BazaarCatalogClient.openBoundedResponseStream(raw, headers, 1024));
        Assertions.assertTrue(closed.get(), "raw stream must be closed on gzip header failure");
    }

    private static ConversionIndex indexWithNeuCommit(
        String neuCommit,
        Map<String, ConversionProductEntry> products
    ) {
        return new ConversionIndex(
            ConversionIndex.SCHEMA_VERSION, RemoteNeuConversionIndexBuilder.BUILDER_VERSION,
            "now", neuCommit, products);
    }
}
