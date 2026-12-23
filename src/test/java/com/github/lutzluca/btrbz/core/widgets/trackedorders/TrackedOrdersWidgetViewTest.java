package com.github.lutzluca.btrbz.core.widgets.trackedorders;

import com.github.lutzluca.btrbz.core.widgets.data.BazaarWidgetViewData;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class TrackedOrdersWidgetViewTest {
    @Test
    void progressFillKeepsTheRowWidthStableAndClampsItsFraction() {
        Assertions.assertEquals(50, BazaarTrackedOrderRowComponent.progressFillWidth(200, 0.25));
        Assertions.assertEquals(0, BazaarTrackedOrderRowComponent.progressFillWidth(200, -1));
        Assertions.assertEquals(200, BazaarTrackedOrderRowComponent.progressFillWidth(200, 2));
    }

    @Test
    void placesTheFilledCountInTheHeaderStatus() {
        var data = new BazaarWidgetViewData.OrdersData(List.of(), 3);

        Assertions.assertEquals("2 active, 3 filled", TrackedOrdersWidgetView.headerStatus(data, 2));
    }
}
