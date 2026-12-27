package com.github.lutzluca.btrbz.data.neu;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/** Shared canonical NEU item ID candidate generation and Bazaar enchantment ID parsing. */
public final class NeuIdCandidates {

    private static final int MAX_ROMAN_LEVEL = 3999;
    private static final String ENCHANTMENT_PREFIX = "ENCHANTMENT_";

    private NeuIdCandidates() {}

    public record ParsedEnchantmentId(String rawName, int level) {}

    /**
     * Parses a Bazaar enchantment product ID such as {@code ENCHANTMENT_LOOTING_5} into its base
     * enchantment name and non-negative numeric level.
     */
    public static Optional<ParsedEnchantmentId> parseEnchantmentProductId(@Nullable String productId) {
        if (productId == null || !productId.startsWith(ENCHANTMENT_PREFIX)) {
            return Optional.empty();
        }

        var withoutPrefix = productId.substring(ENCHANTMENT_PREFIX.length());
        var delimiter = withoutPrefix.lastIndexOf('_');
        if (delimiter <= 0 || delimiter == withoutPrefix.length() - 1) {
            return Optional.empty();
        }

        var levelText = withoutPrefix.substring(delimiter + 1);
        for (int i = 0; i < levelText.length(); i++) {
            char ch = levelText.charAt(i);
            if (ch < '0' || ch > '9') {
                return Optional.empty();
            }
        }

        int level;
        try {
            level = Integer.parseInt(levelText);
        } catch (NumberFormatException _) {
            return Optional.empty();
        }

        if (level < 0 || level > MAX_ROMAN_LEVEL) {
            return Optional.empty();
        }

        return Optional.of(new ParsedEnchantmentId(withoutPrefix.substring(0, delimiter), level));
    }

    /** Converts a Bazaar enchantment product ID ({@code ENCHANTMENT_LOOTING_5}) to NEU ID ({@code LOOTING;5}). */
    public static Optional<String> neuEnchantmentId(@Nullable String productId) {
        return parseEnchantmentProductId(productId)
            .map(parsed -> parsed.rawName() + ";" + parsed.level());
    }

    /** Converts a Hypixel colon-metadata ID such as {@code INK_SACK:3} to NEU's {@code INK_SACK-3}. */
    public static Optional<String> colonToHyphenMetadataId(@Nullable String rawId) {
        if (rawId == null || rawId.isBlank()) {
            return Optional.empty();
        }
        int colon = rawId.lastIndexOf(':');
        if (colon <= 0 || colon == rawId.length() - 1) {
            return Optional.empty();
        }
        for (int i = colon + 1; i < rawId.length(); i++) {
            char ch = rawId.charAt(i);
            if (ch < '0' || ch > '9') {
                return Optional.empty();
            }
        }
        return Optional.of(rawId.substring(0, colon) + '-' + rawId.substring(colon + 1));
    }

    /**
     * Generates prioritized canonical NEU item ID candidates for a raw Hypixel, Bazaar, or NEU ID:
     * exact match first, then {@code bazaarstocks.json} alias, numeric colon-to-hyphen metadata
     * conversion, and explicit {@code ENCHANTMENT_<NAME>_<LVL>} conversion.
     */
    public static List<String> candidatesForId(
        @Nullable String rawId,
        Map<String, String> stockToNeuId
    ) {
        if (rawId == null || rawId.isBlank()) {
            return List.of();
        }

        String trimmed = rawId.trim();
        String upper = trimmed.toUpperCase(Locale.ROOT);
        var candidates = new LinkedHashSet<String>();
        candidates.add(trimmed);
        candidates.add(upper);

        String stockAlias = stockToNeuId.get(trimmed);
        if (stockAlias == null) {
            stockAlias = stockToNeuId.get(upper);
        }
        if (stockAlias != null && !stockAlias.isBlank()) {
            candidates.add(stockAlias.trim());
        }

        colonToHyphenMetadataId(trimmed).ifPresent(candidates::add);
        colonToHyphenMetadataId(upper).ifPresent(candidates::add);
        neuEnchantmentId(upper).ifPresent(candidates::add);

        return List.copyOf(new ArrayList<>(candidates));
    }
}
