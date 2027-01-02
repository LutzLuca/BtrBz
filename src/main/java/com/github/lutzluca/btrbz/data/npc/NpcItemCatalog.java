package com.github.lutzluca.btrbz.data.npc;

import com.github.lutzluca.btrbz.utils.Utils;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.Nullable;

/** Immutable index of Hypixel SkyBlock items, NPC sell prices, and Museum armor sets. */
public final class NpcItemCatalog {

    public static final int SCHEMA_VERSION = 1;
    private static final NpcItemCatalog EMPTY = new NpcItemCatalog(0L, Instant.EPOCH, Map.of());

    private final long sourceLastUpdated;
    private final Instant fetchedAt;
    private final Map<String, NpcItemMetadata> itemsById;
    private final Map<String, List<NpcItemMetadata>> itemsByNormalizedName;
    private final Map<String, MuseumArmorSetValuation> armorSetsById;
    private final Map<String, String> armorSetIdsByNormalizedName;
    private final List<SearchEntry> searchEntries;

    public NpcItemCatalog(
        long sourceLastUpdated,
        Instant fetchedAt,
        Map<String, NpcItemMetadata> items
    ) {
        this.sourceLastUpdated = Math.max(0L, sourceLastUpdated);
        this.fetchedAt = fetchedAt == null ? Instant.EPOCH : fetchedAt;
        var byId = new LinkedHashMap<String, NpcItemMetadata>();
        var byName = new HashMap<String, List<NpcItemMetadata>>();
        var setMembers = new HashMap<String, List<NpcItemMetadata>>();
        var entries = new ArrayList<SearchEntry>();

        if (items != null) {
            for (var entry : items.values()) {
                if (entry == null) {
                    continue;
                }
                byId.put(entry.id(), entry);
                var normalized = Utils.normalizeDisplayName(entry.name());
                entries.add(new SearchEntry(entry, normalized, entry.id().toUpperCase(Locale.ROOT)));
                if (!normalized.isEmpty()) {
                    byName.computeIfAbsent(normalized, _ -> new ArrayList<>()).add(entry);
                }
                for (var setId : entry.museumArmorSets()) {
                    if (setId != null && !setId.isBlank()) {
                        setMembers.computeIfAbsent(setId.trim().toUpperCase(Locale.ROOT), _ -> new ArrayList<>())
                            .add(entry);
                    }
                }
            }
        }

        byName.replaceAll((_, list) -> List.copyOf(list));
        this.itemsById = Collections.unmodifiableMap(byId);
        this.itemsByNormalizedName = Collections.unmodifiableMap(byName);
        this.searchEntries = List.copyOf(entries);

        var sets = new LinkedHashMap<String, MuseumArmorSetValuation>();
        var setNames = new HashMap<String, String>();
        for (var entry : setMembers.entrySet()) {
            String setId = entry.getKey();
            var pieces = List.copyOf(entry.getValue());
            int priced = 0;
            double totalSell = 0.0;
            for (var piece : pieces) {
                if (piece.npcSellPrice() != null) {
                    priced++;
                    totalSell += piece.npcSellPrice();
                }
            }
            sets.put(setId, new MuseumArmorSetValuation(setId, pieces.size(), priced, totalSell, pieces));

            String baseName = setId.toLowerCase(Locale.ROOT).replace('_', ' ');
            setNames.putIfAbsent(baseName, setId);
            if (!baseName.endsWith(" armor")) {
                setNames.putIfAbsent(baseName + " armor", setId);
            }
            if (baseName.endsWith(" armor")) {
                setNames.putIfAbsent(baseName.substring(0, baseName.length() - " armor".length()).trim(), setId);
            }
        }
        this.armorSetsById = Collections.unmodifiableMap(sets);
        this.armorSetIdsByNormalizedName = Collections.unmodifiableMap(setNames);
    }

    public static NpcItemCatalog empty() {
        return EMPTY;
    }

    public boolean isEmpty() {
        return this.itemsById.isEmpty();
    }

    public int size() {
        return this.itemsById.size();
    }

    public long sourceLastUpdated() {
        return this.sourceLastUpdated;
    }

    public Instant fetchedAt() {
        return this.fetchedAt;
    }

    public Map<String, NpcItemMetadata> itemsById() {
        return this.itemsById;
    }

    public Optional<NpcItemMetadata> itemById(@Nullable String rawId) {
        if (rawId == null || rawId.isBlank()) {
            return Optional.empty();
        }
        String trimmed = rawId.trim();
        var direct = this.itemsById.get(trimmed);
        if (direct != null) {
            return Optional.of(direct);
        }
        String upper = trimmed.toUpperCase(Locale.ROOT);
        var upperMatch = this.itemsById.get(upper);
        if (upperMatch != null) {
            return Optional.of(upperMatch);
        }
        var normalized = normalizeNeuMetadataId(upper);
        if (normalized != null) {
            return Optional.ofNullable(this.itemsById.get(normalized));
        }
        return Optional.empty();
    }

    /** Resolves an exact NEU metadata hyphen suffix such as INK_SACK-3 to INK_SACK:3 when present. */
    public static @Nullable String normalizeNeuMetadataId(String id) {
        int dash = id.lastIndexOf('-');
        if (dash <= 0 || dash == id.length() - 1) {
            return null;
        }
        for (int i = dash + 1; i < id.length(); i++) {
            if (!Character.isDigit(id.charAt(i))) {
                return null;
            }
        }
        return id.substring(0, dash) + ':' + id.substring(dash + 1);
    }

    public Optional<NpcItemMetadata> uniqueItemByName(@Nullable String displayName) {
        var normalized = Utils.normalizeDisplayName(displayName);
        if (normalized.isEmpty()) {
            return Optional.empty();
        }
        var matches = this.itemsByNormalizedName.get(normalized);
        return matches != null && matches.size() == 1 ? Optional.of(matches.getFirst()) : Optional.empty();
    }

    public Optional<MuseumArmorSetValuation> armorSetById(@Nullable String setId) {
        if (setId == null || setId.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(this.armorSetsById.get(setId.trim().toUpperCase(Locale.ROOT)));
    }

    public Optional<MuseumArmorSetValuation> armorSetByName(@Nullable String displayName) {
        var normalized = Utils.normalizeDisplayName(displayName);
        if (normalized.isEmpty()) {
            return Optional.empty();
        }
        var directId = this.armorSetIdsByNormalizedName.get(normalized);
        if (directId != null) {
            return Optional.ofNullable(this.armorSetsById.get(directId));
        }
        String withoutPossessive = normalized.replace("'s ", " ");
        var possessiveId = this.armorSetIdsByNormalizedName.get(withoutPossessive);
        if (possessiveId != null) {
            return Optional.ofNullable(this.armorSetsById.get(possessiveId));
        }
        return Optional.empty();
    }

    public List<NpcItemMetadata> search(String query, int limit) {
        if (limit <= 0) {
            return List.of();
        }
        String needle = Utils.normalizeDisplayName(query);
        if (needle.isEmpty()) {
            return List.of();
        }

        String needleUpper = needle.toUpperCase(Locale.ROOT);
        var matches = new ArrayList<SearchMatch>();
        for (var entry : this.searchEntries) {
            String normalizedName = entry.normalizedName();
            int rank = -1;
            if (normalizedName.equals(needle)) {
                rank = 0;
            } else if (normalizedName.startsWith(needle)) {
                rank = 1;
            } else if (normalizedName.contains(needle)) {
                rank = 2;
            } else if (entry.upperId().equals(needleUpper)) {
                rank = 3;
            }
            if (rank >= 0) {
                matches.add(new SearchMatch(entry.item(), rank, normalizedName));
            }
        }
        matches.sort(Comparator.comparingInt(SearchMatch::rank)
            .thenComparing(SearchMatch::normalizedName)
            .thenComparing(match -> match.item().id()));
        int end = Math.min(limit, matches.size());
        var result = new ArrayList<NpcItemMetadata>(end);
        for (int i = 0; i < end; i++) {
            result.add(matches.get(i).item());
        }
        return List.copyOf(result);
    }

    private record SearchEntry(NpcItemMetadata item, String normalizedName, String upperId) {}

    private record SearchMatch(NpcItemMetadata item, int rank, String normalizedName) {}

    public record MuseumArmorSetValuation(
        String setId,
        int totalPieces,
        int pricedPieces,
        double totalNpcSellPrice,
        List<NpcItemMetadata> pieces
    ) {
        public MuseumArmorSetValuation {
            pieces = List.copyOf(pieces);
        }

        public boolean hasAllPrices() {
            return this.totalPieces > 0 && this.pricedPieces == this.totalPieces;
        }
    }
}
