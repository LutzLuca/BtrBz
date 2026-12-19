package com.github.lutzluca.btrbz.core.widgets.manager;

import com.github.lutzluca.btrbz.core.widgets.alerts.AlertsWidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.bookmarks.BookmarksWidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.dailylimit.DailyLimitWidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.hud.BazaarOrdersWidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.orderbook.OrderBookPriceWidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.ordervalue.OrderValueWidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.presets.OrderPresetsWidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.productcontext.ProductContextWidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.trackedorders.TrackedOrdersWidgetDefinition;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

final class WidgetManagementScenarioTest {
    @Test
    void specificScenariosCoverEveryRegisteredWidgetAndAllStartsHidden() {
        var ids = List.of(
            AlertsWidgetDefinition.ID,
            BookmarksWidgetDefinition.ID,
            DailyLimitWidgetDefinition.ID,
            BazaarOrdersWidgetDefinition.ID,
            OrderBookPriceWidgetDefinition.ID,
            OrderValueWidgetDefinition.ID,
            OrderPresetsWidgetDefinition.ID,
            ProductContextWidgetDefinition.ID,
            TrackedOrdersWidgetDefinition.ID);
        var scenarios = WidgetManagementScreen.scenarios(ids);
        var all = scenarios.getLast();
        Assertions.assertEquals("all", all.id());
        Assertions.assertEquals(9, Set.copyOf(all.widgetIds()).size());
        Assertions.assertEquals(ids, all.widgetIds());
        Assertions.assertTrue(all.startHidden());
        Assertions.assertTrue(all.initiallyVisible().isEmpty());

        for (var id : ids) {
            var scenario = WidgetManagementScreen.resolveInitialScenario(id);
            Assertions.assertNotEquals(all, scenario);
            Assertions.assertEquals(scenario.widgetIds(), scenario.initiallyVisible());
            Assertions.assertTrue(scenario.widgetIds().contains(id), id::toString);
        }
    }
}
