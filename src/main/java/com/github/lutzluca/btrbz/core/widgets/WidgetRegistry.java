package com.github.lutzluca.btrbz.core.widgets;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Immutable ordered catalog of registered BtrBz widgets. */
public final class WidgetRegistry {
    private final List<WidgetDefinition<?, ?, ?>> definitions;
    private final Map<WidgetId, WidgetDefinition<?, ?, ?>> byId;

    private WidgetRegistry(List<WidgetDefinition<?, ?, ?>> definitions) {
        Objects.requireNonNull(definitions, "definitions");
        var ordered = new LinkedHashMap<WidgetId, WidgetDefinition<?, ?, ?>>(definitions.size());
        for (var definition : definitions) {
            Objects.requireNonNull(definition, "definition");
            if (ordered.putIfAbsent(definition.getId(), definition) != null) {
                throw new IllegalArgumentException("Widget already registered: " + definition.getId());
            }
        }
        this.definitions = List.copyOf(definitions);
        this.byId = Collections.unmodifiableMap(ordered);
    }

    public static WidgetRegistry of(WidgetDefinition<?, ?, ?>... definitions) {
        Objects.requireNonNull(definitions, "definitions");
        return new WidgetRegistry(List.of(definitions));
    }

    public static WidgetRegistry of(List<WidgetDefinition<?, ?, ?>> definitions) {
        return new WidgetRegistry(definitions);
    }

    public List<WidgetDefinition<?, ?, ?>> all() {
        return this.definitions;
    }

    public Optional<WidgetDefinition<?, ?, ?>> find(WidgetId id) {
        return Optional.ofNullable(this.byId.get(id));
    }
}
