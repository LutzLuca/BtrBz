package com.github.lutzluca.btrbz.data.neu;

import com.google.gson.Gson;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/** Versioned atomic JSON cache for {@link NeuIndex} with compact merchant deduplication. */
final class NeuIndexStore {

    static final String CACHE_FILE_NAME = "neu-index.json";
    static final long DEFAULT_MAX_CACHE_BYTES = 32L * 1024 * 1024;
    private static final Gson GSON = new Gson();

    private final Path cachePath;
    private final long maxCacheBytes;

    NeuIndexStore(Path cacheDir) {
        this(cacheDir, DEFAULT_MAX_CACHE_BYTES);
    }

    NeuIndexStore(Path cacheDir, long maxCacheBytes) {
        this.cachePath = Objects.requireNonNull(cacheDir, "cacheDir").resolve(CACHE_FILE_NAME);
        this.maxCacheBytes = maxCacheBytes;
    }

    Path cachePath() {
        return this.cachePath;
    }

    @Nullable
    NeuIndex load() throws IOException {
        if (!Files.exists(this.cachePath)) {
            return null;
        }
        if (!Files.isRegularFile(this.cachePath)) {
            throw new IOException("NEU index cache path is not a regular file");
        }
        long size = Files.size(this.cachePath);
        if (size > this.maxCacheBytes) {
            throw new IOException(
                "NEU index cache exceeds maximum size of " + this.maxCacheBytes + " bytes (" + size + " bytes)");
        }
        try (var reader = Files.newBufferedReader(this.cachePath, StandardCharsets.UTF_8)) {
            var snapshot = GSON.fromJson(reader, Snapshot.class);
            if (snapshot == null) {
                throw new IOException("NEU index cache parsed to null");
            }
            return snapshot.toIndex();
        } catch (IOException err) {
            throw err;
        } catch (RuntimeException err) {
            throw new IOException("Invalid NEU index cache: " + err.getMessage(), err);
        }
    }

    Path persist(NeuIndex index) throws IOException {
        Objects.requireNonNull(index, "index");
        if (!index.hasRequiredFamilies() || index.attribution().isEmpty()) {
            throw new IOException("Refusing to persist incomplete NEU index");
        }
        var snapshot = Snapshot.fromIndex(index);
        return atomicWriteJson(this.cachePath, snapshot, this.maxCacheBytes);
    }

    private static Path atomicWriteJson(Path target, Object payload, long maxBytes) throws IOException {
        var abs = target.toAbsolutePath();
        var parent = abs.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        var tmp = parent != null
            ? Files.createTempFile(parent, "btrbz-neu-index-", ".tmp")
            : Files.createTempFile("btrbz-neu-index-", ".tmp");
        try {
            try (var writer = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                GSON.toJson(payload, writer);
            }
            long writtenSize = Files.size(tmp);
            if (writtenSize > maxBytes) {
                throw new IOException(
                    "Serialized NEU index exceeds maximum cache size of " + maxBytes + " bytes ("
                        + writtenSize + " bytes)");
            }
            try {
                return Files.move(tmp, abs, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException _) {
                return Files.move(tmp, abs, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private record MerchantEntry(
        String name,
        @Nullable String island,
        NeuNpcShopOffer.@Nullable Coordinates coordinates
    ) {}

    private record OfferEntry(
        String merchantId,
        String resultItemId,
        int packSize,
        List<NeuCost> costs
    ) {}

    private record Snapshot(
        int schemaVersion,
        int builderVersion,
        @Nullable String generatedAt,
        @Nullable String lastCheckedAt,
        @Nullable NeuAttribution attribution,
        @Nullable List<NeuCraftingRecipe> craftingRecipes,
        @Nullable List<NeuForgeRecipe> forgeRecipes,
        @Nullable Map<String, MerchantEntry> merchants,
        @Nullable List<OfferEntry> npcShopOffers,
        @Nullable Map<String, String> stockToNeuId,
        NeuIndex.@Nullable ParseSummary parseSummary
    ) {

        static Snapshot fromIndex(NeuIndex index) {
            var merchants = new LinkedHashMap<String, MerchantEntry>();
            var offers = new ArrayList<OfferEntry>(index.npcShopOffers().size());
            for (var offer : index.npcShopOffers()) {
                merchants.putIfAbsent(
                    offer.merchantId(),
                    new MerchantEntry(offer.merchantName(), offer.island(), offer.coordinates()));
                offers.add(new OfferEntry(offer.merchantId(), offer.resultItemId(), offer.packSize(), offer.costs()));
            }
            return new Snapshot(
                index.schemaVersion(),
                index.builderVersion(),
                index.generatedAt().toString(),
                index.lastCheckedAt().toString(),
                index.attribution().orElse(null),
                index.craftingRecipes(),
                index.forgeRecipes(),
                merchants,
                offers,
                index.stockToNeuId(),
                index.parseSummary());
        }

        NeuIndex toIndex() throws IOException {
            if (this.schemaVersion != NeuIndex.SCHEMA_VERSION) {
                throw new IOException("Unsupported NEU index schema version: " + this.schemaVersion);
            }
            if (this.builderVersion < 0 || this.attribution == null) {
                throw new IOException("NEU index cache missing version or attribution metadata");
            }
            if (this.generatedAt == null || this.lastCheckedAt == null) {
                throw new IOException("NEU index cache missing timestamps");
            }
            if (this.craftingRecipes == null || this.forgeRecipes == null
                || this.merchants == null
                || this.npcShopOffers == null) {
                throw new IOException("NEU index cache missing recipe collections");
            }

            NeuRepositoryClient.validateCommitSha(this.attribution.commit());
            var offers = new ArrayList<NeuNpcShopOffer>(this.npcShopOffers.size());
            for (var entry : this.npcShopOffers) {
                if (entry == null) {
                    throw new IOException("Null NPC shop offer in NEU index cache");
                }
                var merchant = this.merchants.get(entry.merchantId());
                if (merchant == null) {
                    throw new IOException("NPC shop offer references unknown merchant: " + entry.merchantId());
                }
                offers.add(new NeuNpcShopOffer(
                    entry.merchantId(),
                    merchant.name(),
                    merchant.island(),
                    merchant.coordinates(),
                    entry.resultItemId(),
                    entry.packSize(),
                    entry.costs()));
            }

            var index = new NeuIndex(
                this.schemaVersion,
                this.builderVersion,
                Instant.parse(this.generatedAt),
                Instant.parse(this.lastCheckedAt),
                this.attribution,
                this.craftingRecipes,
                this.forgeRecipes,
                offers,
                this.stockToNeuId == null ? Map.of() : this.stockToNeuId,
                this.parseSummary == null ? NeuIndex.ParseSummary.EMPTY : this.parseSummary);
            if (!index.hasRequiredFamilies()) {
                throw new IOException("NEU index cache is missing one or more required recipe families");
            }
            return index;
        }
    }
}
