package com.github.lutzluca.btrbz.data.neu;

import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import org.jspecify.annotations.Nullable;

/** Immutable NPC merchant buy offer with merchant metadata, pack size, and cost breakdown. */
public record NeuNpcShopOffer(
    String merchantId,
    String merchantName,
    @Nullable String island,
    @Nullable Coordinates coordinates,
    String resultItemId,
    int packSize,
    List<NeuCost> costs
) {

    public record Coordinates(int x, int y, int z) {}

    public NeuNpcShopOffer {
        if (merchantId == null || merchantId.isBlank()) {
            throw new IllegalArgumentException("merchantId must not be blank");
        }
        if (merchantName == null || merchantName.isBlank()) {
            throw new IllegalArgumentException("merchantName must not be blank");
        }
        if (resultItemId == null || resultItemId.isBlank()) {
            throw new IllegalArgumentException("resultItemId must not be blank");
        }
        if (packSize <= 0) {
            throw new IllegalArgumentException("packSize must be positive: " + packSize);
        }
        if (costs == null || costs.isEmpty()) {
            throw new IllegalArgumentException("NPC shop offer must have at least one cost");
        }
        merchantId = merchantId.trim();
        merchantName = merchantName.trim();
        island = normalizeBlank(island);
        resultItemId = resultItemId.trim();
        costs = List.copyOf(costs);
    }

    public Optional<String> islandOptional() {
        return Optional.ofNullable(this.island);
    }

    public Optional<Coordinates> coordinatesOptional() {
        return Optional.ofNullable(this.coordinates);
    }

    public double coinCost() {
        double total = 0.0;
        for (var cost : this.costs) {
            if (cost.isCoins()) {
                total += cost.amount();
            }
        }
        return total;
    }

    public boolean isCoinsOnly() {
        for (var cost : this.costs) {
            if (!cost.isCoins()) {
                return false;
            }
        }
        return true;
    }

    public OptionalDouble unitCoinCost() {
        if (!this.isCoinsOnly()) {
            return OptionalDouble.empty();
        }
        return OptionalDouble.of(this.coinCost() / this.packSize);
    }

    private static @Nullable String normalizeBlank(@Nullable String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
