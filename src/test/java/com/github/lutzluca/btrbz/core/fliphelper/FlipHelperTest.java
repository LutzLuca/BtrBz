package com.github.lutzluca.btrbz.core.fliphelper;

import com.github.lutzluca.btrbz.core.trackedorders.TrackedOrderManager;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.BazaarMessageDispatcher.BazaarMessage;
import com.github.lutzluca.btrbz.data.OrderModels.OrderInfo;
import com.github.lutzluca.btrbz.data.OrderModels.OrderType;
import com.github.lutzluca.btrbz.data.ProductIdentity;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class FlipHelperTest {
    @Test
    void pendingCancellationRetainsSelectionButWorkflowResetClearsIt() {
        var data = new BazaarData();
        var context = new FlipProductContext();
        var selected = ProductIdentity.fromRuntime("Test Product", "TEST", null);
        var submissions = new FlipSubmissionTracker();
        var orders = new TrackedOrderManager(data);
        var helper = new FlipHelper(data, context, submissions, orders);
        helper.onOrderClick(new OrderInfo.FilledOrderInfo(selected, "Test Product", OrderType.Buy,
            10, 100, 10, 10, 0));

        helper.cancelPendingFlip();

        Assertions.assertEquals(selected, context.getSelectedProduct().orElseThrow());

        helper.resetWorkflow();

        Assertions.assertTrue(context.getSelectedProduct().isEmpty());
    }

    @Test
    void handleFlippedAddsTrackedSellOrderOnlyWhenSubmissionWasRecorded() {
        var data = new BazaarData();
        var context = new FlipProductContext();
        var product = ProductIdentity.fromRuntime("Enchanted Diamond", "ENCHANTED_DIAMOND", null);
        var submissions = new FlipSubmissionTracker();
        var orders = new TrackedOrderManager(data);
        var helper = new FlipHelper(data, context, submissions, orders);

        // Unrecorded flip relies on later Bazaar Orders sync rather than inventing a price.
        helper.handleFlipped(new BazaarMessage.OrderFlipped(64, "Enchanted Diamond", 64_000.0));
        Assertions.assertTrue(orders.getTrackedOrders().isEmpty());

        submissions.recordSubmittedFlip(product, 999.9);
        helper.handleFlipped(new BazaarMessage.OrderFlipped(64, "Enchanted Diamond", 63_993.6));

        Assertions.assertEquals(1, orders.getTrackedOrders().size());
        var tracked = orders.getTrackedOrders().getFirst();
        Assertions.assertEquals(OrderType.Sell, tracked.type);
        Assertions.assertEquals(64, tracked.volume);
        Assertions.assertEquals(999.9, tracked.pricePerUnit);
        Assertions.assertEquals(product, tracked.product);
    }
}
