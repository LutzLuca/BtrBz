package com.github.lutzluca.btrbz.core.config;

import com.github.lutzluca.btrbz.core.config.ProfileConfig.Domain;
import com.github.lutzluca.btrbz.core.runtime.ProfileMode;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LegacyProfileConfigMigratorTest {
    private static final UUID PROFILE_A = UUID.fromString("57ae3cb0-fa01-4eb2-bc51-34529412d3bb");
    private static final UUID PROFILE_B = UUID.fromString("0f053cff-1f1f-4f6c-ad16-b1a486bb84de");

    @TempDir
    Path tempDir;

    @Test
    void migratesLegacySettingsPreservesBackupAcrossImportAndResetAndCreatesBakFile() throws IOException {
        var path = this.tempDir.resolve("legacy-btrbz.json");
        Files.writeString(path, """
            {
              "enabled": true,
              "profileMode": "Ironman",
              "tax": 1.0,
              "widgets": {
                "global_fine_tune_scale": 1.25,
                "bookmarks": {
                  "content_width": 180,
                  "visible_rows": 7,
                  "items": [
                    {
                      "product": {
                        "productId": "ENCHANTED_DIAMOND",
                        "formattedName": "§aEnchanted Diamond"
                      }
                    },
                    {
                      "product": {
                        "productId": "BOOSTER_COOKIE",
                        "formattedName": "§6Booster Cookie"
                      }
                    }
                  ]
                },
                "order_presets": {
                  "content_width": 64,
                  "clipboard": false,
                  "volumes": [64, 1024, 71680]
                },
                "order_limit": {
                  "show_progress_bar": true,
                  "daily_limit": 5.0E9,
                  "used_today": 1234567.5,
                  "last_reset_epoch_day": 20400
                }
              }
            }
            """);

        var store = new ConfigStore(path);
        Assertions.assertTrue(store.load());

        // A one-time backup file is created before rewriting legacy config.
        Assertions.assertTrue(Files.exists(this.tempDir.resolve("legacy-btrbz.json.bak")));

        var profileConfig = new ProfileConfig(store::config, store::save);
        Assertions.assertTrue(profileConfig.hasLegacyProfile());
        Assertions.assertTrue(profileConfig.shouldPromptLegacyImport());
        Assertions.assertFalse(profileConfig.hasCustomSharedDefaults());
        Assertions.assertTrue(profileConfig.legacySummary().contains("Daily Limit: 5B"));

        // Shared defaults stay at clean factory values until explicitly changed.
        profileConfig.updateScope(new ProfileConfig.Scope.Verified(PROFILE_A), "Papaya");
        Assertions.assertEquals(ProfileMode.Preference.Auto, profileConfig.effectiveProfileMode());
        Assertions.assertEquals(ProfileDefaults.DEFAULT_TAX, profileConfig.effectiveTax());
        Assertions.assertEquals(ProfileDefaults.DEFAULT_DAILY_LIMIT, profileConfig.effectiveDailyLimit());
        Assertions.assertTrue(profileConfig.effectiveBookmarks().isEmpty());
        Assertions.assertTrue(profileConfig.effectiveOrderPresets().volumes().isEmpty());

        // Importing to Profile A silences the prompt while keeping legacyProfile safely preserved.
        Assertions.assertTrue(profileConfig.importLegacyToProfile(PROFILE_A));
        Assertions.assertTrue(profileConfig.hasLegacyProfile());
        Assertions.assertFalse(profileConfig.shouldPromptLegacyImport());
        Assertions.assertEquals(ProfileMode.Preference.Ironman, profileConfig.effectiveProfileMode());
        Assertions.assertEquals(1.0, profileConfig.effectiveTax());
        Assertions.assertEquals(5_000_000_000L, profileConfig.effectiveDailyLimit());
        Assertions.assertEquals(
            List.of("ENCHANTED_DIAMOND", "BOOSTER_COOKIE"),
            profileConfig.effectiveBookmarks().stream().map(b -> b.product().productId()).toList());
        Assertions.assertEquals(List.of(64, 1024, 71680), profileConfig.effectiveOrderPresets().volumes());

        // Resetting Profile A back to defaults does NOT lose legacyProfile; it can still be re-imported.
        Assertions.assertTrue(profileConfig.inheritAll(PROFILE_A));
        Assertions.assertTrue(profileConfig.effectiveBookmarks().isEmpty());
        Assertions.assertTrue(profileConfig.hasLegacyProfile());
        Assertions.assertTrue(profileConfig.importLegacyToProfile(PROFILE_A));
        Assertions.assertEquals(2, profileConfig.effectiveBookmarks().size());

        // Per-profile daily usage starts fresh rather than attributing legacy global usage.
        var usage = profileConfig.currentDailyUsage().orElseThrow();
        Assertions.assertEquals(0.0, usage.used());
        Assertions.assertEquals(-1L, usage.epochDay());

        // Switching to Profile B gives Profile B fresh defaults and fires the one-time discovery event.
        var discovered = new ArrayList<ProfileConfig.NewProfileEvent>();
        profileConfig.addNewProfileListener(discovered::add);
        profileConfig.updateScope(new ProfileConfig.Scope.Verified(PROFILE_B), "Mango");
        Assertions.assertEquals(1, discovered.size());
        Assertions.assertEquals(PROFILE_B, discovered.getFirst().profileId());
        Assertions.assertFalse(discovered.getFirst().customSharedDefaults());
        Assertions.assertEquals(ProfileDefaults.DEFAULT_TAX, profileConfig.effectiveTax());
        Assertions.assertTrue(profileConfig.effectiveBookmarks().isEmpty());

        // Non-scoped widget preferences remain untouched.
        Assertions.assertEquals(1.25, store.config().widgets.globalFineTuneScale);
        Assertions.assertEquals(180, store.config().widgets.bookmarks.contentWidth);
        Assertions.assertEquals(7, store.config().widgets.bookmarks.visibleRows);
        Assertions.assertEquals(64, store.config().widgets.orderPresets.contentWidth);
        Assertions.assertFalse(store.config().widgets.orderPresets.clipboard);
        Assertions.assertTrue(store.config().widgets.orderLimit.showProgressBar);

        // Legacy keys are removed from disk and subsequent runs are no-ops.
        var disk = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
        Assertions.assertFalse(disk.has("profileMode"));
        Assertions.assertFalse(disk.has("tax"));
        Assertions.assertTrue(disk.has("profiles"));
        Assertions.assertTrue(disk.has("legacyProfile"));
        var widgets = disk.getAsJsonObject("widgets");
        Assertions.assertFalse(widgets.getAsJsonObject("bookmarks").has("items"));
        Assertions.assertFalse(widgets.getAsJsonObject("order_presets").has("volumes"));
        Assertions.assertFalse(widgets.getAsJsonObject("order_limit").has("daily_limit"));
        Assertions.assertFalse(widgets.getAsJsonObject("order_limit").has("used_today"));
        Assertions.assertFalse(widgets.getAsJsonObject("order_limit").has("last_reset_epoch_day"));
        Assertions.assertEquals(
            LegacyProfileConfigMigrator.MigrationStatus.NotNeeded,
            LegacyProfileConfigMigrator.migrateIfNeeded(path));

        // Reloading from disk confirms imported values and preserved backup survive intact.
        var reloaded = new ConfigStore(path);
        Assertions.assertTrue(reloaded.load());
        var reloadedProfileConfig = new ProfileConfig(reloaded::config, reloaded::save);
        Assertions.assertTrue(reloadedProfileConfig.hasLegacyProfile());
        Assertions.assertFalse(reloadedProfileConfig.shouldPromptLegacyImport());
        reloadedProfileConfig.updateScope(new ProfileConfig.Scope.Verified(PROFILE_A), "Papaya");
        Assertions.assertEquals(1.0, reloadedProfileConfig.effectiveTax());
        Assertions.assertEquals(List.of(64, 1024, 71680), reloadedProfileConfig.effectiveOrderPresets().volumes());
    }

    @Test
    void legacyPromptCanBeDismissedWithoutDeletingBackupAndSaveAndFollowClearsOverrides() throws IOException {
        var path = this.tempDir.resolve("hide-prompt.json");
        Files.writeString(path, """
            {
              "tax": 1.25,
              "widgets": {
                "order_presets": {
                  "volumes": [160, 1024]
                }
              }
            }
            """);

        var store = new ConfigStore(path);
        Assertions.assertTrue(store.load());
        var profileConfig = new ProfileConfig(store::config, store::save);
        Assertions.assertTrue(profileConfig.shouldPromptLegacyImport());

        Assertions.assertTrue(profileConfig.dismissLegacyPrompt());
        Assertions.assertFalse(profileConfig.shouldPromptLegacyImport());
        Assertions.assertTrue(profileConfig.hasLegacyProfile());

        // Import into Profile A, then save as shared defaults and follow.
        profileConfig.updateScope(new ProfileConfig.Scope.Verified(PROFILE_A), "Papaya");
        Assertions.assertTrue(profileConfig.importLegacyToProfile(PROFILE_A));
        Assertions.assertTrue(profileConfig.isOverridden(PROFILE_A, Domain.Tax));
        Assertions.assertTrue(profileConfig.saveProfileAsSharedDefaultsAndFollow(PROFILE_A));
        Assertions.assertTrue(profileConfig.hasCustomSharedDefaults());
        Assertions.assertFalse(profileConfig.isOverridden(PROFILE_A, Domain.Tax));
        Assertions.assertFalse(profileConfig.isOverridden(PROFILE_A, Domain.OrderPresets));

        profileConfig.updateScope(new ProfileConfig.Scope.Verified(PROFILE_B), "Mango");
        Assertions.assertEquals(1.25, profileConfig.effectiveTax());
        Assertions.assertEquals(List.of(160, 1024), profileConfig.effectiveOrderPresets().volumes());
    }

    @Test
    void untouchedFactoryDefaultLegacyConfigCleansKeysWithoutPendingImportPrompt() throws IOException {
        var path = this.tempDir.resolve("factory-legacy.json");
        Files.writeString(path, """
            {
              "profileMode": "Auto",
              "tax": 1.125,
              "widgets": {
                "bookmarks": {"items": []},
                "order_presets": {"volumes": []},
                "order_limit": {
                  "daily_limit": 1.5E10,
                  "used_today": 500.0,
                  "last_reset_epoch_day": 20400
                }
              }
            }
            """);

        var store = new ConfigStore(path);
        Assertions.assertTrue(store.load());
        var profileConfig = new ProfileConfig(store::config, store::save);
        Assertions.assertFalse(profileConfig.hasLegacyProfile());
        Assertions.assertFalse(profileConfig.shouldPromptLegacyImport());
        Assertions.assertFalse(profileConfig.hasCustomSharedDefaults());
    }

    @Test
    void doesNotOverwriteExistingProfileDefaultsOrLegacyProfile() throws IOException {
        var path = this.tempDir.resolve("already-migrated.json");
        Files.writeString(path, """
            {
              "tax": 1.25,
              "profileDefaults": {
                "tax": 1.0
              }
            }
            """);

        Assertions.assertEquals(
            LegacyProfileConfigMigrator.MigrationStatus.NotNeeded,
            LegacyProfileConfigMigrator.migrateIfNeeded(path));

        var store = new ConfigStore(path);
        Assertions.assertTrue(store.load());
        Assertions.assertEquals(1.0, store.config().profileDefaults.tax);
        Assertions.assertNull(store.config().legacyProfile);
    }

    @Test
    void ignoresFilesWithNoLegacyKeysOrMalformedJsonWithoutThrowing() throws IOException {
        var unrelated = this.tempDir.resolve("unrelated.json");
        Files.writeString(unrelated, """
            {"enabled": false}
            """);
        Assertions.assertEquals(
            LegacyProfileConfigMigrator.MigrationStatus.NotNeeded,
            LegacyProfileConfigMigrator.migrateIfNeeded(unrelated));
        Assertions.assertEquals("{\"enabled\": false}\n", Files.readString(unrelated));

        var malformed = this.tempDir.resolve("malformed.json");
        Files.writeString(malformed, "{not valid json");
        Assertions.assertEquals(
            LegacyProfileConfigMigrator.MigrationStatus.NotNeeded,
            LegacyProfileConfigMigrator.migrateIfNeeded(malformed));
        Assertions.assertEquals("{not valid json", Files.readString(malformed));
    }

    @Test
    void failedMigrationBlocksSavesToPreserveOriginalLegacyFile() throws IOException {
        var path = this.tempDir.resolve("blocked-legacy.json");
        String original = """
            {
              "tax": 1.0,
              "widgets": {
                "order_presets": {
                  "volumes": [64, 160]
                }
              }
            }
            """;
        Files.writeString(path, original);

        // Place a non-empty directory at the temporary migration path so the write fails.
        var blockingDir = this.tempDir.resolve("blocked-legacy.json.migrating");
        Files.createDirectories(blockingDir);
        Files.writeString(blockingDir.resolve("sentinel"), "block");

        var store = new ConfigStore(path);
        store.load();
        store.config().enabled = false;
        store.save();
        store.flushSync();

        // Original legacy file must remain untouched so custom settings are not lost.
        Assertions.assertEquals(original, Files.readString(path));
    }

    @Test
    void legacyImportFiltersNullPresetVolumes() throws IOException {
        var path = this.tempDir.resolve("null-volumes.json");
        Files.writeString(path, """
            {
              "widgets": {
                "order_presets": {
                  "volumes": [64, null, 1024]
                }
              }
            }
            """);

        var store = new ConfigStore(path);
        Assertions.assertTrue(store.load());
        var profileConfig = new ProfileConfig(store::config, store::save);
        profileConfig.updateScope(new ProfileConfig.Scope.Verified(PROFILE_A), "Papaya");
        Assertions.assertEquals(
            java.util.Set.of(ProfileConfig.Domain.OrderPresets),
            profileConfig.legacyDomains());
        Assertions.assertTrue(profileConfig.legacyTax().isEmpty());
        Assertions.assertTrue(profileConfig.legacyProfileMode().isEmpty());
        Assertions.assertEquals(List.of(64, 1024), profileConfig.legacyOrderPresets().orElseThrow().volumes());
        Assertions.assertTrue(profileConfig.importLegacyToProfile(PROFILE_A));
        Assertions.assertEquals(List.of(64, 1024), profileConfig.effectiveOrderPresets().volumes());
    }
}
