package com.github.lutzluca.btrbz.core.config;

import com.github.lutzluca.btrbz.core.runtime.ProfileMode;
import com.github.lutzluca.btrbz.core.widgets.bookmarks.BookmarksWidgetConfig.BookmarkedProduct;
import com.github.lutzluca.btrbz.core.widgets.presets.OrderPresetsData;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/** Per-profile sparse overrides and non-inherited daily usage state keyed by SkyBlock profile UUID. */
public final class ProfileScopedConfig {
    public @Nullable String lastKnownName;
    public @Nullable ProfileMode.Preference profileMode;
    public @Nullable Double tax;
    public @Nullable Long dailyLimit;
    public @Nullable List<BookmarkedProduct> bookmarks;
    public @Nullable OrderPresetsData orderPresets;
    public DailyUsage dailyUsage = new DailyUsage(-1L, 0.0);

    public DailyUsage safeDailyUsage() {
        if (this.dailyUsage == null) {
            this.dailyUsage = new DailyUsage(-1L, 0.0);
        }
        return this.dailyUsage;
    }

    public record DailyUsage(long epochDay, double used) {
        public DailyUsage {
            if (!Double.isFinite(used) || used < 0.0) {
                used = 0.0;
            }
        }
    }
}
