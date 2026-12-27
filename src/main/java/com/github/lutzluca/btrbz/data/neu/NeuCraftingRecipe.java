package com.github.lutzluca.btrbz.data.neu;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/**
 * Immutable crafting recipe preserving the 3x3 {@link #gridSlots()} layout while exposing
 * aggregated {@link #ingredients()} for material and cost planning.
 */
public record NeuCraftingRecipe(
    String outputItemId,
    int outputCount,
    List<Slot> gridSlots,
    @Nullable String requirement,
    @Nullable String slayerRequirement,
    @Nullable String reputationRequirement,
    @Nullable Boolean supercraftable
) {

    public record Ingredient(String itemId, int count) {

        public Ingredient {
            if (itemId == null || itemId.isBlank()) {
                throw new IllegalArgumentException("Ingredient itemId must not be blank");
            }
            if (count <= 0) {
                throw new IllegalArgumentException("Ingredient count must be positive: " + count);
            }
            itemId = itemId.strip();
        }
    }

    public record Slot(int slotIndex, Ingredient ingredient) {

        public Slot {
            if (slotIndex < 0 || slotIndex >= 9) {
                throw new IllegalArgumentException("Crafting grid slotIndex must be in [0, 8]: " + slotIndex);
            }
            Objects.requireNonNull(ingredient, "ingredient");
        }
    }

    public record DeduplicationKey(String outputItemId, int outputCount, List<Slot> gridSlots) {}

    public NeuCraftingRecipe {
        if (outputItemId == null || outputItemId.isBlank()) {
            throw new IllegalArgumentException("outputItemId must not be blank");
        }
        if (outputCount <= 0) {
            throw new IllegalArgumentException("outputCount must be positive: " + outputCount);
        }
        if (gridSlots == null || gridSlots.isEmpty()) {
            throw new IllegalArgumentException("Crafting recipe must contain at least one ingredient slot");
        }

        outputItemId = outputItemId.strip();
        var sorted = new ArrayList<>(gridSlots);
        sorted.sort(Comparator.comparingInt(Slot::slotIndex));
        int seenMask = 0;
        var totalsByItem = new LinkedHashMap<String, Integer>();
        for (var slot : sorted) {
            Objects.requireNonNull(slot, "slot");
            int bit = 1 << slot.slotIndex();
            if ((seenMask & bit) != 0) {
                throw new IllegalArgumentException("Duplicate crafting slot index: " + slot.slotIndex());
            }
            seenMask |= bit;
            var ingredient = slot.ingredient();
            totalsByItem.merge(ingredient.itemId(), ingredient.count(), Math::addExact);
        }
        gridSlots = List.copyOf(sorted);
        requirement = normalizeBlank(requirement);
        slayerRequirement = normalizeBlank(slayerRequirement);
        reputationRequirement = normalizeBlank(reputationRequirement);
    }

    /** Returns deterministic aggregated ingredient totals per recipe batch in grid order. */
    public List<Ingredient> ingredients() {
        var totals = new LinkedHashMap<String, Integer>();
        for (var slot : this.gridSlots) {
            var ingredient = slot.ingredient();
            totals.merge(ingredient.itemId(), ingredient.count(), Math::addExact);
        }
        var result = new ArrayList<Ingredient>(totals.size());
        for (var entry : totals.entrySet()) {
            result.add(new Ingredient(entry.getKey(), entry.getValue()));
        }
        return List.copyOf(result);
    }

    public DeduplicationKey deduplicationKey() {
        return new DeduplicationKey(this.outputItemId, this.outputCount, this.gridSlots);
    }

    public Optional<String> requirementOptional() {
        return Optional.ofNullable(this.requirement);
    }

    public Optional<String> slayerRequirementOptional() {
        return Optional.ofNullable(this.slayerRequirement);
    }

    public Optional<String> reputationRequirementOptional() {
        return Optional.ofNullable(this.reputationRequirement);
    }

    public Optional<Boolean> supercraftableOptional() {
        return Optional.ofNullable(this.supercraftable);
    }

    private static @Nullable String normalizeBlank(@Nullable String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.strip();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
