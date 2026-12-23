package com.github.lutzluca.btrbz.data.conversions;

import com.github.lutzluca.btrbz.utils.Utils;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import lombok.extern.slf4j.Slf4j;

/** Pure conversion-index reuse, duplicate pruning, completeness validation, and carry-forward policy. */
@Slf4j
final class ConversionIndexReconciler {

    private ConversionIndexReconciler() {}

    static boolean shouldReuseNeuEntries(
        ConversionIndex curr,
        String neuCommit,
        Set<String> productIds,
        Set<String> liveOrderProductIds,
        int builderVersion
    ) {
        if (curr == null || curr.neuCommit().filter(neuCommit::equals).isEmpty()) {
            return false;
        }

        if (curr.builderVersion() != builderVersion) {
            return false;
        }

        if (!curr.isComplete()) {
            return false;
        }

        // If previously pruned duplicates exist and any indexed product left the active catalog,
        // rebuild so pruned entries are re-evaluated against the remaining products.
        if (!curr.prunedProductIds().isEmpty() && !productIds.containsAll(curr.products().keySet())) {
            return false;
        }

        return productIds.stream().allMatch(productId -> curr.products().containsKey(productId)
            || (curr.prunedProductIds().contains(productId) && !liveOrderProductIds.contains(productId)));
    }

    static Map<String, ConversionProductEntry> reusableEntries(
        ConversionIndex current,
        Set<String> productIds
    ) {
        var entries = new LinkedHashMap<String, ConversionProductEntry>();
        new TreeSet<>(productIds).forEach(productId -> {
            var entry = current.products().get(productId);
            if (entry != null) {
                entries.put(productId, entry);
            }
        });
        log.debug("NEU commit unchanged; reusing {} conversion entries", entries.size());
        return entries;
    }

    static Set<String> combineRetainedPruned(
        Set<String> previousPruned,
        Set<String> activeProductIds,
        Set<String> newlyPruned
    ) {
        var combined = new TreeSet<String>();
        for (var productId : previousPruned) {
            if (activeProductIds.contains(productId)) {
                combined.add(productId);
            }
        }
        combined.addAll(newlyPruned);
        return Set.copyOf(combined);
    }

    static Set<String> pruneStaleDuplicateNames(
        Map<String, ConversionProductEntry> products,
        Set<String> liveOrderProductIds
    ) {
        var idsByName = new HashMap<String, List<String>>();
        products.forEach((productId, entry) -> {
            var normalized = Utils.normalizeDisplayName(entry.strippedName());
            if (!normalized.isEmpty()) {
                idsByName.computeIfAbsent(normalized, _ -> new ArrayList<>()).add(productId);
            }
        });

        var pruned = new TreeSet<String>();
        for (var group : idsByName.values()) {
            if (group.size() <= 1) {
                continue;
            }

            var hasLive = group.stream().anyMatch(liveOrderProductIds::contains);
            if (!hasLive) {
                continue;
            }

            for (var productId : group) {
                if (!liveOrderProductIds.contains(productId)) {
                    pruned.add(productId);
                }
            }
        }

        pruned.forEach(products::remove);
        return Set.copyOf(pruned);
    }

    static Set<String> subtract(Set<String> base, Set<String> removed) {
        var remaining = new HashSet<>(base);
        remaining.removeAll(removed);
        return remaining;
    }

    static Set<String> validateCompleteIndex(
        Set<String> productIds,
        Map<String, ConversionProductEntry> products,
        boolean allowPartial,
        int logSampleLimit
    ) throws ConversionRefreshException {
        var missing = new TreeSet<>(productIds);
        missing.removeAll(products.keySet());
        if (missing.isEmpty()) {
            return Set.of();
        }

        var sample = missing.stream().limit(logSampleLimit).toList();
        log.warn(
            "Could not complete Bazaar conversion index refresh; {} products are missing NEU display metadata. "
                + "Sample: {}",
            missing.size(),
            sample);
        if (log.isDebugEnabled()) {
            log.debug("Missing Bazaar conversion products: {}", missing);
        }

        if (allowPartial) {
            return Set.copyOf(missing);
        }

        throw new ConversionRefreshException(
            ConversionRefreshException.Phase.Validate,
            "Built conversion index is incomplete: missing " + missing.size() + " products");
    }

    static int carryForwardMissingEntries(
        ConversionIndex current,
        Map<String, ConversionProductEntry> products,
        Set<String> missingProductIds
    ) {
        if (current == null || missingProductIds.isEmpty()) {
            return 0;
        }

        var carriedForwardCount = 0;
        for (var productId : missingProductIds) {
            var currentEntry = current.products().get(productId);
            if (currentEntry != null && products.putIfAbsent(productId, currentEntry) == null) {
                carriedForwardCount++;
            }
        }
        return carriedForwardCount;
    }
}
