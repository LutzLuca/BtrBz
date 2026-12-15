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
import java.util.Set;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

final class WidgetManagementScenarioTest {
    @Test
    void everyRegisteredWidgetResolvesToAScenarioContainingIt() {
        var ids = Set.of(
            AlertsWidgetDefinition.ID,
            BookmarksWidgetDefinition.ID,
            DailyLimitWidgetDefinition.ID,
            BazaarOrdersWidgetDefinition.ID,
            OrderBookPriceWidgetDefinition.ID,
            OrderValueWidgetDefinition.ID,
            OrderPresetsWidgetDefinition.ID,
            ProductContextWidgetDefinition.ID,
            TrackedOrdersWidgetDefinition.ID);
        Assertions.assertEquals(9, ids.size());
        for (var id : ids) {
            var scenario = WidgetManagementScreen.resolveInitialScenario(id);
            Assertions.assertTrue(scenario.widgetIds().contains(id), id::toString);
        }
    }
}
