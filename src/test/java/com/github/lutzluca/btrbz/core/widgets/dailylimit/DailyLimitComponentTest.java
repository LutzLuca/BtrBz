package com.github.lutzluca.btrbz.core.widgets.dailylimit;

import com.github.lutzluca.btrbz.core.config.Config;
import com.github.lutzluca.btrbz.core.config.ProfileConfig;
import com.github.lutzluca.btrbz.core.config.ProfileConfig.Scope;
import com.github.lutzluca.btrbz.core.widgets.cache.UtcDayTracker;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetDisplayOptions.NumberStyle;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class DailyLimitComponentTest {
    private static final UUID PROFILE_A = UUID.fromString("57ae3cb0-fa01-4eb2-bc51-34529412d3bb");
    private static final UUID PROFILE_B = UUID.fromString("0f053cff-1f1f-4f6c-ad16-b1a486bb84de");

    @Test
    void formatsCompactAndExactValues() {
        var preview = DailyLimitWidgetData.preview();

        Assertions.assertEquals("11.25B / 15B", DailyLimitWidgetView.formattedValue(preview, NumberStyle.Compact));
        Assertions.assertEquals(
            "11,250,000,000 / 15,000,000,000",
            DailyLimitWidgetView.formattedValue(preview, NumberStyle.Exact));
    }

    @Test
    void accountsPerVerifiedProfileIgnoresUnverifiedTransactionsAndRollsOverIndependently() {
        var config = new Config();
        var saves = new AtomicInteger();
        var profileConfig = new ProfileConfig(() -> config, saves::incrementAndGet);
        long[] epochDay = {20_000L};
        var dayTracker = new UtcDayTracker(() -> epochDay[0]);
        var component = new DailyLimitComponent(profileConfig, dayTracker);

        // Unverified scope ignores transactions and reports unavailable usage.
        profileConfig.updateScope(Scope.Unverified.INSTANCE, null);
        component.onTransaction(5_000.0);
        Assertions.assertFalse(component.currentUsage().available());

        // Verified profile A records transactions independently.
        profileConfig.updateScope(new Scope.Verified(PROFILE_A), "Papaya");
        component.onProfileScopeChanged();
        component.onTransaction(1_250.0);
        Assertions.assertSame(dayTracker, component.utcDayTracker());
        Assertions.assertTrue(component.currentUsage().available());
        Assertions.assertEquals(1_250.0, component.currentUsage().used());
        Assertions.assertEquals(20_000L, component.currentUsage().lastResetEpochDay());

        // Switching to profile B starts at 0 without disturbing profile A.
        profileConfig.updateScope(new Scope.Verified(PROFILE_B), "Mango");
        component.onProfileScopeChanged();
        Assertions.assertEquals(0.0, component.currentUsage().used());
        component.onTransaction(4_000.0);
        Assertions.assertEquals(4_000.0, component.currentUsage().used());

        // UTC day rollover resets active profile B on next check while profile A resets lazily when visited.
        epochDay[0] = 20_001L;
        Assertions.assertTrue(component.resetForCurrentUtcDay());
        Assertions.assertEquals(0.0, component.currentUsage().used());
        Assertions.assertFalse(component.resetForCurrentUtcDay());

        profileConfig.updateScope(new Scope.Verified(PROFILE_A), "Papaya");
        component.onProfileScopeChanged();
        Assertions.assertEquals(0.0, component.currentUsage().used());
        Assertions.assertEquals(20_001L, component.currentUsage().lastResetEpochDay());
    }

    @Test
    void capsEachTransactionContributionAtIntegerMaxValue() {
        var config = new Config();
        var saves = new AtomicInteger();
        var profileConfig = new ProfileConfig(() -> config, saves::incrementAndGet);
        var dayTracker = new UtcDayTracker(() -> 20_000L);
        var component = new DailyLimitComponent(profileConfig, dayTracker);

        profileConfig.updateScope(new Scope.Verified(PROFILE_A), "Mango");
        component.onProfileScopeChanged();

        component.onTransaction(2_500_000_000.0);
        component.onTransaction(2_500_000_000.0);
        component.onTransaction(500_000.0);
        component.onTransaction(-100.0);
        component.onTransaction(Double.NaN);

        Assertions.assertEquals(
            2.0 * Integer.MAX_VALUE + 500_000.0,
            component.currentUsage().used());
    }
}
