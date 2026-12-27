package com.github.lutzluca.btrbz.core.widgets.presets;

import com.github.lutzluca.btrbz.core.config.Config;
import com.github.lutzluca.btrbz.core.config.ConfigStore;
import com.github.lutzluca.btrbz.core.config.ProfileConfig;
import com.github.lutzluca.btrbz.core.config.ProfileConfig.Scope;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class OrderPresetsDataTest {
    private static final UUID PROFILE_A = UUID.fromString("57ae3cb0-fa01-4eb2-bc51-34529412d3bb");
    private static final UUID PROFILE_B = UUID.fromString("0f053cff-1f1f-4f6c-ad16-b1a486bb84de");

    @TempDir
    Path tempDir;

    @Test
    void enforcesNameRulesPreservesAssignmentsAcrossRenameAndClearsOnDelete() {
        var data = new OrderPresetsData(List.of(64, 1024));

        // Reserved 'Default' and blank names are rejected.
        Assertions.assertTrue(data.createSet("Default", List.of(160)).isEmpty());
        Assertions.assertTrue(data.createSet("  default  ", List.of(160)).isEmpty());
        Assertions.assertTrue(data.createSet("   ", List.of(160)).isEmpty());

        String bulkId = data.createSet("  Bulk   Orders ", List.of(71680, 10240, 10240)).orElseThrow();
        Assertions.assertEquals("Bulk Orders", data.setDisplayName(bulkId));
        Assertions.assertEquals(List.of(10240, 71680), data.volumesForSet(bulkId).orElseThrow());

        // Case-insensitive duplicate rejected.
        Assertions.assertTrue(data.createSet("bulk orders", List.of(160)).isEmpty());

        // Assign product and rename set without breaking assignment.
        Assertions.assertTrue(data.assign("ENCHANTED_DIAMOND", bulkId));
        Assertions.assertTrue(data.renameSet(bulkId, "High Volume"));
        Assertions.assertEquals(bulkId, data.resolvedSetId("ENCHANTED_DIAMOND").orElseThrow());
        Assertions.assertEquals("High Volume", data.setDisplayName(bulkId));
        Assertions.assertEquals(List.of(10240, 71680), data.resolvedVolumes("ENCHANTED_DIAMOND"));
        Assertions.assertEquals(1, data.assignmentCount(bulkId));

        // Intentionally empty set stays empty instead of falling back to default.
        String emptyId = data.createSet("Max Only", List.of()).orElseThrow();
        Assertions.assertTrue(data.assign("BOOSTER_COOKIE", emptyId));
        Assertions.assertEquals(List.of(), data.resolvedVolumes("BOOSTER_COOKIE"));

        // Moving an item to another group removes it from its previous group atomically.
        Assertions.assertTrue(data.assign("BOOSTER_COOKIE", bulkId));
        Assertions.assertEquals(0, data.assignmentCount(emptyId));
        Assertions.assertEquals(2, data.assignmentCount(bulkId));

        // Deleting a set removes it and its assignments return to default.
        Assertions.assertTrue(data.deleteSet(bulkId));
        Assertions.assertTrue(data.resolvedSetId("ENCHANTED_DIAMOND").isEmpty());
        Assertions.assertEquals(List.of(64, 1024), data.resolvedVolumes("ENCHANTED_DIAMOND"));
        Assertions.assertEquals(0, data.totalAssignedItems());
    }

    @Test
    void deepCopiesAcrossProfilesAndRoundTripsGroupedItemsThroughConfigStore() {
        var path = this.tempDir.resolve("preset-sets.json");
        var store = new ConfigStore(path);
        var profileConfig = new ProfileConfig(store::config, store::save);

        profileConfig.updateScope(new Scope.Verified(PROFILE_A), "Papaya");
        var setId = new String[1];
        profileConfig.mutateOrderPresets(data -> {
            OrderPresetsComponent.addVolume(data.volumes(), 64);
            setId[0] = data.createSet("Stacks", List.of(160, 1024)).orElseThrow();
            data.assign("ENCHANTED_DIAMOND", setId[0]);
            return true;
        });

        // Copy to PROFILE_B creates an independent deep copy.
        profileConfig.updateScope(new Scope.Verified(PROFILE_B), "Mango");
        Assertions.assertTrue(profileConfig.copyFromProfile(PROFILE_A, PROFILE_B));
        profileConfig.mutateOrderPresets(data -> data.mutateSetVolumes(
            setId[0],
            volumes -> OrderPresetsComponent.addVolume(volumes, 6400)));

        Assertions.assertEquals(List.of(160, 1024),
            profileConfig.orderPresetsFor(PROFILE_A).resolvedVolumes("ENCHANTED_DIAMOND"));
        Assertions.assertEquals(List.of(160, 1024, 6400),
            profileConfig.orderPresetsFor(PROFILE_B).resolvedVolumes("ENCHANTED_DIAMOND"));

        // Reload from disk and verify grouped items and volumes survived intact.
        var reloadedStore = new ConfigStore(path);
        Assertions.assertTrue(reloadedStore.load());
        var reloaded = new ProfileConfig(reloadedStore::config, reloadedStore::save);
        reloaded.updateScope(new Scope.Verified(PROFILE_A), null);
        Assertions.assertEquals("Stacks", reloaded.effectiveOrderPresets().setDisplayName(setId[0]));
        Assertions.assertEquals(List.of("ENCHANTED_DIAMOND"),
            reloaded.effectiveOrderPresets().assignedItems(setId[0]));
        Assertions.assertEquals(List.of(160, 1024),
            reloaded.effectiveOrderPresets().resolvedVolumes("ENCHANTED_DIAMOND"));
    }

    @Test
    void duplicateSetGeneratesUniqueNameWithoutMutatingSource() {
        var config = new Config();
        var profileConfig = new ProfileConfig(() -> config, () -> {});
        var firstId = new String[1];
        var copyId = new String[1];
        profileConfig.mutateOrderPresets(data -> {
            firstId[0] = data.createSet("Flips", List.of(64, 512)).orElseThrow();
            copyId[0] = data.duplicateSet(firstId[0]).orElseThrow();
            return true;
        });

        var current = profileConfig.effectiveOrderPresets();
        Assertions.assertEquals("Flips Copy", current.setDisplayName(copyId[0]));
        Assertions.assertEquals(List.of(64, 512), current.volumesForSet(copyId[0]).orElseThrow());
    }

    @Test
    void duplicateSetTruncatesMaxLengthNamesAndHandlesCollisionSuffixes() {
        var data = new OrderPresetsData();
        String maxName = "12345678901234567890123456789012"; // 32 chars
        String firstId = data.createSet(maxName, List.of(64)).orElseThrow();
        String copy1 = data.duplicateSet(firstId).orElseThrow();
        String copy2 = data.duplicateSet(firstId).orElseThrow();

        Assertions.assertTrue(data.setDisplayName(copy1).length() <= OrderPresetsData.MAX_SET_NAME_LENGTH);
        Assertions.assertTrue(data.setDisplayName(copy1).endsWith(" Copy"));
        Assertions.assertTrue(data.setDisplayName(copy2).length() <= OrderPresetsData.MAX_SET_NAME_LENGTH);
        Assertions.assertTrue(data.setDisplayName(copy2).endsWith(" Copy 2"));
    }

    @Test
    void malformedPresetSetJsonAndDuplicateItemMembershipAreNormalizedSafely() throws IOException {
        var path = this.tempDir.resolve("malformed-preset-set.json");
        Files.writeString(path,
            """
                {
                  "profileDefaults": {
                    "tax": 1.0,
                    "order_presets": {
                      "default_volumes": [64],
                      "sets": {
                        "bad-missing-name": {
                          "volumes": [160],
                          "items": ["BOOSTER_COOKIE"]
                        },
                        "good-set": {
                          "name": "Stacks",
                          "volumes": [160, null, 1.5, 4294967297, 1024],
                          "items": ["ENCHANTED_DIAMOND"]
                        },
                        "other-set": {
                          "name": "Extra",
                          "volumes": [32],
                          "items": ["ENCHANTED_DIAMOND", "ENCHANTED_GOLD"]
                        }
                      }
                    }
                  }
                }
                """);

        var store = new ConfigStore(path);
        Assertions.assertTrue(store.load());
        var profileConfig = new ProfileConfig(store::config, store::save);
        Assertions.assertEquals(1.0, profileConfig.effectiveTax());

        profileConfig.normalizeAllOrderPresets(OrderPresetsData::normalizeInPlace);
        var loaded = profileConfig.effectiveOrderPresets();
        Assertions.assertEquals(List.of(64), loaded.volumes());
        Assertions.assertEquals(List.of(160, 1024), loaded.resolvedVolumes("ENCHANTED_DIAMOND"));
        Assertions.assertEquals(List.of(32), loaded.resolvedVolumes("ENCHANTED_GOLD"));
        Assertions.assertEquals(List.of(64), loaded.resolvedVolumes("BOOSTER_COOKIE"));
        Assertions.assertEquals(List.of("ENCHANTED_GOLD"), loaded.assignedItems("other-set"));
        Assertions.assertFalse(loaded.safeSets().containsKey("bad-missing-name"));
    }

    @Test
    void humanizesUnavailableProductIdsWithoutExposingRawDelimiters() {
        Assertions.assertEquals("Enchanted Diamond", PresetSetsScreen.humanizeFallbackName("ENCHANTED_DIAMOND"));
        Assertions.assertEquals("Raw Fish 3", PresetSetsScreen.humanizeFallbackName("RAW_FISH:3"));
        Assertions.assertEquals("Unavailable item", PresetSetsScreen.humanizeFallbackName("   "));
    }
}
