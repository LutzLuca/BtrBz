package com.github.lutzluca.btrbz.utils;

import java.math.BigDecimal;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class UtilsTest {

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = "\u00a7a\u00a7lEnchanted Diamond")
    void stripsStandardLegacyFormattingCodes(String input) {
        Assertions.assertEquals(input == null ? "" : "Enchanted Diamond", Utils.stripFormattingCodes(input));
    }

    @Test
    void stripsNonstandardScoreboardFormattingTokens() {
        var line = "Purse: \u00a761,395,2\u00a7j\u00a7639,458";
        var stripped = Utils.stripScoreboardFormattingCodes(line);
        var parsed = Utils.parseUsFormattedNumber(stripped.replace("Purse:", "").trim());

        Assertions.assertEquals("Purse: 1,395,239,458", stripped);
        Assertions.assertTrue(parsed.isPresent());
        Assertions.assertEquals(1_395_239_458L, parsed.orElseThrow().longValue());
    }

    @ParameterizedTest(name = "{0}, places={1}, grouped={2} -> {3}")
    @CsvSource(delimiter = '|', value = {
        "1234.567 | 2 | true | 1,234.57",
        "1234.567 | 0 | true | 1,235",
        "1234.567 | 2 | false | 1234.57",
        "-12.3 | 2 | false | -12.30"
    })
    void formatsDecimals(double value, int places, boolean grouped, String expected) {
        Assertions.assertEquals(expected, Utils.formatDecimal(value, places, grouped));
    }

    @Test
    void rejectsNegativePrecisionInBothFormatters() {
        Assertions.assertAll(
            () -> Assertions.assertThrows(
                IllegalArgumentException.class, () -> Utils.formatDecimal(1.23, -1, true),
                "decimal precision"),
            () -> Assertions.assertThrows(
                IllegalArgumentException.class, () -> Utils.formatCompact(100, -1),
                "compact precision"));
    }

    @ParameterizedTest(name = "{0}, places={1} -> {2}")
    @CsvSource({
        "999, 0, 999",
        "1500, 1, 1.5k",
        "2500000, 1, 2.5M",
        "3100000000, 1, 3.1B",
        "1000, 1, 1.0k",
        "1000000, 1, 1.0M",
        "1000000000, 1, 1.0B",
        "999950, 1, 1.0M",
        "0, 0, 0",
        "-1500, 1, -1.5k"
    })
    void formatsCompactValuesAtRequestedPrecision(double value, int places, String expected) {
        Assertions.assertEquals(expected, Utils.formatCompact(value, places));
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
        "999950, 1M",
        "26120000000, 26.12B",
        "26000000000, 26B",
        "21200000, 21.2M",
        "875, 875"
    })
    void formatsWidgetValuesWithoutForcedTrailingZeros(double value, String expected) {
        Assertions.assertEquals(expected, Utils.formatCompact(value));
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource(delimiter = '|', value = {
        "1234 | 1234",
        "12.75 | 12.75",
        "1,234,567.89 | 1234567.89"
    })
    void parsesUsFormattedNumbers(String input, double expected) {
        var parsed = Utils.parseUsFormattedNumber(input);

        Assertions.assertTrue(parsed.isPresent());
        Assertions.assertEquals(expected, parsed.orElseThrow().doubleValue(), 0.000001d);
    }

    @Test
    void parsesExactUsFormattedIntsAndRejectsFractionsOrOverflow() {
        Assertions.assertEquals(1_234_567, Utils.parseUsFormattedInt("1,234,567").orElseThrow());
        Assertions.assertEquals(-42, Utils.parseUsFormattedInt("-42").orElseThrow());
        Assertions.assertTrue(Utils.parseUsFormattedInt("1,234.5").isEmpty());
        Assertions.assertTrue(Utils.parseUsFormattedInt("2,147,483,648").isEmpty());
        Assertions.assertTrue(Utils.parseUsFormattedInt("-2,147,483,649").isEmpty());
        Assertions.assertTrue(Utils.parseUsFormattedInt("1E-2147483648").isEmpty());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "1.2345k | 1234",
        "-1,234.9 | -1234"
    })
    void truncatesCompactNumberFractionsTowardZero(String input, long expected) {
        Assertions.assertEquals(expected, Utils.parseCompactNumber(input).orElseThrow());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "12Q", "9,223,372,036,854,775,808", "1.1E-2147483647k"})
    void rejectsInvalidOrOverflowingCompactNumbers(String input) {
        Assertions.assertTrue(Utils.parseCompactNumber(input).isEmpty());
    }

    @Test
    void retainsDecimalPrecisionForExactPriceMatching() {
        Assertions.assertEquals(new BigDecimal("9007199254740992.1"),
            Utils.parseUsFormattedNumber("9,007,199,254,740,992.1").orElseThrow());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "abc", "", "12.3 coins", "12.3k", "1,23.4", "1,234,", "NaN", "1E3", "1E-2147483648", "12."
    })
    void rejectsInvalidNumbers(String input) {
        Assertions.assertTrue(Utils.parseUsFormattedNumber(input).isEmpty());
    }

    @Test
    void cleanDisplayNameFastPathReturnsSameInstance() {
        var clean = "Enchanted Diamond Block";
        Assertions.assertSame(clean, Utils.cleanDisplayName(clean));
    }

    @Test
    void cleanDisplayNameSlowPathStripsFormattingAndCollapsesWhitespace() {
        Assertions.assertAll(
            () -> Assertions.assertEquals("", Utils.cleanDisplayName(null)),
            () -> Assertions.assertEquals("", Utils.cleanDisplayName("   \t\n  ")),
            () -> Assertions.assertEquals("Enchanted Diamond",
                Utils.cleanDisplayName("  \u00a7a\u00a7lEnchanted   \t\nDiamond  ")),
            () -> Assertions.assertEquals("\u00a7zInvalid Code",
                Utils.cleanDisplayName("\u00a7zInvalid  Code")),
            () -> Assertions.assertEquals("Trailing \u00a7",
                Utils.cleanDisplayName("Trailing \u00a7")),
            () -> Assertions.assertEquals("Unicode Space",
                Utils.cleanDisplayName("Unicode\u2003Space")));
    }

    @Test
    void stripScoreboardFormattingCodesHandlesDoubleSectionAndLineBreaks() {
        Assertions.assertAll(
            () -> Assertions.assertEquals("aX", Utils.stripScoreboardFormattingCodes("\u00a7\u00a7aX")),
            () -> Assertions.assertEquals("Line\u00a7\nNext",
                Utils.stripScoreboardFormattingCodes("Line\u00a7\nNext")),
            () -> Assertions.assertEquals("Trail\u00a7",
                Utils.stripScoreboardFormattingCodes("  Trail\u00a7")));
    }

    @Test
    void interleavingParseAndFormatCallsDoesNotLeakThreadLocalFormatterState() {
        Assertions.assertEquals(new BigDecimal("1234.56"),
            Utils.parseUsFormattedNumber("1,234.56").orElseThrow());
        Assertions.assertEquals("1.24", Utils.formatDecimal(1.235, 2, true));
        Assertions.assertEquals("1.5k", Utils.formatCompact(1500.0));
        Assertions.assertEquals(new BigDecimal("12345"),
            Utils.parseUsFormattedNumber("12,345").orElseThrow());
        Assertions.assertEquals("1234.56", Utils.formatDecimal(1234.56, 2, false));
        Assertions.assertEquals("1,234.56", Utils.formatDecimal(1234.56, 2, true));
    }
}
