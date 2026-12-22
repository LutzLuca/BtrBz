package com.github.lutzluca.btrbz.core.widgets.dailylimit;

import java.util.OptionalLong;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class DailyLimitWidgetSettingsTest {
    @Test
    void parseLimitSupportsPlainCommasAndCaseInsensitiveShorthand() {
        Assertions.assertEquals(OptionalLong.of(15_000_000_000L), DailyLimitWidgetSettings.parseLimit("15000000000"));
        Assertions.assertEquals(OptionalLong.of(15_000_000_000L),
            DailyLimitWidgetSettings.parseLimit("15,000,000,000"));
        Assertions.assertEquals(OptionalLong.of(15_000_000_000L), DailyLimitWidgetSettings.parseLimit("15b"));
        Assertions.assertEquals(OptionalLong.of(15_000_000_000L), DailyLimitWidgetSettings.parseLimit("15B"));
        Assertions.assertEquals(OptionalLong.of(1_500_000_000L), DailyLimitWidgetSettings.parseLimit("1.5b"));
        Assertions.assertEquals(OptionalLong.of(500_000_000L), DailyLimitWidgetSettings.parseLimit("500m"));
        Assertions.assertEquals(OptionalLong.of(250_000L), DailyLimitWidgetSettings.parseLimit("250K"));
    }

    @Test
    void parseLimitRejectsZeroNegativeMalformedAndOverflow() {
        Assertions.assertEquals(OptionalLong.empty(), DailyLimitWidgetSettings.parseLimit(""));
        Assertions.assertEquals(OptionalLong.empty(), DailyLimitWidgetSettings.parseLimit("   "));
        Assertions.assertEquals(OptionalLong.empty(), DailyLimitWidgetSettings.parseLimit("0"));
        Assertions.assertEquals(OptionalLong.empty(), DailyLimitWidgetSettings.parseLimit("0b"));
        Assertions.assertEquals(OptionalLong.empty(), DailyLimitWidgetSettings.parseLimit("-100"));
        Assertions.assertEquals(OptionalLong.empty(), DailyLimitWidgetSettings.parseLimit("15bb"));
        Assertions.assertEquals(OptionalLong.empty(), DailyLimitWidgetSettings.parseLimit("15,00"));
        Assertions.assertEquals(OptionalLong.empty(), DailyLimitWidgetSettings.parseLimit("15."));
        Assertions.assertEquals(OptionalLong.empty(), DailyLimitWidgetSettings.parseLimit("999999999999b"));
    }

    @Test
    void formatLimitFormatsPositiveWholeNumbersWithCommas() {
        Assertions.assertEquals("15,000,000,000", DailyLimitWidgetSettings.formatLimit(15_000_000_000.0));
        Assertions.assertEquals("1", DailyLimitWidgetSettings.formatLimit(0.0));
    }
}
