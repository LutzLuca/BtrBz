package com.github.lutzluca.btrbz.core.config;

import com.github.lutzluca.btrbz.cache.CacheToken;
import com.github.lutzluca.btrbz.core.config.ProfileScopedConfig.DailyUsage;
import com.github.lutzluca.btrbz.core.runtime.ProfileMode;
import com.github.lutzluca.btrbz.core.widgets.bookmarks.BookmarksWidgetConfig.BookmarkedProduct;
import com.github.lutzluca.btrbz.core.widgets.data.BazaarWidgetViewData;
import com.github.lutzluca.btrbz.core.widgets.presets.OrderPresetsData;
import com.github.lutzluca.btrbz.data.IndexedProduct;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import lombok.Getter;
import lombok.experimental.Accessors;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.Nullable;

/**
 * Owns SkyBlock profile-scoped configuration resolution, copy-on-write overrides, live shared
 * defaults inheritance, one-shot copying, and invalidation.
 */
@Slf4j
public final class ProfileConfig {

    private final Supplier<Config> configSupplier;
    private final Runnable saveAction;
    private final List<Consumer<Scope>> scopeListeners = new ArrayList<>();
    private final List<Consumer<NewProfileEvent>> newProfileListeners = new ArrayList<>();

    @Getter
    @Accessors(fluent = true)
    private final CacheToken dailyLimitChanges = CacheToken.named("profile.daily-limit");

    @Getter
    @Accessors(fluent = true)
    private final CacheToken bookmarksChanges = CacheToken.named("profile.bookmarks");

    @Getter
    @Accessors(fluent = true)
    private final CacheToken presetsChanges = CacheToken.named("profile.presets");

    private Scope scope = Scope.OutsideSkyBlock.INSTANCE;

    public ProfileConfig(Supplier<Config> configSupplier, Runnable saveAction) {
        this.configSupplier = Objects.requireNonNull(configSupplier, "configSupplier");
        this.saveAction = Objects.requireNonNull(saveAction, "saveAction");
    }

    /** Creates an isolated in-memory ProfileConfig for UI previews and Storybook. */
    public static ProfileConfig isolated() {
        var copy = new Config();
        return new ProfileConfig(() -> copy, () -> {});
    }

    public void addScopeChangeListener(Consumer<Scope> listener) {
        this.scopeListeners.add(Objects.requireNonNull(listener, "listener"));
    }

    public void addNewProfileListener(Consumer<NewProfileEvent> listener) {
        this.newProfileListeners.add(Objects.requireNonNull(listener, "listener"));
    }

    public Scope scope() {
        return this.scope;
    }

    public Optional<UUID> verifiedProfileId() {
        return this.scope instanceof Scope.Verified verified
            ? Optional.of(verified.profileId())
            : Optional.empty();
    }

    public boolean canWriteActiveScope() {
        return !(this.scope instanceof Scope.Unverified);
    }

    /** Updates the active profile scope from ProfileTracker's authoritative lifecycle state. */
    public void updateScope(Scope nextScope, @Nullable String detectedName) {
        Objects.requireNonNull(nextScope, "nextScope");
        boolean scopeChanged = !this.scope.equals(nextScope);
        this.scope = nextScope;

        NewProfileEvent discovery = null;
        if (nextScope instanceof Scope.Verified verified) {
            boolean existedBefore = this.profiles().containsKey(profileKey(verified.profileId()));
            int existingCount = this.profiles().size();
            boolean entryCreated = this.ensureProfileEntry(verified.profileId(), detectedName);
            if (entryCreated) {
                this.saveAction.run();
            }
            if (!existedBefore && !this.shouldPromptLegacyImport()) {
                boolean customDefaults = this.hasCustomSharedDefaults();
                if (existingCount > 0 || customDefaults) {
                    discovery = new NewProfileEvent(verified.profileId(), existingCount, customDefaults);
                }
            }
        }

        if (scopeChanged) {
            log.debug("ProfileConfig scope changed: scope={}", nextScope);
            this.invalidateAll("profile scope changed");
            for (var listener : List.copyOf(this.scopeListeners)) {
                try {
                    listener.accept(nextScope);
                } catch (RuntimeException err) {
                    log.error("ProfileConfig scope listener failed for scope {}", nextScope, err);
                }
            }
        }

        if (discovery != null) {
            for (var listener : List.copyOf(this.newProfileListeners)) {
                try {
                    listener.accept(discovery);
                } catch (RuntimeException err) {
                    log.error("ProfileConfig new-profile listener failed for {}", discovery.profileId(), err);
                }
            }
        }
    }

    // --- Effective value reads (pass null profileId to read shared defaults directly) ---

    public ProfileMode.Preference effectiveProfileMode() {
        return this.profileModeFor(this.activeTargetId());
    }

    public ProfileMode.Preference profileModeFor(@Nullable UUID profileId) {
        var profile = this.findProfile(profileId);
        if (profile != null && profile.profileMode != null) {
            return profile.profileMode;
        }
        return this.defaults().safeProfileMode();
    }

    public double effectiveTax() {
        return this.taxFor(this.activeTargetId());
    }

    public double taxFor(@Nullable UUID profileId) {
        var profile = this.findProfile(profileId);
        if (profile != null && profile.tax != null && Double.isFinite(profile.tax) && profile.tax >= 0) {
            return profile.tax;
        }
        return this.defaults().safeTax();
    }

    public long effectiveDailyLimit() {
        return this.dailyLimitFor(this.activeTargetId());
    }

    public long dailyLimitFor(@Nullable UUID profileId) {
        var profile = this.findProfile(profileId);
        if (profile != null && profile.dailyLimit != null && profile.dailyLimit > 0) {
            return profile.dailyLimit;
        }
        return this.defaults().safeDailyLimit();
    }

    public List<BookmarkedProduct> effectiveBookmarks() {
        return this.bookmarksFor(this.activeTargetId());
    }

    public List<BookmarkedProduct> bookmarksFor(@Nullable UUID profileId) {
        var profile = this.findProfile(profileId);
        List<BookmarkedProduct> source = (profile != null && profile.bookmarks != null)
            ? profile.bookmarks
            : this.defaults().safeBookmarks();
        return copyNonNullBookmarks(source);
    }

    public OrderPresetsData effectiveOrderPresets() {
        return this.orderPresetsFor(this.activeTargetId());
    }

    public OrderPresetsData orderPresetsFor(@Nullable UUID profileId) {
        var profile = this.findProfile(profileId);
        if (profile != null && profile.orderPresets != null) {
            return profile.orderPresets.copy();
        }
        return this.defaults().safeOrderPresets().copy();
    }

    public boolean isOverridden(@Nullable UUID profileId, Domain domain) {
        var profile = this.findProfile(profileId);
        if (profile == null) {
            return false;
        }
        return switch (domain) {
            case ProfileMode -> profile.profileMode != null;
            case Tax -> profile.tax != null;
            case DailyLimit -> profile.dailyLimit != null;
            case Bookmarks -> profile.bookmarks != null;
            case OrderPresets -> profile.orderPresets != null;
        };
    }

    public Optional<DailyUsage> currentDailyUsage() {
        if (!(this.scope instanceof Scope.Verified verified)) {
            return Optional.empty();
        }
        var profile = this.requireProfile(verified.profileId());
        return Optional.of(profile.safeDailyUsage());
    }

    // --- Typed mutations (copy-on-write on Verified, blocked on Unverified, defaults on OutsideSkyBlock) ---

    public WriteResult setProfileMode(ProfileMode.Preference value) {
        return this.setProfileModeFor(this.scope, value);
    }

    public WriteResult setProfileModeFor(Scope expectedScope, ProfileMode.Preference value) {
        Objects.requireNonNull(value, "value");
        var check = this.checkWritable(expectedScope);
        if (check != null) {
            return check;
        }
        if (expectedScope instanceof Scope.Verified verified) {
            if (this.profileModeFor(verified.profileId()) == value) {
                return WriteResult.Unchanged;
            }
            this.requireProfile(verified.profileId()).profileMode = value;
        } else {
            if (this.defaults().safeProfileMode() == value) {
                return WriteResult.Unchanged;
            }
            this.defaults().profileMode = value;
        }
        this.saveAction.run();
        return WriteResult.Changed;
    }

    public WriteResult setTax(double rate) {
        return this.setTaxFor(this.scope, rate);
    }

    public WriteResult setTaxFor(Scope expectedScope, double rate) {
        if (!Double.isFinite(rate) || rate < 0) {
            return WriteResult.Unchanged;
        }
        var check = this.checkWritable(expectedScope);
        if (check != null) {
            return check;
        }
        if (expectedScope instanceof Scope.Verified verified) {
            if (Double.compare(this.taxFor(verified.profileId()), rate) == 0) {
                return WriteResult.Unchanged;
            }
            this.requireProfile(verified.profileId()).tax = rate;
        } else {
            if (Double.compare(this.defaults().safeTax(), rate) == 0) {
                return WriteResult.Unchanged;
            }
            this.defaults().tax = rate;
        }
        this.saveAction.run();
        return WriteResult.Changed;
    }

    public WriteResult setDailyLimitFor(Scope expectedScope, long limit) {
        if (limit <= 0) {
            return WriteResult.Unchanged;
        }
        var check = this.checkWritable(expectedScope);
        if (check != null) {
            return check;
        }
        if (expectedScope instanceof Scope.Verified verified) {
            if (this.dailyLimitFor(verified.profileId()) == limit) {
                return WriteResult.Unchanged;
            }
            this.requireProfile(verified.profileId()).dailyLimit = limit;
        } else {
            if (this.defaults().safeDailyLimit() == limit) {
                return WriteResult.Unchanged;
            }
            this.defaults().dailyLimit = limit;
        }
        this.dailyLimitChanges.invalidate("daily limit changed");
        this.saveAction.run();
        return WriteResult.Changed;
    }

    public WriteResult setDailyLimit(long limit) {
        return this.setDailyLimitFor(this.scope, limit);
    }

    public WriteResult mutateBookmarks(Predicate<List<BookmarkedProduct>> mutator) {
        return this.mutateBookmarksFor(this.scope, mutator);
    }

    public WriteResult mutateBookmarksFor(Scope expectedScope, Predicate<List<BookmarkedProduct>> mutator) {
        Objects.requireNonNull(mutator, "mutator");
        var check = this.checkWritable(expectedScope);
        if (check != null) {
            return check;
        }
        UUID targetId = expectedScope instanceof Scope.Verified verified ? verified.profileId() : null;
        var current = this.bookmarksFor(targetId);
        var working = new ArrayList<>(current);
        boolean reportedChanged = mutator.test(working);
        working.removeIf(Objects::isNull);
        if (!reportedChanged || working.equals(current)) {
            return WriteResult.Unchanged;
        }
        if (targetId != null) {
            this.requireProfile(targetId).bookmarks = working;
        } else {
            this.defaults().bookmarks = working;
        }
        this.bookmarksChanges.invalidate("bookmarks changed");
        this.saveAction.run();
        return WriteResult.Changed;
    }

    public WriteResult mutateOrderPresets(Predicate<OrderPresetsData> mutator) {
        return this.mutateOrderPresetsFor(this.scope, mutator);
    }

    public WriteResult mutateOrderPresetsFor(Scope expectedScope, Predicate<OrderPresetsData> mutator) {
        Objects.requireNonNull(mutator, "mutator");
        var check = this.checkWritable(expectedScope);
        if (check != null) {
            return check;
        }
        UUID targetId = expectedScope instanceof Scope.Verified verified ? verified.profileId() : null;
        var current = this.orderPresetsFor(targetId);
        var working = current.copy();
        boolean reportedChanged = mutator.test(working);
        if (!reportedChanged || working.sameContent(current)) {
            return WriteResult.Unchanged;
        }
        if (targetId != null) {
            this.requireProfile(targetId).orderPresets = working;
        } else {
            this.defaults().orderPresets = working;
        }
        this.presetsChanges.invalidate("order presets changed");
        this.saveAction.run();
        return WriteResult.Changed;
    }

    // --- Per-profile daily usage accounting (never inherited or copied) ---

    public boolean resetDailyUsageIfNeeded(long epochDay) {
        if (!(this.scope instanceof Scope.Verified verified)) {
            return false;
        }
        var profile = this.requireProfile(verified.profileId());
        var usage = profile.safeDailyUsage();
        if (usage.epochDay() == epochDay) {
            return false;
        }
        profile.dailyUsage = new DailyUsage(epochDay, 0.0);
        this.dailyLimitChanges.invalidate("daily Bazaar usage reset");
        this.saveAction.run();
        return true;
    }

    public boolean recordDailyTransaction(double amount, long epochDay) {
        if (!(this.scope instanceof Scope.Verified verified)) {
            return false;
        }
        if (!Double.isFinite(amount) || amount <= 0.0) {
            return false;
        }
        var profile = this.requireProfile(verified.profileId());
        var usage = profile.safeDailyUsage();
        double baseUsed = usage.epochDay() == epochDay ? usage.used() : 0.0;
        profile.dailyUsage = new DailyUsage(epochDay, baseUsed + amount);
        this.dailyLimitChanges.invalidate("daily Bazaar usage changed");
        this.saveAction.run();
        return true;
    }

    // --- Maintenance operations (never detach inherited domains or mutate legacy backup) ---

    public boolean cleanNullBookmarks() {
        boolean changed = this.defaults().safeBookmarks().removeIf(Objects::isNull);
        for (var profile : this.profiles().values()) {
            if (profile != null && profile.bookmarks != null && profile.bookmarks.removeIf(Objects::isNull)) {
                changed = true;
            }
        }
        if (changed) {
            this.bookmarksChanges.invalidate("malformed bookmarks removed");
            this.saveAction.run();
        }
        return changed;
    }

    public boolean refreshAllBookmarkProducts(UnaryOperator<IndexedProduct> refresher) {
        Objects.requireNonNull(refresher, "refresher");
        boolean changed = refreshBookmarkList(this.defaults().safeBookmarks(), refresher);
        for (var profile : this.profiles().values()) {
            if (profile != null && profile.bookmarks != null
                && refreshBookmarkList(profile.bookmarks, refresher)) {
                changed = true;
            }
        }
        if (changed) {
            this.bookmarksChanges.invalidate("bookmark products refreshed");
            this.saveAction.run();
        }
        return changed;
    }

    public boolean normalizeAllOrderPresets(Predicate<OrderPresetsData> normalizer) {
        Objects.requireNonNull(normalizer, "normalizer");
        boolean changed = normalizer.test(this.defaults().safeOrderPresets());
        for (var profile : this.profiles().values()) {
            if (profile != null && profile.orderPresets != null && normalizer.test(profile.orderPresets)) {
                changed = true;
            }
        }
        if (changed) {
            this.presetsChanges.invalidate("order presets normalized");
            this.saveAction.run();
        }
        return changed;
    }

    // --- Shared defaults inspection and read-only legacy backup ---

    public boolean hasCustomSharedDefaults() {
        var defaults = this.defaults();
        return defaults.safeProfileMode() != ProfileMode.Preference.Auto
            || Math.abs(defaults.safeTax() - ProfileDefaults.DEFAULT_TAX) > 1e-6
            || defaults.safeDailyLimit() != ProfileDefaults.DEFAULT_DAILY_LIMIT
            || !defaults.safeBookmarks().isEmpty()
            || !defaults.safeOrderPresets().sameContent(new OrderPresetsData());
    }

    public boolean hasLegacyProfile() {
        return !this.legacyDomains().isEmpty();
    }

    public Set<Domain> legacyDomains() {
        var domains = EnumSet.noneOf(Domain.class);
        if (this.legacyProfileMode().isPresent()) {
            domains.add(Domain.ProfileMode);
        }
        if (this.legacyTax().isPresent()) {
            domains.add(Domain.Tax);
        }
        if (this.legacyDailyLimit().isPresent()) {
            domains.add(Domain.DailyLimit);
        }
        if (this.legacyBookmarks().isPresent()) {
            domains.add(Domain.Bookmarks);
        }
        if (this.legacyOrderPresets().isPresent()) {
            domains.add(Domain.OrderPresets);
        }
        return Set.copyOf(domains);
    }

    public Optional<ProfileMode.Preference> legacyProfileMode() {
        var legacy = this.configSupplier.get().legacyProfile;
        return legacy == null ? Optional.empty() : Optional.ofNullable(legacy.profileMode);
    }

    public OptionalDouble legacyTax() {
        var legacy = this.configSupplier.get().legacyProfile;
        if (legacy == null || legacy.tax == null || !Double.isFinite(legacy.tax) || legacy.tax < 0.0) {
            return OptionalDouble.empty();
        }
        return OptionalDouble.of(legacy.tax);
    }

    public OptionalLong legacyDailyLimit() {
        var legacy = this.configSupplier.get().legacyProfile;
        if (legacy == null || legacy.dailyLimit == null || legacy.dailyLimit <= 0L) {
            return OptionalLong.empty();
        }
        return OptionalLong.of(legacy.dailyLimit);
    }

    public Optional<List<BookmarkedProduct>> legacyBookmarks() {
        var legacy = this.configSupplier.get().legacyProfile;
        if (legacy == null || legacy.bookmarks == null || legacy.bookmarks.isEmpty()) {
            return Optional.empty();
        }
        var copied = copyNonNullBookmarks(legacy.bookmarks);
        return copied.isEmpty() ? Optional.empty() : Optional.of(List.copyOf(copied));
    }

    public Optional<OrderPresetsData> legacyOrderPresets() {
        var legacy = this.configSupplier.get().legacyProfile;
        if (legacy == null || legacy.orderPresets == null || legacy.orderPresets.volumes().isEmpty()) {
            return Optional.empty();
        }
        var filtered = legacy.orderPresets.volumes().stream()
            .filter(Objects::nonNull)
            .toList();
        return filtered.isEmpty() ? Optional.empty() : Optional.of(new OrderPresetsData(filtered));
    }

    public boolean shouldPromptLegacyImport() {
        return this.hasLegacyProfile() && !this.configSupplier.get().legacyPromptDismissed;
    }

    public String legacySummary() {
        var legacy = this.configSupplier.get().legacyProfile;
        if (legacy == null) {
            return "";
        }
        var parts = new ArrayList<String>();
        if (legacy.profileMode != null) {
            parts.add("Mode: " + legacy.profileMode.label());
        }
        if (legacy.tax != null && Double.isFinite(legacy.tax) && legacy.tax >= 0.0) {
            parts.add("Tax: " + legacy.tax + "%");
        }
        if (legacy.dailyLimit != null && legacy.dailyLimit > 0L) {
            parts.add("Daily Limit: " + BazaarWidgetViewData.formatCompact((double) legacy.dailyLimit));
        }
        if (legacy.bookmarks != null && !legacy.bookmarks.isEmpty()) {
            int count = (int) legacy.bookmarks.stream().filter(Objects::nonNull).count();
            if (count > 0) {
                parts.add(count + (count == 1 ? " bookmark" : " bookmarks"));
            }
        }
        if (legacy.orderPresets != null && !legacy.orderPresets.volumes().isEmpty()) {
            int count = legacy.orderPresets.volumes().size();
            parts.add(count + (count == 1 ? " preset" : " presets"));
        }
        return String.join(", ", parts);
    }

    /** Copies legacy settings into {@code targetId} while keeping {@code legacyProfile} intact as a backup. */
    public boolean importLegacyToProfile(UUID targetId) {
        Objects.requireNonNull(targetId, "targetId");
        var cfg = this.configSupplier.get();
        var legacy = cfg.legacyProfile;
        if (legacy == null || !this.hasLegacyProfile()) {
            return false;
        }
        var target = this.requireProfile(targetId);
        if (legacy.profileMode != null) {
            target.profileMode = legacy.profileMode;
        }
        if (legacy.tax != null && Double.isFinite(legacy.tax) && legacy.tax >= 0.0) {
            target.tax = legacy.tax;
        }
        if (legacy.dailyLimit != null && legacy.dailyLimit > 0L) {
            target.dailyLimit = legacy.dailyLimit;
        }
        if (legacy.bookmarks != null && !legacy.bookmarks.isEmpty()) {
            var copied = copyNonNullBookmarks(legacy.bookmarks);
            if (!copied.isEmpty()) {
                target.bookmarks = new ArrayList<>(copied);
            }
        }
        if (legacy.orderPresets != null && !legacy.orderPresets.volumes().isEmpty()) {
            var filtered = legacy.orderPresets.volumes().stream()
                .filter(Objects::nonNull)
                .toList();
            if (!filtered.isEmpty()) {
                target.orderPresets = new OrderPresetsData(filtered);
            }
        }
        cfg.legacyPromptDismissed = true;
        this.invalidateAll("legacy config imported to profile");
        this.saveAction.run();
        return true;
    }

    public boolean dismissLegacyPrompt() {
        var cfg = this.configSupplier.get();
        if (cfg.legacyPromptDismissed) {
            return false;
        }
        cfg.legacyPromptDismissed = true;
        this.saveAction.run();
        return true;
    }

    // --- Inheritance, Save & Follow, and one-shot copy ---

    public boolean inherit(UUID profileId, Domain domain) {
        Objects.requireNonNull(profileId, "profileId");
        Objects.requireNonNull(domain, "domain");
        var profile = this.findProfile(profileId);
        if (profile == null || !this.isOverridden(profileId, domain)) {
            return false;
        }
        switch (domain) {
            case ProfileMode -> profile.profileMode = null;
            case Tax -> profile.tax = null;
            case DailyLimit -> profile.dailyLimit = null;
            case Bookmarks -> profile.bookmarks = null;
            case OrderPresets -> profile.orderPresets = null;
        }
        this.invalidateDomain(domain, "profile domain reset to shared defaults");
        this.saveAction.run();
        return true;
    }

    public boolean inheritAll(UUID profileId) {
        Objects.requireNonNull(profileId, "profileId");
        var profile = this.findProfile(profileId);
        if (profile == null || !clearOverrides(profile)) {
            return false;
        }
        this.invalidateAll("all profile domains reset to shared defaults");
        this.saveAction.run();
        return true;
    }

    /**
     * Saves {@code profileId}'s effective settings into {@code profileDefaults} and clears its local
     * overrides so it follows shared defaults until edited again.
     */
    public boolean saveProfileAsSharedDefaultsAndFollow(UUID profileId) {
        Objects.requireNonNull(profileId, "profileId");
        var defaults = this.defaults();
        boolean changed = false;

        var mode = this.profileModeFor(profileId);
        if (defaults.safeProfileMode() != mode) {
            defaults.profileMode = mode;
            changed = true;
        }
        double tax = this.taxFor(profileId);
        if (Double.compare(defaults.safeTax(), tax) != 0) {
            defaults.tax = tax;
            changed = true;
        }
        long limit = this.dailyLimitFor(profileId);
        if (defaults.safeDailyLimit() != limit) {
            defaults.dailyLimit = limit;
            changed = true;
        }
        var bookmarks = this.bookmarksFor(profileId);
        if (!defaults.safeBookmarks().equals(bookmarks)) {
            defaults.bookmarks = new ArrayList<>(bookmarks);
            changed = true;
        }
        var presets = this.orderPresetsFor(profileId);
        if (!defaults.safeOrderPresets().sameContent(presets)) {
            defaults.orderPresets = presets.copy();
            changed = true;
        }

        var profile = this.findProfile(profileId);
        if (profile != null && clearOverrides(profile)) {
            changed = true;
        }

        if (changed) {
            this.invalidateAll("profile saved as shared defaults and switched to follow");
            this.saveAction.run();
        }
        return changed;
    }

    /**
     * Copies all five effective settings from {@code sourceId} to {@code targetId} as independent
     * overrides. Never copies {@code dailyUsage} or {@code lastKnownName}.
     */
    public boolean copyFromProfile(UUID sourceId, UUID targetId) {
        Objects.requireNonNull(sourceId, "sourceId");
        Objects.requireNonNull(targetId, "targetId");
        if (sourceId.equals(targetId) || this.findProfile(sourceId) == null) {
            return false;
        }
        var target = this.requireProfile(targetId);
        target.profileMode = this.profileModeFor(sourceId);
        target.tax = this.taxFor(sourceId);
        target.dailyLimit = this.dailyLimitFor(sourceId);
        target.bookmarks = new ArrayList<>(this.bookmarksFor(sourceId));
        target.orderPresets = this.orderPresetsFor(sourceId).copy();
        this.invalidateAll("all profile domains copied from another profile");
        this.saveAction.run();
        return true;
    }

    // --- Known profile display helpers ---

    public List<KnownProfile> knownProfiles() {
        var activeId = this.verifiedProfileId().orElse(null);
        var raw = new ArrayList<KnownProfile>();
        var nameCounts = new LinkedHashMap<String, Integer>();
        for (var entry : this.profiles().entrySet()) {
            UUID id;
            try {
                id = UUID.fromString(entry.getKey());
            } catch (IllegalArgumentException _) {
                continue;
            }
            var data = entry.getValue();
            String name = data != null && data.lastKnownName != null && !data.lastKnownName.isBlank()
                ? data.lastKnownName.trim()
                : null;
            if (name != null) {
                nameCounts.merge(name.toLowerCase(Locale.ROOT), 1, Integer::sum);
            }
            raw.add(new KnownProfile(id, name, id.equals(activeId), false));
        }
        var result = new ArrayList<KnownProfile>(raw.size());
        for (var item : raw) {
            boolean duplicate = item.name() != null
                && nameCounts.getOrDefault(item.name().toLowerCase(Locale.ROOT), 0) > 1;
            result.add(new KnownProfile(item.id(), item.name(), item.active(), duplicate));
        }
        return List.copyOf(result);
    }

    public String displayLabel(UUID profileId) {
        for (var known : this.knownProfiles()) {
            if (known.id().equals(profileId)) {
                return known.displayLabel();
            }
        }
        return shortId(profileId);
    }

    public String scopeDescription() {
        return switch (this.scope) {
            case Scope.OutsideSkyBlock _ -> "Shared defaults";
            case Scope.Unverified _ -> "Verifying profile (shared defaults, read-only)";
            case Scope.Verified verified -> this.displayLabel(verified.profileId());
        };
    }

    public static String shortId(UUID id) {
        return id.toString().substring(0, 8);
    }

    private static boolean clearOverrides(ProfileScopedConfig profile) {
        boolean changed = profile.profileMode != null
            || profile.tax != null
            || profile.dailyLimit != null
            || profile.bookmarks != null
            || profile.orderPresets != null;
        profile.profileMode = null;
        profile.tax = null;
        profile.dailyLimit = null;
        profile.bookmarks = null;
        profile.orderPresets = null;
        return changed;
    }

    private static List<BookmarkedProduct> copyNonNullBookmarks(List<BookmarkedProduct> source) {
        var result = new ArrayList<BookmarkedProduct>(source.size());
        for (var bookmark : source) {
            if (bookmark != null) {
                result.add(bookmark);
            }
        }
        return List.copyOf(result);
    }

    private @Nullable WriteResult checkWritable(Scope expectedScope) {
        Objects.requireNonNull(expectedScope, "expectedScope");
        if (!this.scope.equals(expectedScope)) {
            return WriteResult.StaleScope;
        }
        if (expectedScope instanceof Scope.Unverified) {
            return WriteResult.BlockedUnverified;
        }
        return null;
    }

    private boolean ensureProfileEntry(UUID profileId, @Nullable String detectedName) {
        String key = profileKey(profileId);
        var map = this.profiles();
        var existing = map.get(key);
        boolean changed = false;
        if (existing == null) {
            existing = new ProfileScopedConfig();
            map.put(key, existing);
            changed = true;
        }
        if (detectedName != null && !detectedName.isBlank()) {
            String trimmed = detectedName.trim();
            if (!trimmed.equals(existing.lastKnownName)) {
                existing.lastKnownName = trimmed;
                changed = true;
            }
        }
        return changed;
    }

    private @Nullable UUID activeTargetId() {
        return this.scope instanceof Scope.Verified verified ? verified.profileId() : null;
    }

    private ProfileDefaults defaults() {
        var cfg = this.configSupplier.get();
        if (cfg.profileDefaults == null) {
            cfg.profileDefaults = new ProfileDefaults();
        }
        return cfg.profileDefaults;
    }

    private Map<String, ProfileScopedConfig> profiles() {
        var cfg = this.configSupplier.get();
        if (cfg.profiles == null) {
            cfg.profiles = new LinkedHashMap<>();
        }
        return cfg.profiles;
    }

    private @Nullable ProfileScopedConfig findProfile(@Nullable UUID profileId) {
        if (profileId == null) {
            return null;
        }
        return this.profiles().get(profileKey(profileId));
    }

    private ProfileScopedConfig requireProfile(UUID profileId) {
        return this.profiles().computeIfAbsent(profileKey(profileId), _ -> new ProfileScopedConfig());
    }

    private static String profileKey(UUID profileId) {
        return profileId.toString();
    }

    private static boolean refreshBookmarkList(
        List<BookmarkedProduct> bookmarks,
        UnaryOperator<IndexedProduct> refresher
    ) {
        boolean changed = false;
        var iterator = bookmarks.listIterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            if (entry == null) {
                continue;
            }
            var refreshed = refresher.apply(entry.product());
            if (!refreshed.equals(entry.product())) {
                iterator.set(new BookmarkedProduct(refreshed));
                changed = true;
            }
        }
        return changed;
    }

    private void invalidateDomain(Domain domain, String reason) {
        switch (domain) {
            case ProfileMode, Tax -> {
            }
            case DailyLimit -> this.dailyLimitChanges.invalidate(reason);
            case Bookmarks -> this.bookmarksChanges.invalidate(reason);
            case OrderPresets -> this.presetsChanges.invalidate(reason);
        }
    }

    private void invalidateAll(String reason) {
        this.dailyLimitChanges.invalidate(reason);
        this.bookmarksChanges.invalidate(reason);
        this.presetsChanges.invalidate(reason);
    }

    public enum Domain {
        ProfileMode("Profile Mode"),
        Tax("Bazaar Tax"),
        DailyLimit("Daily Limit"),
        Bookmarks("Bookmarks"),
        OrderPresets("Quantity Presets");

        private final String label;

        Domain(String label) {
            this.label = label;
        }

        public String label() {
            return this.label;
        }
    }

    public sealed interface Scope permits Scope.OutsideSkyBlock, Scope.Unverified, Scope.Verified {
        record OutsideSkyBlock() implements Scope {
            public static final OutsideSkyBlock INSTANCE = new OutsideSkyBlock();
        }

        record Unverified() implements Scope {
            public static final Unverified INSTANCE = new Unverified();
        }

        record Verified(UUID profileId) implements Scope {
            public Verified {
                Objects.requireNonNull(profileId, "profileId");
            }
        }
    }

    public enum WriteResult {
        Changed,
        Unchanged,
        BlockedUnverified,
        StaleScope;

        public boolean applied() {
            return this == Changed;
        }

        public boolean rejected() {
            return this == BlockedUnverified || this == StaleScope;
        }
    }

    public record KnownProfile(UUID id, @Nullable String name, boolean active, boolean duplicateName) {
        public KnownProfile {
            Objects.requireNonNull(id, "id");
        }

        public String displayLabel() {
            if (this.name == null || this.name.isBlank()) {
                return shortId(this.id);
            }
            return this.duplicateName ? this.name + " (" + shortId(this.id) + ")" : this.name;
        }
    }

    public record NewProfileEvent(UUID profileId, int existingProfileCount, boolean customSharedDefaults) {
        public NewProfileEvent {
            Objects.requireNonNull(profileId, "profileId");
        }
    }
}
