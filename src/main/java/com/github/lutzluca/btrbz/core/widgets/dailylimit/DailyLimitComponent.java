package com.github.lutzluca.btrbz.core.widgets.dailylimit;

import com.github.lutzluca.btrbz.cache.CacheDependencies;
import com.github.lutzluca.btrbz.cache.CacheToken;
import com.github.lutzluca.btrbz.core.config.ProfileConfig;
import com.github.lutzluca.btrbz.core.widgets.cache.UtcDayTracker;
import java.util.Objects;
import lombok.Getter;
import lombok.experimental.Accessors;

/** Durable UTC daily accounting scoped per verified SkyBlock profile. */
public final class DailyLimitComponent {
    /** Hypixel caps each individual Bazaar transaction's daily-limit contribution at Integer.MAX_VALUE. */
    static final double MAX_TRANSACTION_CONTRIBUTION = Integer.MAX_VALUE;

    private final ProfileConfig profileConfig;
    @Getter
    @Accessors(fluent = true)
    private final UtcDayTracker utcDayTracker;
    @Getter
    @Accessors(fluent = true)
    private final CacheToken dataChanges = CacheToken.named("daily-limit.data");

    public DailyLimitComponent(ProfileConfig profileConfig, UtcDayTracker utcDayTracker) {
        this.profileConfig = Objects.requireNonNull(profileConfig, "profileConfig");
        this.utcDayTracker = Objects.requireNonNull(utcDayTracker, "utcDayTracker");
        this.resetForCurrentUtcDay();
    }

    public CacheDependencies dataDependencies() {
        return CacheDependencies.of(
            this.dataChanges,
            this.profileConfig.dailyLimitChanges(),
            this.utcDayTracker.changes());
    }

    public void onProfileScopeChanged() {
        this.resetForCurrentUtcDay();
        this.dataChanges.invalidate("profile scope changed");
    }

    public void onTransaction(double amount) {
        if (!Double.isFinite(amount) || amount <= 0.0) {
            return;
        }
        double capped = Math.min(amount, MAX_TRANSACTION_CONTRIBUTION);
        long today = this.utcDayTracker.currentDay();
        this.profileConfig.resetDailyUsageIfNeeded(today);
        if (this.profileConfig.recordDailyTransaction(capped, today)) {
            this.dataChanges.invalidate("daily Bazaar usage changed");
        }
    }

    public Usage currentUsage() {
        long today = this.utcDayTracker.currentDay();
        this.profileConfig.resetDailyUsageIfNeeded(today);
        long limit = this.profileConfig.effectiveDailyLimit();
        var usage = this.profileConfig.currentDailyUsage();
        if (usage.isEmpty()) {
            return new Usage(0.0, limit, -1L, false);
        }
        var current = usage.get();
        return new Usage(current.used(), limit, current.epochDay(), true);
    }

    public boolean resetForCurrentUtcDay() {
        return this.resetForDay(this.utcDayTracker.currentDay());
    }

    public boolean resetForDay(long epochDay) {
        boolean changed = this.profileConfig.resetDailyUsageIfNeeded(epochDay);
        if (changed) {
            this.dataChanges.invalidate("daily Bazaar usage reset");
        }
        return changed;
    }

    public record Usage(double used, double limit, long lastResetEpochDay, boolean available) {}
}
