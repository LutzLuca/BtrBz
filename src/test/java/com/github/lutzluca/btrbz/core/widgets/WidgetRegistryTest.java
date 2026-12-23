package com.github.lutzluca.btrbz.core.widgets;

import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Widget registry")
class WidgetRegistryTest {
    @Test
    @DisplayName("rejects duplicate IDs and preserves registration order")
    void rejectsDuplicates() {
        var registry = new WidgetRegistry();
        var first = TestWidgetDefinitions.stub("btrbz:first");
        var second = TestWidgetDefinitions.stub("btrbz:second");
        registry.register(first, second);
        Assertions.assertEquals(List.of(first, second), registry.all());
        Assertions.assertThrows(IllegalArgumentException.class,
            () -> registry.register(TestWidgetDefinitions.stub("btrbz:first")));
        Assertions.assertEquals(List.of(first, second), registry.all());
    }

    @Test
    @DisplayName("rejects late registration after runtime finalization")
    void rejectsLateRegistration() {
        var registry = new WidgetRegistry();
        registry.register(TestWidgetDefinitions.stub("btrbz:first"));

        registry.freeze();

        Assertions.assertThrows(IllegalStateException.class,
            () -> registry.register(TestWidgetDefinitions.stub("btrbz:late")));
    }
}
