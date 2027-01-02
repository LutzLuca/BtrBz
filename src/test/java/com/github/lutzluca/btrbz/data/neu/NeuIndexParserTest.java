package com.github.lutzluca.btrbz.data.neu;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NeuIndexParserTest {

    private static final String COMMIT = "1234567890abcdef1234567890abcdef12345678";
    private static final Instant NOW = Instant.parse("2026-06-01T12:00:00Z");

    @TempDir
    Path tempDir;

    private int fixtureCounter;

    @Test
    void parsesCraftingMultiRecipesDeduplicatesIdenticalAndExposesGridAndIngredients() throws Exception {
        var entries = new LinkedHashMap<>(baseValidEntries());
        entries.put("items/ENCHANTED_DIAMOND.json", """
            {
              "internalname": "ENCHANTED_DIAMOND",
              "crafttext": "Requires: Diamond III",
              "recipes": [
                {
                  "type": "crafting",
                  "A1": "", "A2": "DIAMOND:32", "A3": "",
                  "B1": "DIAMOND:32", "B2": "DIAMOND:32", "B3": "DIAMOND:32",
                  "C1": "", "C2": "DIAMOND:32", "C3": "",
                  "count": 1,
                  "supercraftable": false
                },
                {
                  "type": "crafting",
                  "A1": "", "A2": "DIAMOND_BLOCK:32", "A3": "",
                  "B1": "DIAMOND_BLOCK:32", "B2": "DIAMOND_BLOCK:32", "B3": "DIAMOND_BLOCK:32",
                  "C1": "", "C2": "DIAMOND_BLOCK:32", "C3": "",
                  "count": 9,
                  "supercraftable": true
                }
              ]
            }
            """);
        entries.put("items/ASPECT_OF_THE_LEECH_2.json", """
            {
              "internalname": "ASPECT_OF_THE_LEECH_2",
              "slayer_req": "vampire_2",
              "reputation_req": "mage_1000",
              "recipe": {
                "B1": "TRANSMISSION_TUNER:1", "B2": "ASPECT_OF_THE_LEECH_1", "B3": "TRANSMISSION_TUNER:1"
              },
              "recipes": [
                {
                  "type": "crafting",
                  "B1": "TRANSMISSION_TUNER:1", "B2": "ASPECT_OF_THE_LEECH_1:1", "B3": "TRANSMISSION_TUNER:1",
                  "count": 1,
                  "overrideOutputId": "ASPECT_OF_THE_LEECH_2",
                  "supercraftable": false
                }
              ]
            }
            """);

        NeuIndex index = parseEntries(entries);

        var diamondRecipes = index.craftingRecipesFor("ENCHANTED_DIAMOND");
        Assertions.assertEquals(2, diamondRecipes.size());
        Assertions.assertEquals(1, diamondRecipes.get(0).outputCount());
        Assertions.assertEquals(5, diamondRecipes.get(0).gridSlots().size());
        Assertions.assertEquals(
            List.of(new NeuCraftingRecipe.Ingredient("DIAMOND", 160)),
            diamondRecipes.get(0).ingredients());
        Assertions.assertEquals(Optional.of(Boolean.FALSE), diamondRecipes.get(0).supercraftableOptional());
        Assertions.assertEquals(9, diamondRecipes.get(1).outputCount());
        Assertions.assertEquals(
            List.of(new NeuCraftingRecipe.Ingredient("DIAMOND_BLOCK", 160)),
            diamondRecipes.get(1).ingredients());
        Assertions.assertEquals(Optional.of(Boolean.TRUE), diamondRecipes.get(1).supercraftableOptional());

        var leech = index.craftingRecipesFor("ASPECT_OF_THE_LEECH_2");
        Assertions.assertEquals(1, leech.size());
        Assertions.assertEquals(1, index.parseSummary().deduplicatedCraftingRecipes());
        Assertions.assertEquals(
            List.of(
                new NeuCraftingRecipe.Ingredient("TRANSMISSION_TUNER", 2),
                new NeuCraftingRecipe.Ingredient("ASPECT_OF_THE_LEECH_1", 1)),
            leech.getFirst().ingredients());
        Assertions.assertEquals(Optional.of("vampire_2"), leech.getFirst().slayerRequirementOptional());
        Assertions.assertEquals(Optional.of("mage_1000"), leech.getFirst().reputationRequirementOptional());
        Assertions.assertEquals(Optional.of(Boolean.FALSE), leech.getFirst().supercraftableOptional());
    }

    @Test
    void rejectsNarrowlyFractionalItemQuantitiesAndNumericFields() throws Exception {
        Assertions.assertEquals(
            Optional.of(new NeuCraftingRecipe.Ingredient("DIAMOND", 1)),
            NeuIndexParser.parseIngredientToken("DIAMOND:1.0"));
        Assertions.assertTrue(NeuIndexParser.parseIngredientToken("DIAMOND:1.5").isEmpty());
        Assertions.assertTrue(NeuIndexParser.parseIngredientToken("DIAMOND:1.0000000000000001").isEmpty());

        Assertions.assertTrue(NeuIndexParser.parseCostToken("DIAMOND:1.0").isPresent());
        Assertions.assertTrue(NeuIndexParser.parseCostToken("DIAMOND:1.0000000000000001").isEmpty());
        Assertions.assertTrue(NeuIndexParser.parseCostToken("SKYBLOCK_COIN:4.5").isPresent());

        var entries = new LinkedHashMap<>(baseValidEntries());
        entries.put("items/BAD_COUNT.json", """
            {
              "internalname": "BAD_COUNT",
              "recipes": [
                { "type": "crafting", "A1": "DIAMOND:1", "count": 1.0000000000000001 }
              ]
            }
            """);
        NeuIndex index = parseEntries(entries);
        Assertions.assertTrue(index.craftingRecipesFor("BAD_COUNT").isEmpty());
        Assertions.assertEquals(1, index.parseSummary().skippedMalformedRecipes());
    }

    @Test
    void parsesForgeJobsWithFloatCountsCoinInputsAndCompoundHotmRequirements() throws Exception {
        var entries = new LinkedHashMap<>(baseValidEntries());
        entries.put("items/DIVAN_DRILL.json", """
            {
              "internalname": "DIVAN_DRILL",
              "crafttext": "Requires: Mithril X & HotM 7",
              "recipes": [
                {
                  "type": "forge",
                  "inputs": ["TITANIUM_DRILL_4:1.0", "SKYBLOCK_COIN:50000000.0", "DIVAN_ALLOY:1"],
                  "count": 1.0,
                  "overrideOutputId": "DIVAN_DRILL",
                  "duration": 30
                }
              ]
            }
            """);
        entries.put("items/GEMSTONE_GAUNTLET.json", """
            {
              "internalname": "GEMSTONE_GAUNTLET",
              "crafttext": "Requires: Gemstone X",
              "recipes": [
                {
                  "type": "forge",
                  "inputs": ["FLAWLESS_RUBY_GEM:8.0"],
                  "count": 1,
                  "overrideOutputId": "GEMSTONE_GAUNTLET",
                  "duration": 21600
                }
              ]
            }
            """);

        NeuIndex index = parseEntries(entries);

        var divan = index.forgeRecipesFor("DIVAN_DRILL").getFirst();
        Assertions.assertEquals(30, divan.baseDurationSeconds());
        Assertions.assertEquals(50_000_000.0, divan.coinCost(), 0.001);
        Assertions.assertEquals(2, divan.itemInputs().size());
        Assertions.assertEquals(OptionalInt.of(7), divan.hotmLevel());

        var gauntlet = index.forgeRecipesFor("GEMSTONE_GAUNTLET").getFirst();
        Assertions.assertEquals(OptionalInt.empty(), gauntlet.hotmLevel());
        Assertions.assertEquals(Optional.of("Requires: Gemstone X"), gauntlet.requirementOptional());
    }

    @Test
    void parsesNpcShopOffersClassifiesCostsAndRejectsMalformedMixedOffersWhole() throws Exception {
        var entries = new LinkedHashMap<>(baseValidEntries());
        entries.put("items/FARM_MERCHANT_NPC.json", """
            {
              "internalname": "FARM_MERCHANT_NPC",
              "displayname": "\\u00a79Farm Merchant (NPC)",
              "island": "hub",
              "x": 63, "y": 72, "z": -114,
              "recipes": [
                { "type": "npc_shop", "cost": ["SKYBLOCK_COIN:30"], "result": "WHEAT:3" },
                { "type": "npc_shop", "cost": ["SKYBLOCK_COIN:4.5"], "result": "INK_SACK-3:1" },
                { "type": "npc_shop", "cost": ["SKYBLOCK_COIN:0.0"], "result": "SPARE_WOOD_PICKAXE" },
                {
                  "type": "npc_shop",
                  "cost": ["SKYBLOCK_COPPER:20", "ESSENCE_GOLD:5", "JACOBS_TICKET:2"],
                  "result": "FROG;0:1"
                },
                {
                  "type": "npc_shop",
                  "cost": ["SKYBLOCK_COIN:100", "BROKEN_ITEM:1.5"],
                  "result": "BAD_MIXED_OFFER:1"
                }
              ]
            }
            """);
        entries.put("items/BROKEN_JSON.json", "{ not valid json");

        NeuIndex index = parseEntries(entries);

        Assertions.assertTrue(index.npcShopOffersFor("BAD_MIXED_OFFER").isEmpty());
        Assertions.assertEquals(1, index.parseSummary().skippedMalformedItems());
        Assertions.assertEquals(1, index.parseSummary().skippedMalformedRecipes());

        var wheat = index.npcShopOffersFor("WHEAT").getFirst();
        Assertions.assertEquals(3, wheat.packSize());
        Assertions.assertEquals(10.0, wheat.unitCoinCost().orElseThrow(), 0.0001);
        Assertions.assertEquals("Farm Merchant (NPC)", wheat.merchantName());
        Assertions.assertEquals(Optional.of("hub"), wheat.islandOptional());
        Assertions.assertEquals(
            Optional.of(new NeuNpcShopOffer.Coordinates(63, 72, -114)),
            wheat.coordinatesOptional());

        var cocoa = index.npcShopOffersFor("INK_SACK:3").getFirst();
        Assertions.assertEquals("INK_SACK-3", cocoa.resultItemId());
        Assertions.assertEquals(4.5, cocoa.coinCost(), 0.0001);

        var free = index.npcShopOffersFor("SPARE_WOOD_PICKAXE").getFirst();
        Assertions.assertEquals(0.0, free.coinCost(), 0.0001);

        var frog = index.npcShopOffersFor("FROG;0").getFirst();
        Assertions.assertEquals(
            List.of(NeuCost.CostKind.Currency, NeuCost.CostKind.Essence, NeuCost.CostKind.Item),
            frog.costs().stream().map(NeuCost::kind).toList());
        Assertions.assertFalse(frog.isCoinsOnly());
    }

    @Test
    void resolvesStockAliasesEnchantmentsInputOnlyMetadataAndReverseMappings() throws Exception {
        var entries = new LinkedHashMap<>(baseValidEntries());
        entries.put("constants/bazaarstocks.json", """
            [
              { "stock": "SHARD_ABYSSAL_LANTERN", "id": "ATTRIBUTE_SHARD_DWARVEN_SERENDIPITY;1" },
              { "stock": "LEGACY_ALIAS_A", "id": "SHARED_NEU_ITEM" },
              { "stock": "LEGACY_ALIAS_B", "id": "SHARED_NEU_ITEM" }
            ]
            """);
        entries.put("items/ATTRIBUTE_SHARD_DWARVEN_SERENDIPITY;1.json", """
            { "internalname": "ATTRIBUTE_SHARD_DWARVEN_SERENDIPITY;1", "recipe": { "A1": "DIAMOND:1" } }
            """);
        entries.put("items/LOOTING;5.json", """
            { "internalname": "LOOTING;5", "recipe": { "A1": "GOLD_INGOT:4" } }
            """);
        entries.put("items/ENCHANTED_RAW_SALMON.json", """
            { "internalname": "ENCHANTED_RAW_SALMON", "recipe": { "A1": "RAW_FISH-1:32" } }
            """);

        NeuIndex index = parseEntries(entries);

        Assertions.assertEquals(
            Optional.of("ATTRIBUTE_SHARD_DWARVEN_SERENDIPITY;1"),
            index.resolveCanonicalId("SHARD_ABYSSAL_LANTERN"));
        Assertions.assertEquals(1, index.craftingRecipesFor("SHARD_ABYSSAL_LANTERN").size());
        Assertions.assertEquals(1, index.craftingRecipesFor("ENCHANTMENT_LOOTING_5").size());
        Assertions.assertEquals(Optional.of("RAW_FISH-1"), index.resolveCanonicalId("RAW_FISH:1"));
        Assertions.assertEquals(
            List.of("LEGACY_ALIAS_A", "LEGACY_ALIAS_B"),
            index.bazaarStockIdsForNeuId("SHARED_NEU_ITEM"));
    }

    @Test
    void failsValidationWhenRequiredFamiliesOrBazaarStocksAreInvalid() {
        var missingForge = new LinkedHashMap<>(baseValidEntries());
        missingForge.remove("items/BASE_FORGE.json");
        Assertions.assertThrows(IOException.class, () -> parseEntries(missingForge));

        var missingNpc = new LinkedHashMap<>(baseValidEntries());
        missingNpc.remove("items/BASE_NPC.json");
        Assertions.assertThrows(IOException.class, () -> parseEntries(missingNpc));

        var badStocks = new LinkedHashMap<>(baseValidEntries());
        badStocks.put("constants/bazaarstocks.json", "{ invalid }");
        Assertions.assertThrows(IOException.class, () -> parseEntries(badStocks));
    }

    private NeuIndex parseEntries(Map<String, String> entries) throws IOException {
        this.fixtureCounter++;
        Path zipPath = this.tempDir.resolve("fixture-" + this.fixtureCounter + ".zip");
        NeuRepositoryClientTest.writeMinimalNeuZip(zipPath, COMMIT, entries);
        try (var archive = new NeuArchiveZip(zipPath)) {
            return NeuIndexParser.parse(archive, COMMIT, NOW);
        }
    }

    static Map<String, String> baseValidEntries() {
        var entries = new LinkedHashMap<String, String>();
        entries.put("constants/bazaarstocks.json", "[]");
        entries.put("items/BASE_CRAFT.json", """
            {
              "internalname": "BASE_CRAFT",
              "recipe": { "A1": "COBBLESTONE:1", "B2": "STICK:1" }
            }
            """);
        entries.put("items/BASE_FORGE.json", """
            {
              "internalname": "BASE_FORGE",
              "crafttext": "Requires: HotM 2",
              "recipes": [
                {
                  "type": "forge",
                  "inputs": ["ENCHANTED_MITHRIL:5"],
                  "count": 1,
                  "overrideOutputId": "BASE_FORGE",
                  "duration": 3600
                }
              ]
            }
            """);
        entries.put("items/BASE_NPC.json", """
            {
              "internalname": "BASE_NPC",
              "displayname": "\\u00a79Base Merchant (NPC)",
              "island": "hub",
              "recipes": [
                {
                  "type": "npc_shop",
                  "cost": ["SKYBLOCK_COIN:10"],
                  "result": "DIRT:1"
                }
              ]
            }
            """);
        return entries;
    }
}
