package com.github.lutzluca.btrbz.core.config;

import com.github.lutzluca.btrbz.core.config.ProfileConfig.Domain;
import com.github.lutzluca.btrbz.core.config.ProfileConfig.Scope;
import com.github.lutzluca.btrbz.core.config.ProfileConfig.WriteResult;
import com.github.lutzluca.btrbz.core.runtime.ProfileMode;
import com.github.lutzluca.btrbz.core.widgets.bookmarks.BookmarksWidgetConfig.BookmarkedProduct;
import com.github.lutzluca.btrbz.core.widgets.presets.OrderPresetsComponent;
import com.github.lutzluca.btrbz.data.IndexedProduct;
import dev.isxander.yacl3.api.Option;
import dev.isxander.yacl3.api.controller.EnumControllerBuilder;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProfileConfigTest {
    private static final UUID PROFILE_A = UUID.fromString("57ae3cb0-fa01-4eb2-bc51-34529412d3bb");
    private static final UUID PROFILE_B = UUID.fromString("0f053cff-1f1f-4f6c-ad16-b1a486bb84de");
    private static final BookmarkedProduct DIAMOND = new BookmarkedProduct(
        new IndexedProduct("ENCHANTED_DIAMOND", "Enchanted Diamond"));
    private static final BookmarkedProduct COOKIE = new BookmarkedProduct(
        new IndexedProduct("BOOSTER_COOKIE", "Booster Cookie"));

    @TempDir
    Path tempDir;

    @Test
    void copyOnWriteIsolatesVerifiedProfilesPreservesEmptyOverridesAndRejectsStaleOrUnverifiedWrites() {
        var config = new Config();
        config.profileDefaults.bookmarks.add(DIAMOND);
        config.profileDefaults.orderPresets.volumes().addAll(List.of(64, 1024));
        var saves = new AtomicInteger();
        var profileConfig = new ProfileConfig(() -> config, saves::incrementAndGet);

        // Unverified scope reads defaults, blocks writes, and reports no daily usage.
        profileConfig.updateScope(Scope.Unverified.INSTANCE, null);
        Assertions.assertEquals(ProfileDefaults.DEFAULT_TAX, profileConfig.effectiveTax());
        Assertions.assertEquals(WriteResult.BlockedUnverified, profileConfig.setTax(1.0));
        Assertions.assertEquals(WriteResult.BlockedUnverified, profileConfig.mutateBookmarks(list -> {
            list.add(COOKIE);
            return true;
        }));
        Assertions.assertTrue(profileConfig.currentDailyUsage().isEmpty());
        Assertions.assertFalse(profileConfig.recordDailyTransaction(100_000.0, 20_000L));

        // Verify PROFILE_A: starts inheriting all shared defaults.
        var scopeA = new Scope.Verified(PROFILE_A);
        profileConfig.updateScope(scopeA, "Papaya");
        Assertions.assertFalse(profileConfig.isOverridden(PROFILE_A, Domain.Tax));
        Assertions.assertFalse(profileConfig.isOverridden(PROFILE_A, Domain.Bookmarks));

        // No-op edit does NOT detach.
        Assertions.assertEquals(WriteResult.Unchanged, profileConfig.setTax(ProfileDefaults.DEFAULT_TAX));
        Assertions.assertFalse(profileConfig.isOverridden(PROFILE_A, Domain.Tax));

        // Meaningful edit detaches only that domain, leaving defaults and PROFILE_B untouched.
        Assertions.assertEquals(WriteResult.Changed, profileConfig.setTax(1.0));
        Assertions.assertTrue(profileConfig.isOverridden(PROFILE_A, Domain.Tax));
        Assertions.assertEquals(1.0, profileConfig.effectiveTax());
        Assertions.assertEquals(ProfileDefaults.DEFAULT_TAX, config.profileDefaults.tax);

        // Returning to a value equal to the default does NOT auto-restore inheritance.
        Assertions.assertEquals(WriteResult.Changed, profileConfig.setTax(ProfileDefaults.DEFAULT_TAX));
        Assertions.assertTrue(profileConfig.isOverridden(PROFILE_A, Domain.Tax));

        // Removing all bookmarks creates an explicit empty override distinct from inheritance.
        Assertions.assertEquals(WriteResult.Changed, profileConfig.mutateBookmarks(list -> {
            list.clear();
            return true;
        }));
        Assertions.assertTrue(profileConfig.isOverridden(PROFILE_A, Domain.Bookmarks));
        Assertions.assertTrue(profileConfig.effectiveBookmarks().isEmpty());
        Assertions.assertEquals(List.of(DIAMOND), config.profileDefaults.bookmarks);

        // Switching to PROFILE_B isolates overrides and rejects stale-scope edits captured for PROFILE_A.
        var scopeB = new Scope.Verified(PROFILE_B);
        profileConfig.updateScope(scopeB, "Mango");
        Assertions.assertEquals(List.of(DIAMOND), profileConfig.effectiveBookmarks());
        Assertions.assertEquals(WriteResult.StaleScope, profileConfig.setTaxFor(scopeA, 1.25));
        Assertions.assertEquals(ProfileDefaults.DEFAULT_TAX, profileConfig.effectiveTax());
    }

    @Test
    void maintenanceNeverDetachesInheritedDomainsOrMutatesLegacyBackup() {
        var config = new Config();
        config.profileDefaults.bookmarks.add(null);
        config.profileDefaults.bookmarks.add(DIAMOND);
        config.profileDefaults.orderPresets.volumes().addAll(List.of(128, 64, 64));
        var legacy = new ProfileScopedConfig();
        legacy.bookmarks = new java.util.ArrayList<>(List.of(DIAMOND));
        legacy.orderPresets = new com.github.lutzluca.btrbz.core.widgets.presets.OrderPresetsData(List.of(128, 64));
        config.legacyProfile = legacy;

        var profileConfig = new ProfileConfig(() -> config, () -> {});
        profileConfig.updateScope(new Scope.Verified(PROFILE_A), "Papaya");

        Assertions.assertTrue(profileConfig.cleanNullBookmarks());
        Assertions.assertTrue(profileConfig.refreshAllBookmarkProducts(
            product -> new IndexedProduct(product.productId(), "§bEnchanted Diamond")));
        Assertions.assertTrue(profileConfig.normalizeAllOrderPresets(
            data -> OrderPresetsComponent.normalizeInPlace(data.volumes())));

        Assertions.assertFalse(profileConfig.isOverridden(PROFILE_A, Domain.Bookmarks));
        Assertions.assertFalse(profileConfig.isOverridden(PROFILE_A, Domain.OrderPresets));
        Assertions.assertEquals(List.of(64, 128), profileConfig.effectiveOrderPresets().volumes());

        // Legacy backup stays untouched by background maintenance.
        Assertions.assertEquals("Enchanted Diamond",
            config.legacyProfile.bookmarks.getFirst().product().formattedName());
        Assertions.assertEquals(List.of(128, 64), config.legacyProfile.orderPresets.volumes());
    }

    @Test
    void saveAsSharedDefaultsAndFollowCopyAndDuplicateNameDisambiguationWorkCleanly() {
        var config = new Config();
        var profileConfig = new ProfileConfig(() -> config, () -> {});

        profileConfig.updateScope(new Scope.Verified(PROFILE_A), "Papaya");
        profileConfig.setProfileMode(ProfileMode.Preference.Ironman);
        profileConfig.setTax(1.0);
        profileConfig.setDailyLimit(20_000_000_000L);
        profileConfig.mutateBookmarks(list -> {
            list.add(COOKIE);
            return true;
        });
        profileConfig.mutateOrderPresets(data -> OrderPresetsComponent.addVolume(data.volumes(), 160));
        profileConfig.recordDailyTransaction(5_000_000.0, 20_000L);

        // Copy all from PROFILE_A to PROFILE_B: copies effective settings deeply, never copies dailyUsage.
        profileConfig.updateScope(new Scope.Verified(PROFILE_B), "Papaya");
        Assertions.assertTrue(profileConfig.displayLabel(PROFILE_A).contains(ProfileConfig.shortId(PROFILE_A)));
        Assertions.assertTrue(profileConfig.displayLabel(PROFILE_B).contains(ProfileConfig.shortId(PROFILE_B)));

        Assertions.assertTrue(profileConfig.copyFromProfile(PROFILE_A, PROFILE_B));
        Assertions.assertEquals(ProfileMode.Preference.Ironman, profileConfig.effectiveProfileMode());
        Assertions.assertEquals(20_000_000_000L, profileConfig.effectiveDailyLimit());
        Assertions.assertEquals(List.of(COOKIE), profileConfig.effectiveBookmarks());
        Assertions.assertEquals(List.of(160), profileConfig.effectiveOrderPresets().volumes());
        Assertions.assertEquals(0.0, profileConfig.currentDailyUsage().orElseThrow().used());

        // Mutating PROFILE_B's copied presets does not mutate PROFILE_A's presets.
        profileConfig.mutateOrderPresets(data -> OrderPresetsComponent.addVolume(data.volumes(), 640));
        Assertions.assertEquals(List.of(160), profileConfig.orderPresetsFor(PROFILE_A).volumes());
        Assertions.assertEquals(List.of(160, 640), profileConfig.orderPresetsFor(PROFILE_B).volumes());

        // Save PROFILE_A as shared defaults and follow: updates profileDefaults and clears PROFILE_A overrides.
        Assertions.assertTrue(profileConfig.saveProfileAsSharedDefaultsAndFollow(PROFILE_A));
        Assertions.assertEquals(1.0, config.profileDefaults.tax);
        Assertions.assertEquals(List.of(160), config.profileDefaults.orderPresets.volumes());
        Assertions.assertFalse(profileConfig.isOverridden(PROFILE_A, Domain.Tax));
        Assertions.assertFalse(profileConfig.isOverridden(PROFILE_A, Domain.Bookmarks));
        Assertions.assertFalse(profileConfig.isOverridden(PROFILE_A, Domain.OrderPresets));
        Assertions.assertFalse(profileConfig.saveProfileAsSharedDefaultsAndFollow(PROFILE_A));

        // Explicit inherit resets PROFILE_B back to shared defaults without deleting dailyUsage.
        profileConfig.recordDailyTransaction(123_456.0, 20_000L);
        Assertions.assertTrue(profileConfig.inheritAll(PROFILE_B));
        Assertions.assertEquals(ProfileMode.Preference.Ironman, profileConfig.effectiveProfileMode());
        Assertions.assertEquals(1.0, profileConfig.effectiveTax());
        Assertions.assertEquals(20_000_000_000L, profileConfig.effectiveDailyLimit());
        Assertions.assertEquals(List.of(COOKIE), profileConfig.effectiveBookmarks());
        Assertions.assertEquals(List.of(160), profileConfig.effectiveOrderPresets().volumes());
        Assertions.assertEquals(123_456.0, profileConfig.currentDailyUsage().orElseThrow().used());
    }

    @Test
    void roundTripsProfileDefaultsAndScopedOverridesThroughConfigStore() {
        var path = this.tempDir.resolve("profile-scoped.json");
        var store = new ConfigStore(path);
        var profileConfig = new ProfileConfig(store::config, store::save);

        profileConfig.setTax(1.25);
        profileConfig.mutateOrderPresets(data -> OrderPresetsComponent.addVolume(data.volumes(), 64));

        profileConfig.updateScope(new Scope.Verified(PROFILE_A), "Papaya");
        profileConfig.setProfileMode(ProfileMode.Preference.Ironman);
        profileConfig.setDailyLimit(25_000_000_000L);
        profileConfig.mutateBookmarks(list -> {
            list.add(COOKIE);
            return true;
        });
        profileConfig.recordDailyTransaction(9_000_000.0, 20_100L);

        var reloadedStore = new ConfigStore(path);
        Assertions.assertTrue(reloadedStore.load());
        var reloaded = new ProfileConfig(reloadedStore::config, reloadedStore::save);
        Assertions.assertEquals(1.25, reloaded.effectiveTax());
        Assertions.assertEquals(List.of(64), reloaded.effectiveOrderPresets().volumes());

        reloaded.updateScope(new Scope.Verified(PROFILE_A), null);
        Assertions.assertEquals("Papaya", reloaded.displayLabel(PROFILE_A));
        Assertions.assertEquals(ProfileMode.Preference.Ironman, reloaded.effectiveProfileMode());
        Assertions.assertEquals(1.25, reloaded.effectiveTax());
        Assertions.assertFalse(reloaded.isOverridden(PROFILE_A, Domain.Tax));
        Assertions.assertEquals(25_000_000_000L, reloaded.effectiveDailyLimit());
        Assertions.assertEquals(List.of(COOKIE), reloaded.effectiveBookmarks());
        Assertions.assertEquals(9_000_000.0, reloaded.currentDailyUsage().orElseThrow().used());
        Assertions.assertEquals(20_100L, reloaded.currentDailyUsage().orElseThrow().epochDay());
    }

    @Test
    void yaclOptionForgetPendingValuePreventsStaleOverwriteAfterProfileManagerInherit() {
        var config = new Config();
        var profileConfig = new ProfileConfig(() -> config, () -> {});
        var scopeA = new Scope.Verified(PROFILE_A);
        profileConfig.updateScope(scopeA, "Papaya");
        profileConfig.setProfileMode(ProfileMode.Preference.Ironman);

        var modeOption = Option.<ProfileMode.Preference>createBuilder()
            .name(Component.literal("Profile Mode"))
            .binding(
                ProfileMode.Preference.Auto,
                profileConfig::effectiveProfileMode,
                pref -> profileConfig.setProfileModeFor(scopeA, pref))
            .controller(opt -> EnumControllerBuilder.create(opt).enumClass(ProfileMode.Preference.class))
            .build();

        // Profile manager resets Profile Mode to shared default (Auto) and calls forgetPendingValue().
        Assertions.assertTrue(profileConfig.inherit(PROFILE_A, Domain.ProfileMode));
        modeOption.forgetPendingValue();
        Assertions.assertFalse(modeOption.changed());

        // Saving the YACL screen afterwards must NOT restore the old Ironman override.
        modeOption.applyValue();
        Assertions.assertFalse(profileConfig.isOverridden(PROFILE_A, Domain.ProfileMode));
        Assertions.assertEquals(ProfileMode.Preference.Auto, profileConfig.effectiveProfileMode());
    }

    @Test
    void refreshAllBookmarkProductsBumpsBookmarksChangesToken() {
        var config = new Config();
        var saves = new AtomicInteger();
        var profileConfig = new ProfileConfig(() -> config, saves::incrementAndGet);
        profileConfig.mutateBookmarks(list -> {
            list.add(DIAMOND);
            return true;
        });

        long revBefore = profileConfig.bookmarksChanges().revision();
        int savesBefore = saves.get();
        boolean changed = profileConfig.refreshAllBookmarkProducts(
            product -> new IndexedProduct(product.productId(), "§b" + product.strippedName()));

        Assertions.assertTrue(changed);
        Assertions.assertTrue(profileConfig.bookmarksChanges().revision() > revBefore);
        Assertions.assertEquals(savesBefore + 1, saves.get());
    }
}
