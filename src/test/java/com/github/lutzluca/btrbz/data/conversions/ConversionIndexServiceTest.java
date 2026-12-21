package com.github.lutzluca.btrbz.data.conversions;

import io.vavr.control.Try;
import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class ConversionIndexServiceTest {

    @Nested
    @DisplayName("apply boundary")
    class ApplyBoundary {

        @Test
        void appliesDerivedEntriesWithoutRewritingThem() {
            var rawIndex = new ConversionIndex(
                ConversionIndex.SCHEMA_VERSION,
                "now",
                null,
                Map.of(
                    "ENCHANTMENT_HECATOMB_10", new ConversionProductEntry(
                        "Custom Fallback",
                        new ProductNameSource.Derived())));

            var service = new ConversionIndexService(rawIndex);

            var index = service.currentIndex();
            Assertions.assertEquals("Custom Fallback",
                index.product("ENCHANTMENT_HECATOMB_10").orElseThrow().strippedName());
        }

        @Test
        void initialLoadDoesNotOverwriteActiveRemoteRefresh() {
            var service = new ConversionIndexService();
            var remoteIndex = new ConversionIndex(
                ConversionIndex.SCHEMA_VERSION,
                "remote",
                "commit-remote",
                Map.of("REMOTE_ITEM",
                    new ConversionProductEntry("Remote Item", new ProductNameSource.Neu("REMOTE_ITEM"))));
            var bundledIndex = new ConversionIndex(
                ConversionIndex.SCHEMA_VERSION,
                "bundled",
                "commit-bundled",
                Map.of("BUNDLED_ITEM",
                    new ConversionProductEntry("Bundled Item", new ProductNameSource.Neu("BUNDLED_ITEM"))));

            service.applyRemoteRefresh(
                new ConversionIndexService.RemoteRefreshResult(remoteIndex, true, Optional.empty()),
                false);
            Assertions.assertEquals(ConversionStatus.IndexLoadSource.RemoteRefresh,
                service.status().activeLoadSource());
            Assertions.assertSame(remoteIndex, service.currentIndex());

            service.applyInitialLoadResult(Try.success(
                new ConversionLoader.LoadResult(bundledIndex, ConversionStatus.IndexLoadSource.BundledSeed)));
            Assertions.assertEquals(ConversionStatus.IndexLoadSource.RemoteRefresh,
                service.status().activeLoadSource());
            Assertions.assertSame(remoteIndex, service.currentIndex());

            service.applyInitialLoadResult(Try.failure(new IOException("seed missing")));
            Assertions.assertEquals(ConversionStatus.IndexLoadSource.RemoteRefresh,
                service.status().activeLoadSource());
            Assertions.assertSame(remoteIndex, service.currentIndex());
        }

        @Test
        void loadsBundledSeedFromClasspathWithoutMinecraftClient() {
            var loaded = ConversionLoader.loadFromBundledSeed();
            Assertions.assertTrue(loaded.isSuccess(), () -> "Expected bundled seed to load: " + loaded);
            Assertions.assertFalse(loaded.get().isEmpty());
        }
    }

    @Nested
    @DisplayName("product stack compatibility")
    class ProductStackCompatibility {

        @Test
        void acceptsStacksFromTheCurrentOrAnOlderDataVersion() {
            var stackData = new ProductStackData(4671, "{count:1,id:\"minecraft:diamond\"}");

            Assertions.assertTrue(ProductStackResolver.isCompatible(stackData, 4671));
            Assertions.assertTrue(ProductStackResolver.isCompatible(stackData, 4790));
        }

        @Test
        void rejectsStacksFromANewerDataVersion() {
            var stackData = new ProductStackData(4790, "{count:1,id:\"minecraft:diamond\"}");

            Assertions.assertFalse(ProductStackResolver.isCompatible(stackData, 4786));
        }
    }
}
