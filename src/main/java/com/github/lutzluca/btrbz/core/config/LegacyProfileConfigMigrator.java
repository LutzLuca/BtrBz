package com.github.lutzluca.btrbz.core.config;

import com.github.lutzluca.btrbz.core.runtime.ProfileMode;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.Nullable;

/**
 * Temporary one-way pre-load migrator from legacy global config fields into {@code legacyProfile}.
 *
 * <p>Keeps {@code profileDefaults} at clean factory defaults so existing settings do not leak onto
 * Ironman or alt profiles until the player explicitly imports or promotes them.
 */
@Slf4j
final class LegacyProfileConfigMigrator {
    private static final Gson PRETTY_GSON = new GsonBuilder().setPrettyPrinting().create();

    private LegacyProfileConfigMigrator() {}

    enum MigrationStatus {
        NotNeeded,
        Migrated,
        Failed
    }

    static MigrationStatus migrateIfNeeded(@Nullable Path path) {
        if (path == null || !Files.isRegularFile(path)) {
            return MigrationStatus.NotNeeded;
        }

        Path tempPath = null;
        boolean sawLegacyKey = false;
        try {
            String raw = Files.readString(path, StandardCharsets.UTF_8);
            if (raw.isBlank()) {
                return MigrationStatus.NotNeeded;
            }
            var parsed = JsonParser.parseString(raw);
            if (!parsed.isJsonObject()) {
                return MigrationStatus.NotNeeded;
            }
            var root = parsed.getAsJsonObject();
            if (root.has("legacyProfile") || root.has("profileDefaults") || root.has("profiles")) {
                return MigrationStatus.NotNeeded;
            }

            var legacyProfile = new JsonObject();
            boolean hasCustomSetting = false;

            var legacyMode = root.remove("profileMode");
            if (legacyMode != null) {
                sawLegacyKey = true;
                if (legacyMode.isJsonPrimitive() && legacyMode.getAsJsonPrimitive().isString()) {
                    String mode = legacyMode.getAsString().trim();
                    if (!mode.isEmpty() && !ProfileMode.Preference.Auto.name().equalsIgnoreCase(mode)) {
                        legacyProfile.addProperty("profile_mode", mode);
                        hasCustomSetting = true;
                    }
                }
            }

            var legacyTax = root.remove("tax");
            if (legacyTax != null) {
                sawLegacyKey = true;
                if (isFiniteNumber(legacyTax)) {
                    double tax = legacyTax.getAsDouble();
                    if (tax >= 0.0 && Math.abs(tax - ProfileDefaults.DEFAULT_TAX) > 1e-6) {
                        legacyProfile.addProperty("tax", tax);
                        hasCustomSetting = true;
                    }
                }
            }

            var widgets = objectOrNull(root.get("widgets"));
            if (widgets != null) {
                var orderLimit = objectOrNull(widgets.get("order_limit"));
                if (orderLimit != null) {
                    var legacyLimit = orderLimit.remove("daily_limit");
                    if (legacyLimit != null) {
                        sawLegacyKey = true;
                        if (isFiniteNumber(legacyLimit)) {
                            long rounded = Math.round(legacyLimit.getAsDouble());
                            if (rounded > 0L && rounded != ProfileDefaults.DEFAULT_DAILY_LIMIT) {
                                legacyProfile.addProperty("daily_limit", rounded);
                                hasCustomSetting = true;
                            }
                        }
                    }
                    if (orderLimit.remove("used_today") != null) {
                        sawLegacyKey = true;
                    }
                    if (orderLimit.remove("last_reset_epoch_day") != null) {
                        sawLegacyKey = true;
                    }
                }

                var bookmarks = objectOrNull(widgets.get("bookmarks"));
                if (bookmarks != null) {
                    var legacyBookmarks = bookmarks.remove("items");
                    if (legacyBookmarks != null) {
                        sawLegacyKey = true;
                        if (legacyBookmarks.isJsonArray() && !legacyBookmarks.getAsJsonArray().isEmpty()) {
                            legacyProfile.add("bookmarks", legacyBookmarks);
                            hasCustomSetting = true;
                        }
                    }
                }

                var orderPresets = objectOrNull(widgets.get("order_presets"));
                if (orderPresets != null) {
                    var legacyVolumes = orderPresets.remove("volumes");
                    if (legacyVolumes != null) {
                        sawLegacyKey = true;
                        if (legacyVolumes.isJsonArray() && !legacyVolumes.getAsJsonArray().isEmpty()) {
                            var presetsObject = new JsonObject();
                            presetsObject.add("default_volumes", legacyVolumes);
                            legacyProfile.add("order_presets", presetsObject);
                            hasCustomSetting = true;
                        }
                    }
                }
            }

            if (!sawLegacyKey) {
                return MigrationStatus.NotNeeded;
            }

            root.add("profileDefaults", new JsonObject());
            root.add("profiles", new JsonObject());
            root.addProperty("legacyPromptDismissed", !hasCustomSetting);
            if (hasCustomSetting) {
                legacyProfile.addProperty("last_known_name", "Previous Config");
                root.add("legacyProfile", legacyProfile);
            }

            var backupPath = path.resolveSibling(path.getFileName() + ".bak");
            if (!Files.exists(backupPath)) {
                Files.copy(path, backupPath);
            }

            tempPath = path.resolveSibling(path.getFileName() + ".migrating");
            Files.writeString(tempPath, PRETTY_GSON.toJson(root), StandardCharsets.UTF_8);
            Files.move(tempPath, path, StandardCopyOption.REPLACE_EXISTING);
            tempPath = null;

            log.info(
                "Migrated legacy config in {} (pendingLegacyImport={})",
                path.getFileName(),
                hasCustomSetting);
            return MigrationStatus.Migrated;
        } catch (IOException | RuntimeException err) {
            log.warn("Failed to migrate legacy config at {}; proceeding with normal load", path, err);
            if (tempPath != null) {
                try {
                    Files.deleteIfExists(tempPath);
                } catch (IOException _) {
                    // Best-effort cleanup of temporary migration file.
                }
            }
            return sawLegacyKey ? MigrationStatus.Failed : MigrationStatus.NotNeeded;
        }
    }

    private static @Nullable JsonObject objectOrNull(@Nullable JsonElement element) {
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
    }

    private static boolean isFiniteNumber(@Nullable JsonElement element) {
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            return false;
        }
        try {
            return Double.isFinite(element.getAsDouble());
        } catch (NumberFormatException _) {
            return false;
        }
    }
}
