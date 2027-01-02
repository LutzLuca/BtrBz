package com.github.lutzluca.btrbz.core.widgets.presets;

import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.annotations.JsonAdapter;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.function.Predicate;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.Nullable;

/**
 * Durable profile-scoped quantity preset data with reusable named groups and per-group item lists.
 */
public final class OrderPresetsData {
    public static final String DEFAULT_SET_NAME = "Default";
    public static final int MAX_SET_NAME_LENGTH = 32;

    public List<Integer> defaultVolumes = new ArrayList<>();
    public Map<String, PresetSet> sets = new LinkedHashMap<>();

    private transient @Nullable Map<String, String> itemToSetCache;

    public OrderPresetsData() {}

    public OrderPresetsData(List<Integer> defaultVolumes) {
        this.defaultVolumes = new ArrayList<>(Objects.requireNonNull(defaultVolumes, "defaultVolumes"));
    }

    public List<Integer> volumes() {
        if (this.defaultVolumes == null) {
            this.defaultVolumes = new ArrayList<>();
        }
        return this.defaultVolumes;
    }

    public Map<String, PresetSet> safeSets() {
        if (this.sets == null) {
            this.sets = new LinkedHashMap<>();
        }
        return this.sets;
    }

    public List<String> assignedItems(@Nullable String setId) {
        if (setId == null) {
            return List.of();
        }
        var set = this.safeSets().get(setId);
        return set == null ? List.of() : set.items();
    }

    public int totalAssignedItems() {
        return this.itemToSetIndex().size();
    }

    public Optional<String> resolvedSetId(@Nullable String productId) {
        String canonical = normalizeProductId(productId);
        if (canonical == null) {
            return Optional.empty();
        }
        String assigned = this.itemToSetIndex().get(canonical);
        if (assigned == null || this.safeSets().get(assigned) == null) {
            return Optional.empty();
        }
        return Optional.of(assigned);
    }

    public List<Integer> resolvedVolumes(@Nullable String productId) {
        var setId = this.resolvedSetId(productId);
        if (setId.isPresent()) {
            var set = this.safeSets().get(setId.get());
            if (set != null) {
                return List.copyOf(set.volumes());
            }
        }
        return List.copyOf(this.volumes());
    }

    public Optional<List<Integer>> volumesForSet(@Nullable String setId) {
        if (setId == null) {
            return Optional.of(List.copyOf(this.volumes()));
        }
        var set = this.safeSets().get(setId);
        return set == null ? Optional.empty() : Optional.of(List.copyOf(set.volumes()));
    }

    public String setDisplayName(@Nullable String setId) {
        if (setId == null) {
            return DEFAULT_SET_NAME;
        }
        var set = this.safeSets().get(setId);
        return set != null ? set.name() : DEFAULT_SET_NAME;
    }

    public Optional<String> findSetId(String query) {
        if (query == null || query.isBlank()) {
            return Optional.empty();
        }
        String trimmed = query.trim();
        if (this.safeSets().get(trimmed) != null) {
            return Optional.of(trimmed);
        }
        String normalized = normalizeSetName(trimmed);
        if (normalized == null) {
            return Optional.empty();
        }
        for (var entry : this.safeSets().entrySet()) {
            if (entry.getValue() != null && entry.getValue().name().equalsIgnoreCase(normalized)) {
                return Optional.of(entry.getKey());
            }
        }
        return Optional.empty();
    }

    public boolean hasSetNamed(String candidateName, @Nullable String excludeSetId) {
        String normalized = normalizeSetName(candidateName);
        if (normalized == null) {
            return false;
        }
        for (var entry : this.safeSets().entrySet()) {
            if (entry.getKey().equals(excludeSetId) || entry.getValue() == null) {
                continue;
            }
            if (entry.getValue().name().equalsIgnoreCase(normalized)) {
                return true;
            }
        }
        return false;
    }

    public Optional<String> createSet(String rawName, List<Integer> initialVolumes) {
        String name = this.validateNewSetName(rawName, null);
        if (name == null) {
            return Optional.empty();
        }
        String id = this.generateShortSetId();
        var normalized = OrderPresetsComponent.normalizeConfiguredVolumes(
            initialVolumes == null ? List.of() : initialVolumes);
        this.safeSets().put(id, new PresetSet(name, normalized, List.of()));
        this.invalidateIndex();
        return Optional.of(id);
    }

    public boolean renameSet(String setId, String rawNewName) {
        var existing = this.safeSets().get(setId);
        if (existing == null) {
            return false;
        }
        String name = this.validateNewSetName(rawNewName, setId);
        if (name == null || existing.name().equals(name)) {
            return false;
        }
        this.safeSets().put(setId, new PresetSet(name, existing.volumes(), existing.items()));
        return true;
    }

    public Optional<String> duplicateSet(@Nullable String sourceSetId) {
        List<Integer> sourceVolumes;
        String baseName;
        if (sourceSetId == null) {
            sourceVolumes = this.volumes();
            baseName = DEFAULT_SET_NAME;
        } else {
            var existing = this.safeSets().get(sourceSetId);
            if (existing == null) {
                return Optional.empty();
            }
            sourceVolumes = existing.volumes();
            baseName = existing.name();
        }
        String candidate = buildCopyName(baseName, " Copy");
        int suffix = 2;
        while (this.hasSetNamed(candidate, null) || isReservedDefaultName(candidate)) {
            candidate = buildCopyName(baseName, " Copy " + suffix++);
        }
        return this.createSet(candidate, sourceVolumes);
    }

    private static String buildCopyName(String baseName, String suffix) {
        int maxBase = Math.max(1, MAX_SET_NAME_LENGTH - suffix.length());
        String trimmedBase = baseName.length() > maxBase
            ? baseName.substring(0, maxBase).trim()
            : baseName;
        if (trimmedBase.isEmpty()) {
            trimmedBase = "Group";
        }
        return trimmedBase + suffix;
    }

    public boolean deleteSet(String setId) {
        if (setId == null || this.safeSets().remove(setId) == null) {
            return false;
        }
        this.invalidateIndex();
        return true;
    }

    public boolean mutateSetVolumes(@Nullable String setId, Predicate<List<Integer>> mutator) {
        Objects.requireNonNull(mutator, "mutator");
        if (setId == null) {
            return mutator.test(this.volumes());
        }
        var existing = this.safeSets().get(setId);
        if (existing == null) {
            return false;
        }
        var working = new ArrayList<>(existing.volumes());
        boolean changed = mutator.test(working);
        if (!changed) {
            return false;
        }
        var normalized = OrderPresetsComponent.normalizeConfiguredVolumes(working);
        if (normalized.equals(existing.volumes())) {
            return false;
        }
        this.safeSets().put(setId, new PresetSet(existing.name(), normalized, existing.items()));
        return true;
    }

    public boolean assign(String productId, @Nullable String setId) {
        String canonical = normalizeProductId(productId);
        if (canonical == null) {
            return false;
        }
        if (setId != null && this.safeSets().get(setId) == null) {
            return false;
        }
        String previousSetId = this.itemToSetIndex().get(canonical);
        if (Objects.equals(previousSetId, setId)) {
            return false;
        }
        if (previousSetId != null) {
            var prev = this.safeSets().get(previousSetId);
            if (prev != null) {
                var remaining = new ArrayList<>(prev.items());
                remaining.remove(canonical);
                this.safeSets().put(previousSetId, new PresetSet(prev.name(), prev.volumes(), remaining));
            }
        }
        if (setId != null) {
            var target = this.safeSets().get(setId);
            if (target != null) {
                var nextItems = new ArrayList<>(target.items());
                if (!nextItems.contains(canonical)) {
                    nextItems.add(canonical);
                }
                this.safeSets().put(setId, new PresetSet(target.name(), target.volumes(), nextItems));
            }
        }
        this.invalidateIndex();
        return true;
    }

    public boolean unassign(String productId) {
        return this.assign(productId, null);
    }

    public int assignmentCount(String setId) {
        var set = this.safeSets().get(setId);
        return set == null ? 0 : set.items().size();
    }

    public boolean normalizeInPlace() {
        boolean changed = OrderPresetsComponent.normalizeInPlace(this.volumes());

        var cleanedSets = new LinkedHashMap<String, PresetSet>();
        var seenNames = new LinkedHashSet<String>();
        var seenProducts = new LinkedHashSet<String>();
        for (var entry : this.safeSets().entrySet()) {
            String id = entry.getKey();
            var set = entry.getValue();
            if (id == null || id.isBlank() || set == null) {
                changed = true;
                continue;
            }
            String normalizedName = normalizeSetName(set.name());
            if (normalizedName == null || isReservedDefaultName(normalizedName)) {
                changed = true;
                continue;
            }
            String lower = normalizedName.toLowerCase(Locale.ROOT);
            if (!seenNames.add(lower)) {
                changed = true;
                continue;
            }
            var normalizedVolumes = OrderPresetsComponent.normalizeConfiguredVolumes(set.volumes());
            var normalizedItems = new ArrayList<String>();
            for (String rawItem : set.items()) {
                String canonical = normalizeProductId(rawItem);
                if (canonical == null || !seenProducts.add(canonical)) {
                    changed = true;
                    continue;
                }
                if (!canonical.equals(rawItem)) {
                    changed = true;
                }
                normalizedItems.add(canonical);
            }
            if (!normalizedName.equals(set.name())
                || !normalizedVolumes.equals(set.volumes())
                || !normalizedItems.equals(set.items())) {
                changed = true;
            }
            cleanedSets.put(id, new PresetSet(normalizedName, normalizedVolumes, normalizedItems));
        }
        if (cleanedSets.size() != this.safeSets().size() || changed) {
            this.sets = cleanedSets;
        }
        this.invalidateIndex();
        return changed;
    }

    public OrderPresetsData copy() {
        var copy = new OrderPresetsData(this.volumes());
        for (var entry : this.safeSets().entrySet()) {
            if (entry.getKey() != null && entry.getValue() != null) {
                var src = entry.getValue();
                copy.sets.put(entry.getKey(), new PresetSet(src.name(), src.volumes(), src.items()));
            }
        }
        return copy;
    }

    public boolean sameContent(@Nullable OrderPresetsData other) {
        if (other == null) {
            return false;
        }
        return this.volumes().equals(other.volumes())
            && this.safeSets().equals(other.safeSets());
    }

    public static boolean isReservedDefaultName(@Nullable String name) {
        return name != null && DEFAULT_SET_NAME.equalsIgnoreCase(name.trim());
    }

    public static @Nullable String normalizeSetName(@Nullable String raw) {
        if (raw == null) {
            return null;
        }
        var out = new StringBuilder();
        boolean pendingSpace = false;
        for (int i = 0; i < raw.length(); i++) {
            char ch = raw.charAt(i);
            if (Character.isWhitespace(ch)) {
                if (!out.isEmpty()) {
                    pendingSpace = true;
                }
            } else {
                if (pendingSpace) {
                    out.append(' ');
                    pendingSpace = false;
                }
                out.append(ch);
            }
        }
        String collapsed = out.toString();
        return collapsed.isEmpty() || collapsed.length() > MAX_SET_NAME_LENGTH ? null : collapsed;
    }

    private Map<String, String> itemToSetIndex() {
        if (this.itemToSetCache != null) {
            return this.itemToSetCache;
        }
        var index = new LinkedHashMap<String, String>();
        for (var entry : this.safeSets().entrySet()) {
            String setId = entry.getKey();
            var set = entry.getValue();
            if (setId == null || set == null) {
                continue;
            }
            for (String rawItem : set.items()) {
                String canonical = normalizeProductId(rawItem);
                if (canonical != null) {
                    index.putIfAbsent(canonical, setId);
                }
            }
        }
        this.itemToSetCache = index;
        return index;
    }

    private void invalidateIndex() {
        this.itemToSetCache = null;
    }

    private String generateShortSetId() {
        var existing = this.safeSets();
        for (int attempt = 0; attempt < 8; attempt++) {
            String candidate = UUID.randomUUID().toString().substring(0, 8);
            if (!existing.containsKey(candidate)) {
                return candidate;
            }
        }
        return UUID.randomUUID().toString();
    }

    private @Nullable String validateNewSetName(@Nullable String rawName, @Nullable String excludeSetId) {
        String normalized = normalizeSetName(rawName);
        if (normalized == null || isReservedDefaultName(normalized)) {
            return null;
        }
        if (this.hasSetNamed(normalized, excludeSetId)) {
            return null;
        }
        return normalized;
    }

    private static @Nullable String normalizeProductId(@Nullable String productId) {
        if (productId == null) {
            return null;
        }
        String trimmed = productId.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    @JsonAdapter(PresetSet.GsonAdapter.class)
    public record PresetSet(String name, List<Integer> volumes, List<String> items) {
        public PresetSet {
            Objects.requireNonNull(name, "name");
            var safeVolumes = new ArrayList<Integer>();
            if (volumes != null) {
                for (Integer value : volumes) {
                    if (value != null) {
                        safeVolumes.add(value);
                    }
                }
            }
            volumes = List.copyOf(safeVolumes);

            var safeItems = new ArrayList<String>();
            if (items != null) {
                for (String item : items) {
                    if (item != null && !item.isBlank()) {
                        safeItems.add(item.trim());
                    }
                }
            }
            items = List.copyOf(safeItems);
        }

        public PresetSet(String name, List<Integer> volumes) {
            this(name, volumes, List.of());
        }

        @Slf4j
        public static final class GsonAdapter implements JsonDeserializer<PresetSet> {
            @Override
            public PresetSet deserialize(JsonElement json, Type type, JsonDeserializationContext context) {
                try {
                    if (json == null || !json.isJsonObject()) {
                        log.warn("Skipping malformed preset group entry: expected object");
                        return null;
                    }
                    var object = json.getAsJsonObject();
                    var nameElement = object.get("name");
                    if (nameElement == null || !nameElement.isJsonPrimitive()
                        || !nameElement.getAsJsonPrimitive().isString()) {
                        log.warn("Skipping malformed preset group entry: missing string name");
                        return null;
                    }
                    String name = nameElement.getAsString();
                    var volumes = new ArrayList<Integer>();
                    var volumesElement = object.get("volumes");
                    if (volumesElement != null && volumesElement.isJsonArray()) {
                        for (var item : volumesElement.getAsJsonArray()) {
                            var parsed = parseExactPositiveInt(item);
                            if (parsed.isPresent()) {
                                volumes.add(parsed.getAsInt());
                            } else if (item != null && !item.isJsonNull()) {
                                log.warn("Skipping invalid preset volume '{}' in group '{}'", item, name);
                            }
                        }
                    }
                    var items = new ArrayList<String>();
                    var itemsElement = object.get("items");
                    if (itemsElement != null && itemsElement.isJsonArray()) {
                        for (var item : itemsElement.getAsJsonArray()) {
                            if (item != null && item.isJsonPrimitive() && item.getAsJsonPrimitive().isString()) {
                                String productId = item.getAsString().trim();
                                if (!productId.isEmpty()) {
                                    items.add(productId);
                                }
                            }
                        }
                    }
                    return new PresetSet(name, volumes, items);
                } catch (RuntimeException err) {
                    log.warn("Skipping malformed preset group entry", err);
                    return null;
                }
            }

            private static OptionalInt parseExactPositiveInt(@Nullable JsonElement element) {
                if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
                    return OptionalInt.empty();
                }
                try {
                    BigDecimal decimal = element.getAsBigDecimal();
                    int value = decimal.intValueExact();
                    return value > 0 ? OptionalInt.of(value) : OptionalInt.empty();
                } catch (ArithmeticException | NumberFormatException _) {
                    return OptionalInt.empty();
                }
            }
        }
    }
}
