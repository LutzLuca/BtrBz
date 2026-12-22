package com.github.lutzluca.btrbz.data.conversions;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

final class IdentityScopedCache<K, V> {
    private final Map<K, Optional<V>> values = new HashMap<>();
    private Object primaryScope;
    private Object secondaryScope;

    synchronized void bindScope(Object primaryScope, Object secondaryScope) {
        this.updateScope(primaryScope, secondaryScope);
    }

    boolean prewarm(
        Object primaryScope,
        Object secondaryScope,
        K key,
        Supplier<Optional<V>> resolver
    ) {
        synchronized (this) {
            if (this.primaryScope != primaryScope || this.secondaryScope != secondaryScope) {
                return false;
            }
            if (this.values.containsKey(key)) {
                return true;
            }
        }

        var resolved = resolver.get();

        synchronized (this) {
            if (this.primaryScope != primaryScope || this.secondaryScope != secondaryScope) {
                return false;
            }
            this.values.putIfAbsent(key, resolved);
            return true;
        }
    }

    Optional<V> getOrResolve(
        Object primaryScope,
        Object secondaryScope,
        K key,
        Supplier<Optional<V>> resolver
    ) {
        synchronized (this) {
            this.updateScope(primaryScope, secondaryScope);
            var cached = this.values.get(key);
            if (cached != null) {
                return cached;
            }
        }

        var resolved = resolver.get();

        synchronized (this) {
            if (this.primaryScope == primaryScope && this.secondaryScope == secondaryScope) {
                var existing = this.values.putIfAbsent(key, resolved);
                return existing != null ? existing : resolved;
            }
        }

        return resolved;
    }

    synchronized int clear() {
        var size = this.values.size();
        this.values.clear();
        this.primaryScope = null;
        this.secondaryScope = null;
        return size;
    }

    private void updateScope(Object primaryScope, Object secondaryScope) {
        if (this.primaryScope == primaryScope && this.secondaryScope == secondaryScope) {
            return;
        }

        this.values.clear();
        this.primaryScope = primaryScope;
        this.secondaryScope = secondaryScope;
    }
}
