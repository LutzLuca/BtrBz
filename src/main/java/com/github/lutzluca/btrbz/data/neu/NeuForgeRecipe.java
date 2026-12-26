package com.github.lutzluca.btrbz.data.neu;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import org.jspecify.annotations.Nullable;

/** Immutable Dwarven Forge job recipe with inputs, output count, base duration, and requirement. */
public record NeuForgeRecipe(
    String outputItemId,
    int outputCount,
    List<NeuCost> inputs,
    int baseDurationSeconds,
    @Nullable String requirement
) {

    public NeuForgeRecipe {
        if (outputItemId == null || outputItemId.isBlank()) {
            throw new IllegalArgumentException("outputItemId must not be blank");
        }
        if (outputCount <= 0) {
            throw new IllegalArgumentException("outputCount must be positive: " + outputCount);
        }
        if (inputs == null || inputs.isEmpty()) {
            throw new IllegalArgumentException("Forge recipe must have at least one input");
        }
        if (baseDurationSeconds < 0) {
            throw new IllegalArgumentException("baseDurationSeconds must not be negative: " + baseDurationSeconds);
        }
        outputItemId = outputItemId.strip();
        inputs = List.copyOf(inputs);
        requirement = normalizeBlank(requirement);
    }

    public List<NeuCost> itemInputs() {
        return this.inputs.stream().filter(NeuCost::isItem).toList();
    }

    public double coinCost() {
        double total = 0.0;
        for (var cost : this.inputs) {
            if (cost.isCoins()) {
                total += cost.amount();
            }
        }
        return total;
    }

    public Optional<String> requirementOptional() {
        return Optional.ofNullable(this.requirement);
    }

    /**
     * Extracts a recognized Heart of the Mountain level from {@link #requirement()}, including
     * compound requirements such as {@code "Requires: Mithril X & HotM 5"}.
     */
    public OptionalInt hotmLevel() {
        return parseHotmLevel(this.requirement);
    }

    static OptionalInt parseHotmLevel(@Nullable String text) {
        if (text == null || text.isBlank()) {
            return OptionalInt.empty();
        }
        String lower = text.toLowerCase(Locale.ROOT);
        int len = lower.length();
        int searchFrom = 0;
        while (searchFrom < len) {
            int match = lower.indexOf("hotm", searchFrom);
            if (match < 0) {
                return OptionalInt.empty();
            }
            boolean startBoundary = match == 0 || !Character.isLetterOrDigit(lower.charAt(match - 1));
            int afterToken = match + 4;
            if (startBoundary && afterToken < len && Character.isWhitespace(lower.charAt(afterToken))) {
                int idx = afterToken;
                while (idx < len && Character.isWhitespace(lower.charAt(idx))) {
                    idx++;
                }
                int digitsStart = idx;
                while (idx < len && lower.charAt(idx) >= '0' && lower.charAt(idx) <= '9') {
                    idx++;
                }
                boolean endBoundary = idx == len || !Character.isLetterOrDigit(lower.charAt(idx));
                if (idx > digitsStart && endBoundary) {
                    try {
                        int level = Integer.parseInt(lower.substring(digitsStart, idx));
                        if (level > 0) {
                            return OptionalInt.of(level);
                        }
                    } catch (NumberFormatException _) {
                        // Continue scanning.
                    }
                }
            }
            searchFrom = afterToken;
        }
        return OptionalInt.empty();
    }

    private static @Nullable String normalizeBlank(@Nullable String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.strip();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
