package com.github.lutzluca.btrbz.core.widgets.trackedorders;

import com.github.lutzluca.btrbz.core.widgets.data.BazaarWidgetViewData;
import com.github.lutzluca.btrbz.core.widgets.ui.BazaarOrderText;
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
    void formatsHeaderTitleAndOptionalFilledCount() {
        var data = new BazaarWidgetViewData.OrdersData(List.of(), 3);
        var noFilled = new BazaarWidgetViewData.OrdersData(List.of(), 0);

        Assertions.assertEquals("Tracked Orders (2)",
            BazaarOrderText.headerTitleComponent("Tracked Orders", 2).getString());
        Assertions.assertEquals("3 filled", BazaarOrderText.headerStatusComponent(data).getString());
        Assertions.assertEquals("", BazaarOrderText.headerStatusComponent(noFilled).getString());
    }
}
