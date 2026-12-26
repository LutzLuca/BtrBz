package com.github.lutzluca.btrbz.core.config;

import com.github.lutzluca.btrbz.core.runtime.ProfileMode;
import com.github.lutzluca.btrbz.core.widgets.bookmarks.BookmarksWidgetConfig.BookmarkedProduct;
import com.github.lutzluca.btrbz.core.widgets.presets.OrderPresetsData;
import java.util.ArrayList;
import java.util.List;

/** Shared global default values inherited by SkyBlock profiles unless overridden. */
public final class ProfileDefaults {
    public static final double DEFAULT_TAX = 1.125;
    public static final long DEFAULT_DAILY_LIMIT = 15_000_000_000L;

    public ProfileMode.Preference profileMode = ProfileMode.Preference.Auto;
    public double tax = DEFAULT_TAX;
    public long dailyLimit = DEFAULT_DAILY_LIMIT;
    public List<BookmarkedProduct> bookmarks = new ArrayList<>();
    public OrderPresetsData orderPresets = new OrderPresetsData();

    public ProfileMode.Preference safeProfileMode() {
        return this.profileMode != null ? this.profileMode : ProfileMode.Preference.Auto;
    }

    public double safeTax() {
        return Double.isFinite(this.tax) && this.tax >= 0 ? this.tax : DEFAULT_TAX;
    }

    public long safeDailyLimit() {
        return this.dailyLimit > 0 ? this.dailyLimit : DEFAULT_DAILY_LIMIT;
    }

    public List<BookmarkedProduct> safeBookmarks() {
        if (this.bookmarks == null) {
            this.bookmarks = new ArrayList<>();
        }
        return this.bookmarks;
    }

    public OrderPresetsData safeOrderPresets() {
        if (this.orderPresets == null) {
            this.orderPresets = new OrderPresetsData();
        }
        return this.orderPresets;
    }
}
