package com.github.lutzluca.btrbz.data.npc;

import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.Nullable;

/** Metadata for one Hypixel SkyBlock item sourced from /v2/resources/skyblock/items. */
public record NpcItemMetadata(
    String id,
    String name,
    @Nullable Double npcSellPrice,
    @Nullable String category,
    @Nullable String tier,
    @Nullable String soulbound,
    @Nullable String museumCategory,
    Set<String> museumArmorSets
) {
    public NpcItemMetadata {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Item id must not be blank");
        }
        id = id.trim();
        name = name == null || name.isBlank() ? id : name.trim();
        if (npcSellPrice != null && (!Double.isFinite(npcSellPrice) || npcSellPrice <= 0.0)) {
            npcSellPrice = null;
        }
        category = normalizeBlank(category);
        tier = normalizeBlank(tier);
        soulbound = normalizeBlank(soulbound);
        museumCategory = normalizeBlank(museumCategory);
        museumArmorSets = museumArmorSets == null ? Set.of() : Set.copyOf(museumArmorSets);
    }

    public boolean hasNpcSellPrice() {
        return this.npcSellPrice != null;
    }

    public Optional<Double> npcSellPriceOptional() {
        return Optional.ofNullable(this.npcSellPrice);
    }

    private static @Nullable String normalizeBlank(@Nullable String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
