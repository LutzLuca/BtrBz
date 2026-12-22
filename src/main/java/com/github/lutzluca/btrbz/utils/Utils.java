package com.github.lutzluca.btrbz.utils;

import java.text.NumberFormat;
import java.text.DecimalFormat;
import java.text.ParsePosition;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.function.Predicate;
import org.apache.commons.lang3.tuple.Pair;

public final class Utils {

    private static final ThreadLocal<DecimalFormat> US_DECIMAL_FORMAT = ThreadLocal.withInitial(() -> {
        var format = (DecimalFormat) NumberFormat.getNumberInstance(Locale.US);
        format.setParseBigDecimal(true);
        return format;
    });

    private Utils() {}

    private static boolean isLegacyFormattingChar(char ch) {
        return (ch >= '0' && ch <= '9')
            || (ch >= 'a' && ch <= 'f')
            || (ch >= 'A' && ch <= 'F')
            || (ch >= 'k' && ch <= 'o')
            || (ch >= 'K' && ch <= 'O')
            || ch == 'r'
            || ch == 'R';
    }

    public static String stripFormattingCodes(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        int first = text.indexOf('\u00a7');
        if (first < 0) {
            return text;
        }
        int len = text.length();
        var sb = new StringBuilder(len);
        sb.append(text, 0, first);
        for (int i = first; i < len; i++) {
            char ch = text.charAt(i);
            if (ch == '\u00a7' && i + 1 < len && isLegacyFormattingChar(text.charAt(i + 1))) {
                i++;
                continue;
            }
            sb.append(ch);
        }
        return sb.toString();
    }

    public static String stripScoreboardFormattingCodes(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        int first = text.indexOf('\u00a7');
        if (first < 0) {
            return text.trim();
        }
        int len = text.length();
        var sb = new StringBuilder(len);
        sb.append(text, 0, first);
        for (int i = first; i < len; i++) {
            char ch = text.charAt(i);
            if (ch == '\u00a7' && i + 1 < len && text.charAt(i + 1) != '\n' && text.charAt(i + 1) != '\r') {
                i++;
                continue;
            }
            sb.append(ch);
        }
        return sb.toString().trim();
    }

    public static String cleanDisplayName(String displayName) {
        if (displayName == null || displayName.isEmpty()) {
            return "";
        }
        int len = displayName.length();
        // Fast path: check if already clean (no section sign, no leading/trailing/repeated/non-space whitespace).
        boolean needsRewrite = false;
        boolean prevSpace = true;
        for (int i = 0; i < len; i++) {
            char ch = displayName.charAt(i);
            if (ch == '\u00a7') {
                needsRewrite = true;
                break;
            }
            if (ch == ' ') {
                if (prevSpace) {
                    needsRewrite = true;
                    break;
                }
                prevSpace = true;
            } else if (Character.isWhitespace(ch)) {
                needsRewrite = true;
                break;
            } else {
                prevSpace = false;
            }
        }
        if (!needsRewrite && !prevSpace) {
            return displayName;
        }

        var sb = new StringBuilder(len);
        boolean inWhitespace = true;
        for (int i = 0; i < len; i++) {
            char ch = displayName.charAt(i);
            if (ch == '\u00a7' && i + 1 < len && isLegacyFormattingChar(displayName.charAt(i + 1))) {
                i++;
                continue;
            }
            if (Character.isWhitespace(ch)) {
                if (!inWhitespace) {
                    sb.append(' ');
                    inWhitespace = true;
                }
            } else {
                sb.append(ch);
                inWhitespace = false;
            }
        }
        int end = sb.length();
        if (end > 0 && sb.charAt(end - 1) == ' ') {
            sb.setLength(end - 1);
        }
        return sb.toString();
    }

    public static String normalizeDisplayName(String displayName) {
        return cleanDisplayName(displayName).toLowerCase(Locale.US);
    }

    public static String formatDecimal(double value, int places, boolean groupings) {
        if (places < 0) {
            throw new IllegalArgumentException("Decimal places must be non-negative");
        }
        DecimalFormat formatter = US_DECIMAL_FORMAT.get();
        formatter.setRoundingMode(RoundingMode.HALF_EVEN);
        formatter.setMinimumFractionDigits(places);
        formatter.setMaximumFractionDigits(places);
        formatter.setGroupingUsed(groupings);

        return formatter.format(value);
    }

    /** Parses a complete US decimal, retaining precision and rejecting malformed thousands groups. */
    public static Optional<BigDecimal> parseUsFormattedNumber(String text) {
        if (text == null) {
            return Optional.empty();
        }
        String token = text.trim();
        if (token.isEmpty()
            || token.indexOf('E') >= 0
            || !Character.isDigit(token.charAt(token.length() - 1))) {
            return Optional.empty();
        }
        var format = US_DECIMAL_FORMAT.get();
        format.setGroupingUsed(true);
        format.setMinimumFractionDigits(0);
        format.setMaximumFractionDigits(Integer.MAX_VALUE);
        format.setRoundingMode(RoundingMode.HALF_EVEN);
        var position = new ParsePosition(0);
        var number = format.parse(token, position);

        if (!(number instanceof BigDecimal value) || position.getIndex() != token.length()) {
            return Optional.empty();
        }

        int decimal = token.indexOf('.');
        String whole = decimal < 0 ? token : token.substring(0, decimal);
        if (whole.indexOf(',') >= 0) {
            format.setMaximumFractionDigits(0);
            format.setRoundingMode(RoundingMode.DOWN);
            if (!format.format(value).equals(whole)) {
                return Optional.empty();
            }
        }

        return Optional.of(value);
    }

    /** Parses a complete US-formatted exact integer, rejecting fractions and int overflow. */
    public static OptionalInt parseUsFormattedInt(String text) {
        var parsed = parseUsFormattedNumber(text);
        if (parsed.isEmpty()) {
            return OptionalInt.empty();
        }
        try {
            return OptionalInt.of(parsed.get().intValueExact());
        } catch (ArithmeticException _) {
            return OptionalInt.empty();
        }
    }

    /**
     * Parses a US number with an optional k, M or B suffix into a long. Compact inputs may already
     * be rounded. Any fractional part after expansion is truncated toward zero, losing precision.
     * Values outside the long range are rejected.
     */
    public static OptionalLong parseCompactNumber(String text) {
        if (text == null) {
            return OptionalLong.empty();
        }
        var token = text.trim();
        if (token.isEmpty()) {
            return OptionalLong.empty();
        }

        int exponent = switch (token.charAt(token.length() - 1)) {
            case 'k' -> 3;
            case 'M' -> 6;
            case 'B' -> 9;
            default -> 0;
        };
        var number = exponent == 0 ? token : token.substring(0, token.length() - 1);
        var parsed = parseUsFormattedNumber(number);
        if (parsed.isEmpty()) {
            return OptionalLong.empty();
        }
        try {
            return OptionalLong
                .of(parsed.get().movePointRight(exponent).setScale(0, RoundingMode.DOWN).longValueExact());
        } catch (ArithmeticException _) {
            return OptionalLong.empty();
        }
    }

    public static <T> List<T> removeIfAndReturn(Collection<T> coll, Predicate<? super T> pred) {
        List<T> removed = new ArrayList<>();
        var it = coll.iterator();
        while (it.hasNext()) {
            var val = it.next();
            if (pred.test(val)) {
                removed.add(val);
                it.remove();
            }
        }
        return removed;
    }

    public static <T> Optional<T> getFirst(List<T> list) {
        return list.isEmpty() ? Optional.empty() : Optional.ofNullable(list.getFirst());
    }

    @SuppressWarnings("OptionalUsedAsFieldOrParameterType")
    public static <T, U> Optional<Pair<T, U>> zipOptionals(Optional<T> first, Optional<U> second) {
        if (first.isEmpty() || second.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(Pair.of(first.get(), second.get()));
    }

    public static String formatCompact(double value, int places) {
        if (places < 0) {
            throw new IllegalArgumentException("places must be >= 0");
        }

        var compact = compactValue(value, places);
        return formatDecimal(compact.value(), places, false) + compact.suffix();
    }

    public static String formatCompact(double value) {
        int places = Math.abs(value) >= 1_000_000_000 ? 2 : 1;
        var compact = compactValue(value, places);
        var formatter = US_DECIMAL_FORMAT.get();
        formatter.setRoundingMode(RoundingMode.HALF_EVEN);
        formatter.setMinimumFractionDigits(0);
        formatter.setMaximumFractionDigits(places);
        formatter.setGroupingUsed(false);
        return formatter.format(compact.value()) + compact.suffix();
    }

    private static CompactValue compactValue(double value, int places) {
        double absolute = Math.abs(value);
        double rollover = 1_000d - 0.5d * Math.pow(10d, -places);

        if (absolute >= 1_000_000d * rollover) {
            return new CompactValue(value / 1_000_000_000d, "B");
        }
        if (absolute >= 1_000d * rollover) {
            return new CompactValue(value / 1_000_000d, "M");
        }
        if (absolute >= rollover) {
            return new CompactValue(value / 1_000d, "k");
        }
        return new CompactValue(value, "");
    }

    private record CompactValue(double value, String suffix) {}
}
