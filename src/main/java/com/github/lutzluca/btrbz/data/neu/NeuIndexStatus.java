package com.github.lutzluca.btrbz.data.neu;

import java.time.Instant;
import java.util.Optional;

/** Immutable status snapshot of {@link NeuIndexService}. */
public record NeuIndexStatus(
    LoadSource activeLoadSource,
    Optional<String> neuCommit,
    Optional<Instant> generatedAt,
    Optional<Instant> lastCheckedAt,
    int craftingRecipeCount,
    int forgeRecipeCount,
    int npcShopOfferCount,
    NeuIndex.ParseSummary parseSummary,
    boolean refreshInFlight,
    Optional<String> lastFailure,
    Optional<String> lastPersistFailure
) {

    public enum LoadSource {
        LocalCache,
        RemoteRefresh,
        Unavailable
    }

    static NeuIndexStatus from(
        LoadSource source,
        NeuIndex index,
        boolean refreshInFlight,
        Optional<String> lastFailure,
        Optional<String> lastPersistFailure
    ) {
        return new NeuIndexStatus(
            source,
            index.neuCommit(),
            index.isEmpty() ? Optional.empty() : Optional.of(index.generatedAt()),
            index.isEmpty() ? Optional.empty() : Optional.of(index.lastCheckedAt()),
            index.craftingRecipes().size(),
            index.forgeRecipes().size(),
            index.npcShopOffers().size(),
            index.parseSummary(),
            refreshInFlight,
            lastFailure,
            lastPersistFailure);
    }
}
