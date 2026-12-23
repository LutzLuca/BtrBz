package com.github.lutzluca.btrbz.data.conversions;

import com.github.lutzluca.btrbz.data.conversions.BazaarCatalogClient.BazaarMarketCatalog;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;

@Slf4j
final class RemoteNeuConversionIndexBuilder {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final int LOG_SAMPLE_LIMIT = Integer.getInteger("btrbz.conversions.logSampleLimit", 0);
    static final int BASELINE_ITEM_DATA_VERSION = 4903;
    static final int BUILDER_VERSION = 6;
    private static final HttpClient HTTP_CLIENT = HttpClient
        .newBuilder()
        .connectTimeout(CONNECT_TIMEOUT)
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build();

    private RemoteNeuConversionIndexBuilder() {}

    record BuildResult(ConversionIndex index, boolean changed) {}

    static BuildResult build(ConversionIndex current) throws ConversionRefreshException {
        return build(current, BASELINE_ITEM_DATA_VERSION, false);
    }

    static BuildResult build(ConversionIndex current, boolean allowPartial) throws ConversionRefreshException {
        return build(current, BASELINE_ITEM_DATA_VERSION, allowPartial);
    }

    static BuildResult build(ConversionIndex current, int maxDataVersion) throws ConversionRefreshException {
        return build(current, maxDataVersion, false);
    }

    static BuildResult build(
        ConversionIndex current,
        int maxDataVersion,
        boolean allowPartial
    ) throws ConversionRefreshException {
        log.debug(
            "Checking remote Bazaar/NEU conversion sources (builderVersion={}, maxDataVersion={})",
            BUILDER_VERSION,
            maxDataVersion);
        var catalog = BazaarCatalogClient.fetchBazaarCatalog(HTTP_CLIENT);
        var productIds = catalog.activeProductIds();
        log.debug(
            "Fetched {} active product ids from the Hypixel Bazaar API (skipped {} inactive)",
            productIds.size(),
            catalog.skippedInactiveCount());
        var neuCommit = NeuRepositoryArchive.fetchHeadCommit(HTTP_CLIENT);
        log.debug("Resolved NEU repository head commit {}", neuCommit);
        var canReuseEntries = ConversionIndexReconciler.shouldReuseNeuEntries(
            current, neuCommit, productIds, catalog.liveOrderProductIds(), BUILDER_VERSION);
        if (canReuseEntries) {
            return reuseExistingIndex(current, neuCommit, catalog);
        }

        log.info(
            "Rebuilding Bazaar conversion index (products={}, reuseEntries=false, neuCommit={}, maxDataVersion={})",
            productIds.size(),
            neuCommit,
            maxDataVersion);

        var products = NeuRepositoryArchive.fetchEntries(
            HTTP_CLIENT, neuCommit, productIds, maxDataVersion, LOG_SAMPLE_LIMIT);

        var prunedDuplicates = ConversionIndexReconciler.pruneStaleDuplicateNames(
            products, catalog.liveOrderProductIds());
        var expectedProductIds = prunedDuplicates.isEmpty()
            ? productIds
            : ConversionIndexReconciler.subtract(productIds, prunedDuplicates);
        if (!prunedDuplicates.isEmpty()) {
            log.info(
                "Pruned {} stale duplicate Bazaar conversion entries shadowed by live products: {}",
                prunedDuplicates.size(),
                prunedDuplicates);
        }

        var missingProductIds = ConversionIndexReconciler.validateCompleteIndex(
            expectedProductIds, products, allowPartial, LOG_SAMPLE_LIMIT);
        var carriedForwardCount = ConversionIndexReconciler.carryForwardMissingEntries(
            current, products, missingProductIds);
        if (carriedForwardCount > 0) {
            log.warn(
                "Carried forward {} stale conversion entries from the active index; they remain marked as missing",
                carriedForwardCount);
        }

        var index = new ConversionIndex(
            ConversionIndex.SCHEMA_VERSION,
            BUILDER_VERSION,
            Instant.now().toString(),
            neuCommit,
            products,
            missingProductIds,
            prunedDuplicates);
        logBuiltSummary(index, neuCommit);
        return new BuildResult(index, true);
    }

    private static BuildResult reuseExistingIndex(
        ConversionIndex current,
        String neuCommit,
        BazaarMarketCatalog catalog
    ) {
        var productIds = catalog.activeProductIds();
        var reusedProducts = ConversionIndexReconciler.reusableEntries(current, productIds);
        var prunedReused = ConversionIndexReconciler.pruneStaleDuplicateNames(
            reusedProducts, catalog.liveOrderProductIds());
        var nextPruned = ConversionIndexReconciler.combineRetainedPruned(
            current.prunedProductIds(), productIds, prunedReused);
        if (reusedProducts.keySet().equals(current.products().keySet())
            && nextPruned.equals(current.prunedProductIds())) {
            long overlays = current.products().values().stream().filter(entry -> entry.itemStack() != null).count();
            long legacy = current.products().values().stream()
                .filter(entry -> entry.legacyItemStack() != null)
                .count();
            log.debug(
                "NEU commit and Bazaar product list unchanged; keeping current conversion index "
                    + "with {} products (overlays={}, legacy={})",
                current.size(),
                overlays,
                legacy);
            return new BuildResult(current, false);
        }

        if (!prunedReused.isEmpty()) {
            log.info(
                "Pruned {} stale duplicate Bazaar conversion entries from reused index: {}",
                prunedReused.size(),
                prunedReused);
        }
        var index = new ConversionIndex(
            ConversionIndex.SCHEMA_VERSION,
            BUILDER_VERSION,
            Instant.now().toString(),
            neuCommit,
            reusedProducts,
            Set.of(),
            nextPruned);
        return new BuildResult(index, true);
    }

    private static void logBuiltSummary(ConversionIndex index, String neuCommit) {
        var counts = index.sourceCounts();
        long overlays = index.products().values().stream().filter(entry -> entry.itemStack() != null).count();
        long legacy = index.products().values().stream().filter(entry -> entry.legacyItemStack() != null).count();
        long covered = index.products().values().stream()
            .filter(entry -> entry.itemStack() != null || entry.legacyItemStack() != null)
            .count();
        log.info(
            "Built Bazaar conversion index from {} products: neu={}, derived={}, missing={}, overlays={}, "
                + "legacy={}, stackCoverage={}/{}, neuCommit={}",
            index.size(),
            counts.neu(),
            counts.derived(),
            index.missingProductIds().size(),
            overlays,
            legacy,
            covered,
            index.size(),
            neuCommit);
    }
}
