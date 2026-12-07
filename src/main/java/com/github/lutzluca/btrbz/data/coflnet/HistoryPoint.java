package com.github.lutzluca.btrbz.data.coflnet;

import java.time.Instant;
import org.jetbrains.annotations.Nullable;

/**
 * One historical market sample translated into player order-side terminology.
 *
 * <p>Buy-order fields map from Coflnet's {@code sell*} fields (highest buy orders / instant-sell side).
 * Sell-offer fields map from Coflnet's {@code buy*} fields (lowest sell offers / instant-buy side).
 */
public record HistoryPoint(
    Instant timestamp,
    @Nullable Double buyOrderPrice,
    @Nullable Double sellOfferPrice,
    @Nullable Double minBuyOrderPrice,
    @Nullable Double maxBuyOrderPrice,
    @Nullable Double minSellOfferPrice,
    @Nullable Double maxSellOfferPrice,
    @Nullable Long buyOrderVolume,
    @Nullable Long sellOfferVolume,
    @Nullable Long buyOrderMovingWeek,
    @Nullable Long sellOfferMovingWeek
) {}
