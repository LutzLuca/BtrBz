package com.github.lutzluca.btrbz.core.widgets.manager;

import com.github.lutzluca.btrbz.cache.CacheDependencies;
import com.github.lutzluca.btrbz.core.widgets.WidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.WidgetId;
import com.github.lutzluca.btrbz.core.widgets.WidgetPreview;
import com.github.lutzluca.btrbz.core.widgets.alerts.AlertsWidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.bookmarks.BookmarksWidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.cache.WidgetDataSource;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetConfigHandle;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetFrameConfig;
import com.github.lutzluca.btrbz.core.widgets.dailylimit.DailyLimitWidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.hud.BazaarOrdersWidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetPlacement;
import com.github.lutzluca.btrbz.core.widgets.orderbook.OrderBookPriceWidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.ordervalue.OrderValueWidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.presets.OrderPresetsWidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.productcontext.ProductContextWidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetPreviewSessions;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import com.github.lutzluca.btrbz.core.widgets.trackedorders.TrackedOrdersWidgetDefinition;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

final class WidgetManagementScenarioTest {
    @Test
    void scenariosDeriveWidgetsAndProfilesFromRuntimeSupportPredicates() {
        var definitions = List.<WidgetDefinition<?, ?, ?>>of(
            stub(AlertsWidgetDefinition.ID, AlertsWidgetDefinition::supportsSession, false),
            stub(BookmarksWidgetDefinition.ID, BookmarksWidgetDefinition::supportsSession, false),
            stub(DailyLimitWidgetDefinition.ID, DailyLimitWidgetDefinition::supportsSession, false),
            stub(BazaarOrdersWidgetDefinition.ID, BazaarOrdersWidgetDefinition::supportsSession, false),
            stub(OrderBookPriceWidgetDefinition.ID, OrderBookPriceWidgetDefinition::supportsSession, false),
            stub(OrderValueWidgetDefinition.ID, OrderValueWidgetDefinition::supportsSession, false),
            stub(OrderPresetsWidgetDefinition.ID, OrderPresetsWidgetDefinition::supportsSession, true),
            stub(ProductContextWidgetDefinition.ID, ProductContextWidgetDefinition::supportsSession, false),
            stub(TrackedOrdersWidgetDefinition.ID, TrackedOrdersWidgetDefinition::supportsSession, false));

        var scenarios = WidgetScenarios.managerScenarios(definitions);
        var all = scenarios.getLast();
        Assertions.assertEquals("all", all.id());
        Assertions.assertEquals(9, Set.copyOf(all.widgetIds()).size());
        Assertions.assertTrue(all.startHidden());
        Assertions.assertTrue(all.initiallyVisible().isEmpty());

        var orders = scenarios.stream().filter(s -> s.id().equals("orders")).findFirst().orElseThrow();
        Assertions.assertTrue(orders.contains(TrackedOrdersWidgetDefinition.ID));
        Assertions.assertTrue(orders.contains(OrderValueWidgetDefinition.ID));

        var qtySign = scenarios.stream().filter(s -> s.id().equals("sign_qty")).findFirst().orElseThrow();
        Assertions.assertEquals(List.of(OrderPresetsWidgetDefinition.ID), qtySign.widgetIds());
        Assertions.assertEquals("sign", qtySign.profiles().get(OrderPresetsWidgetDefinition.ID));

        var priceSign = scenarios.stream().filter(s -> s.id().equals("sign_price")).findFirst().orElseThrow();
        Assertions.assertEquals(List.of(OrderBookPriceWidgetDefinition.ID), priceSign.widgetIds());
        Assertions.assertFalse(priceSign.contains(OrderPresetsWidgetDefinition.ID));

        for (var definition : definitions) {
            var initial = WidgetScenarios.resolveInitial(scenarios, definition.getId());
            Assertions.assertNotEquals(all, initial);
            Assertions.assertEquals(initial.widgetIds(), initial.initiallyVisible());
            Assertions.assertTrue(initial.contains(definition.getId()), definition.getId()::toString);
        }
    }

    private static WidgetDefinition<Object, WidgetFrameConfig, Void> stub(
        WidgetId id,
        Predicate<WidgetSession> supports,
        boolean hasSignProfile
    ) {
        var handle = new WidgetConfigHandle<>(
            id,
            () -> new WidgetFrameConfig(WidgetPlacement.topLeft(0, 0)),
            () -> new WidgetFrameConfig(WidgetPlacement.topLeft(0, 0)),
            frame -> frame,
            (_, _) -> {});
        var builder = WidgetDefinition.<Object, WidgetFrameConfig, Void>builder(id, id.identifier().getPath())
            .config(handle)
            .supports(supports)
            .data(new WidgetDataSource<>() {
                @Override
                public CacheDependencies cacheDependencies() {
                    return CacheDependencies.none();
                }

                @Override
                public Object snapshot(WidgetSession session) {
                    return new Object();
                }
            })
            .preview(() -> new WidgetPreview<>(new Object(), WidgetPreviewSessions.hud(), "default"))
            .viewFactory(() -> {
                throw new UnsupportedOperationException();
            })
            .actionHandler((_, _) -> {});
        if (hasSignProfile) {
            builder.placementProfile("sign", "Sign");
        }
        return builder.build();
    }
}
