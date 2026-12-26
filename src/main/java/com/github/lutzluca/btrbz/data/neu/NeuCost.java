package com.github.lutzluca.btrbz.data.neu;

import java.util.Locale;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.Set;

/** Immutable cost component shared by Forge inputs and NPC shop offers. */
public record NeuCost(String id, double amount, CostKind kind) {

    public static final String COINS_ID = "SKYBLOCK_COIN";
    private static final String ESSENCE_PREFIX = "ESSENCE_";
    private static final String POWDER_PREFIX = "SKYBLOCK_POWDER_";

    private static final Set<String> KNOWN_SKYBLOCK_CURRENCIES = Set.of(
        "SKYBLOCK_BINGO_POINT",
        "SKYBLOCK_BIT",
        "SKYBLOCK_BRONZE_MEDAL",
        "SKYBLOCK_CARNIVAL_POINT",
        "SKYBLOCK_COPPER",
        "SKYBLOCK_DESERT_WHISPERS",
        "SKYBLOCK_ENIGMA_SOUL",
        "SKYBLOCK_FOREST_WHISPERS",
        "SKYBLOCK_FOSSIL_DUST",
        "SKYBLOCK_GEM",
        "SKYBLOCK_GOLD_MEDAL",
        "SKYBLOCK_KERNEL",
        "SKYBLOCK_MOTE",
        "SKYBLOCK_NORTH_STAR",
        "SKYBLOCK_PELT",
        "SKYBLOCK_PEST",
        "SKYBLOCK_SILVER_MEDAL");

    public enum CostKind {
        Coins,
        Currency,
        Essence,
        Item
    }

    public NeuCost {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Cost id must not be blank");
        }
        Objects.requireNonNull(kind, "kind");
        id = id.strip();
        CostKind expectedKind = classify(id);
        if (kind != expectedKind) {
            throw new IllegalArgumentException(
                "Cost kind mismatch for " + id + ": expected " + expectedKind + ", got " + kind);
        }
        if (!Double.isFinite(amount)) {
            throw new IllegalArgumentException("Cost amount must be finite: " + amount);
        }
        if (kind == CostKind.Coins) {
            if (amount < 0.0) {
                throw new IllegalArgumentException("Coin cost amount must not be negative: " + amount);
            }
        } else {
            if (amount <= 0.0) {
                throw new IllegalArgumentException("Cost amount must be positive for " + id + ": " + amount);
            }
            if (kind == CostKind.Item && (Math.rint(amount) != amount || amount > Integer.MAX_VALUE)) {
                throw new IllegalArgumentException(
                    "Item cost amount must be a positive integer for " + id + ": " + amount);
            }
        }
    }

    public static NeuCost of(String id, double amount) {
        return new NeuCost(id, amount, classify(id));
    }

    public static CostKind classify(String rawId) {
        if (rawId == null || rawId.isBlank()) {
            return CostKind.Item;
        }
        String upper = rawId.trim().toUpperCase(Locale.ROOT);
        if (COINS_ID.equals(upper)) {
            return CostKind.Coins;
        }
        if (upper.startsWith(ESSENCE_PREFIX)) {
            return CostKind.Essence;
        }
        if (upper.startsWith(POWDER_PREFIX) || KNOWN_SKYBLOCK_CURRENCIES.contains(upper)) {
            return CostKind.Currency;
        }
        return CostKind.Item;
    }

    public boolean isCoins() {
        return this.kind == CostKind.Coins;
    }

    public boolean isItem() {
        return this.kind == CostKind.Item;
    }

    public OptionalInt exactIntAmount() {
        if (this.amount >= 0.0 && this.amount <= Integer.MAX_VALUE && Math.rint(this.amount) == this.amount) {
            return OptionalInt.of((int) this.amount);
        }
        return OptionalInt.empty();
    }
}
