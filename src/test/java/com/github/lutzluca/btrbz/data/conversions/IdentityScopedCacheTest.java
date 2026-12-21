package com.github.lutzluca.btrbz.data.conversions;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class IdentityScopedCacheTest {

    @Nested
    @DisplayName("cached resolutions")
    class CachedResolutions {

        @Test
        void cachesSuccessfulValuesWithinTheSameScopes() {
            var cache = new IdentityScopedCache<String, Object>();
            var primaryScope = new Object();
            var secondaryScope = new Object();
            var calls = new AtomicInteger();
            var value = new Object();

            var first = cache.getOrResolve(primaryScope, secondaryScope, "product", () -> {
                calls.incrementAndGet();
                return Optional.of(value);
            });
            var second = cache.getOrResolve(primaryScope, secondaryScope, "product", () -> {
                calls.incrementAndGet();
                return Optional.of(new Object());
            });

            Assertions.assertSame(value, first.orElseThrow());
            Assertions.assertSame(value, second.orElseThrow());
            Assertions.assertEquals(1, calls.get());
        }

        @Test
        void cachesAnEmptyResolutionWithinTheSameScopes() {
            var cache = new IdentityScopedCache<String, Object>();
            var primaryScope = new Object();
            var secondaryScope = new Object();
            var calls = new AtomicInteger();

            for (int attempt = 0; attempt < 2; attempt++) {
                Assertions.assertTrue(cache.getOrResolve(primaryScope, secondaryScope, "product", () -> {
                    calls.incrementAndGet();
                    return Optional.empty();
                }).isEmpty());
            }

            Assertions.assertEquals(1, calls.get());
        }
    }

    @Nested
    @DisplayName("scope invalidation")
    class ScopeInvalidation {

        @Test
        void invalidatesWhenEitherScopeIdentityChanges() {
            var cache = new IdentityScopedCache<String, Integer>();
            var firstPrimary = new String("index");
            var secondPrimary = new String("index");
            var firstSecondary = new String("registries");
            var secondSecondary = new String("registries");
            var calls = new AtomicInteger();

            Assertions.assertEquals(1, cache.getOrResolve(
                firstPrimary,
                firstSecondary,
                "product",
                () -> Optional.of(calls.incrementAndGet())).orElseThrow());
            Assertions.assertEquals(2, cache.getOrResolve(
                secondPrimary,
                firstSecondary,
                "product",
                () -> Optional.of(calls.incrementAndGet())).orElseThrow());
            Assertions.assertEquals(3, cache.getOrResolve(
                secondPrimary,
                secondSecondary,
                "product",
                () -> Optional.of(calls.incrementAndGet())).orElseThrow());
        }

        @Test
        void doesNotInsertInFlightResolutionAfterScopeChanges() {
            var cache = new IdentityScopedCache<String, String>();
            var scopeA = new Object();
            var scopeB = new Object();
            var secondary = new Object();

            var stale = cache.getOrResolve(scopeA, secondary, "product", () -> {
                cache.bindScope(scopeB, secondary);
                cache.getOrResolve(scopeB, secondary, "product", () -> Optional.of("fresh"));
                return Optional.of("stale");
            });

            Assertions.assertEquals("stale", stale.orElseThrow());
            Assertions.assertEquals("fresh", cache.getOrResolve(
                scopeB,
                secondary,
                "product",
                () -> Optional.of("unexpected")).orElseThrow());
        }
    }

    @Nested
    @DisplayName("prewarm scoping")
    class PrewarmScoping {

        @Test
        void populatesMatchingScopeWithoutInvokingResolverTwice() {
            var cache = new IdentityScopedCache<String, String>();
            var primary = new Object();
            var secondary = new Object();
            var calls = new AtomicInteger();

            cache.bindScope(primary, secondary);
            Assertions.assertTrue(cache.prewarm(primary, secondary, "product", () -> {
                calls.incrementAndGet();
                return Optional.of("warm");
            }));
            Assertions.assertTrue(cache.prewarm(primary, secondary, "product", () -> {
                calls.incrementAndGet();
                return Optional.of("second");
            }));

            Assertions.assertEquals(1, calls.get());
            Assertions.assertEquals("warm", cache.getOrResolve(
                primary,
                secondary,
                "product",
                () -> Optional.of("miss")).orElseThrow());
        }

        @Test
        void rejectsStalePrewarmAfterScopeRebindOrClearAndPreservesNewEntries() {
            var cache = new IdentityScopedCache<String, String>();
            var scopeA = new Object();
            var scopeB = new Object();
            var secondary = new Object();
            var resolverCalls = new AtomicInteger();

            cache.bindScope(scopeA, secondary);
            cache.bindScope(scopeB, secondary);
            cache.getOrResolve(scopeB, secondary, "keep", () -> Optional.of("valueB"));

            Assertions.assertFalse(cache.prewarm(scopeA, secondary, "stale", () -> {
                resolverCalls.incrementAndGet();
                return Optional.of("valueA");
            }));
            Assertions.assertEquals(0, resolverCalls.get());
            Assertions.assertEquals("valueB", cache.getOrResolve(
                scopeB,
                secondary,
                "keep",
                () -> Optional.of("recomputed")).orElseThrow());

            cache.clear();
            Assertions.assertFalse(cache.prewarm(scopeB, secondary, "afterClear", () -> {
                resolverCalls.incrementAndGet();
                return Optional.of("value");
            }));
            Assertions.assertEquals(0, resolverCalls.get());
        }

        @Test
        void discardsInFlightPrewarmWhenScopeChangesMidResolve() {
            var cache = new IdentityScopedCache<String, String>();
            var scopeA = new Object();
            var scopeB = new Object();
            var secondary = new Object();

            cache.bindScope(scopeA, secondary);
            Assertions.assertFalse(cache.prewarm(scopeA, secondary, "product", () -> {
                cache.bindScope(scopeB, secondary);
                return Optional.of("stale");
            }));

            Assertions.assertEquals("fresh", cache.getOrResolve(
                scopeB,
                secondary,
                "product",
                () -> Optional.of("fresh")).orElseThrow());
        }
    }
}
