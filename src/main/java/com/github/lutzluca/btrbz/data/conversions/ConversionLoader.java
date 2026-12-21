package com.github.lutzluca.btrbz.data.conversions;

import com.github.lutzluca.btrbz.BtrBz;
import com.github.lutzluca.btrbz.utils.GsonUtils;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonSerializationContext;
import com.google.gson.JsonSerializer;
import io.vavr.control.Try;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.lang.reflect.Type;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import net.fabricmc.loader.api.FabricLoader;

@Slf4j
final class ConversionLoader {

    static final Gson GSON = new GsonBuilder()
        .registerTypeAdapter(ProductNameSource.class, new ProductNameSourceJsonAdapter())
        .create();

    private static final String BUNDLED_INDEX_RESOURCE = "/assets/" + BtrBz.MOD_ID + "/conversion-index.json";

    private ConversionLoader() {}

    record LoadResult(ConversionIndex index, ConversionStatus.IndexLoadSource source) {}

    record IndexSnapshot(
        int schemaVersion,
        int builderVersion,
        String generatedAt,
        String neuCommit,
        Map<String, ConversionProductEntry> products,
        Set<String> missingProductIds,
        Set<String> prunedProductIds
    ) {

        static IndexSnapshot fromIndex(ConversionIndex index) {
            return new IndexSnapshot(
                index.schemaVersion(),
                index.builderVersion(),
                index.generatedAt(),
                index.neuCommit().orElse(null),
                index.products(),
                index.missingProductIds(),
                index.prunedProductIds().isEmpty() ? null : index.prunedProductIds());
        }

        ConversionIndex toIndex() throws IOException {
            if (this.schemaVersion != ConversionIndex.SCHEMA_VERSION) {
                throw new IOException("Unsupported conversion index schema version: " + this.schemaVersion);
            }
            if (this.products == null || this.products.isEmpty()) {
                throw new IOException("Conversion index contains no products");
            }

            try {
                return new ConversionIndex(
                    this.schemaVersion,
                    this.builderVersion,
                    this.generatedAt,
                    this.neuCommit,
                    this.products,
                    this.missingProductIds,
                    this.prunedProductIds);
            } catch (IllegalArgumentException err) {
                throw new IOException("Invalid conversion index", err);
            }
        }
    }

    static Try<LoadResult> loadSync() {
        var local = loadFromLocalCache();
        if (local.isSuccess() && local.get().builderVersion() >= RemoteNeuConversionIndexBuilder.BUILDER_VERSION) {
            return Try.success(new LoadResult(local.get(), ConversionStatus.IndexLoadSource.LocalCache));
        }

        if (local.isSuccess()) {
            log.info(
                "Local conversion index builderVersion={} is older than {}; preferring bundled seed",
                local.get().builderVersion(),
                RemoteNeuConversionIndexBuilder.BUILDER_VERSION);
        } else {
            log.warn("Local conversion index unavailable: {}", local.getCause().getMessage());
        }

        return loadFromBundledSeed()
            .map(index -> new LoadResult(index, ConversionStatus.IndexLoadSource.BundledSeed))
            .recoverWith(err -> local.isSuccess()
                ? Try.success(new LoadResult(local.get(), ConversionStatus.IndexLoadSource.LocalCache))
                : Try.failure(err));
    }

    static Try<Path> persistIndex(ConversionIndex index) {
        var snapshot = IndexSnapshot.fromIndex(index);
        return atomicWriteSnapshot(localIndexPath(), snapshot);
    }

    private static Try<Path> atomicWriteSnapshot(Path path, IndexSnapshot snapshot) {
        return Try.of(() -> {
            var target = path.toAbsolutePath();
            var parent = target.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }

            var tmp = parent != null
                ? Files.createTempFile(parent, "btrbz-", ".tmp")
                : Files.createTempFile("btrbz-", ".tmp");

            try {
                try (var writer = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                    GSON.toJson(snapshot, writer);
                }
                return Files.move(
                    tmp,
                    target,
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException _) {
                return Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(tmp);
            }
        });
    }

    private static Try<ConversionIndex> loadFromLocalCache() {
        return Try.of(() -> {
            try (var reader = Files.newBufferedReader(localIndexPath(), StandardCharsets.UTF_8)) {
                return parseIndex(reader);
            }
        });
    }

    private static Path localIndexPath() {
        return FabricLoader
            .getInstance()
            .getConfigDir()
            .resolve(BtrBz.MOD_ID)
            .resolve("conversion-index.json");
    }

    static Try<ConversionIndex> loadFromBundledSeed() {
        return Try
            .of(() -> {
                try (InputStream is = ConversionLoader.class.getResourceAsStream(BUNDLED_INDEX_RESOURCE)) {
                    if (is == null) {
                        throw new IOException(
                            "Bundled conversion index resource not found: " + BUNDLED_INDEX_RESOURCE);
                    }
                    try (Reader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                        return parseIndex(reader);
                    }
                }
            })
            .onFailure(err -> log.error("Bundled conversion index unavailable", err));
    }

    private static ConversionIndex parseIndex(Reader reader) throws IOException {
        var snapshot = GSON.fromJson(reader, IndexSnapshot.class);
        if (snapshot == null) {
            throw new IOException("Conversion index parsed to null");
        }
        return snapshot.toIndex();
    }

    private static final class ProductNameSourceJsonAdapter
        implements JsonSerializer<ProductNameSource>, JsonDeserializer<ProductNameSource> {

        @Override
        public JsonElement serialize(ProductNameSource src, Type typeOfSrc, JsonSerializationContext context) {
            var json = new JsonObject();
            switch (src) {
                case ProductNameSource.Neu neu -> {
                    json.addProperty("type", "neu");
                    json.addProperty("neuId", neu.neuId());
                }
                case ProductNameSource.Derived _ -> json.addProperty("type", "derived");
            }
            return json;
        }

        @Override
        public ProductNameSource deserialize(
            JsonElement json,
            Type typeOfT,
            JsonDeserializationContext context
        ) throws JsonParseException {
            if (json == null || !json.isJsonObject()) {
                throw new JsonParseException("Product name source must be an object");
            }

            var obj = json.getAsJsonObject();
            var type = GsonUtils.requiredString(obj, "type", "Product name source");

            return switch (type) {
                case "neu" -> {
                    var neuId = GsonUtils.requiredString(obj, "neuId", "NEU product name source");
                    yield new ProductNameSource.Neu(neuId);
                }
                case "derived" -> new ProductNameSource.Derived();
                default -> throw new JsonParseException("Unknown product name source type: " + type);
            };
        }
    }
}
