package com.github.lutzluca.btrbz.core.widgets;

import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Widget registry")
class WidgetRegistryTest {
    @Test
    @DisplayName("preserves registration order, supports lookup, and is immutable")
    void preservesOrderAndIsImmutable() {
        var first = TestWidgetDefinitions.stub("btrbz:first");
        var second = TestWidgetDefinitions.stub("btrbz:second");
        var registry = WidgetRegistry.of(first, second);

        Assertions.assertEquals(List.of(first, second), registry.all());
        Assertions.assertSame(first, registry.find(first.getId()).orElseThrow());
        Assertions.assertSame(second, registry.find(second.getId()).orElseThrow());
        Assertions.assertThrows(UnsupportedOperationException.class, () -> registry.all().clear());
    }

    @Test
    @DisplayName("rejects duplicate widget IDs")
    void rejectsDuplicates() {
        var first = TestWidgetDefinitions.stub("btrbz:first");
        var duplicate = TestWidgetDefinitions.stub("btrbz:first");

        Assertions.assertThrows(IllegalArgumentException.class, () -> WidgetRegistry.of(first, duplicate));
    }
}
