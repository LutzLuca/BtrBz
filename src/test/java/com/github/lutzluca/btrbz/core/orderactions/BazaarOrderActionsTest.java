package com.github.lutzluca.btrbz.core.orderactions;

import com.github.lutzluca.btrbz.core.orderactions.BazaarOrderActions.OrderActionsConfig;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.OrderModels.OrderInfo;
import com.github.lutzluca.btrbz.data.OrderModels.OrderType;
import com.github.lutzluca.btrbz.data.ProductIdentity;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("BazaarOrderActions lifecycle")
final class BazaarOrderActionsTest {

    @Test
    void unclaimedOrdersClearRemainingAmountAndFilledCaptureComputesDifference() {
        var config = new OrderActionsConfig();
        var running = new AtomicBoolean(true);
        var actions = new BazaarOrderActions(new BazaarData(), () -> config, running::get, false);
        var product = ProductIdentity.fromRuntime("Enchanted Diamond", "ENCHANTED_DIAMOND", null);

        actions.observeAcceptedOrderClick(
            new OrderInfo.UnfilledOrderInfo(product, "Enchanted Diamond", OrderType.Sell, 100, 10.0, 25, 0, 0),
            null);
        Assertions.assertEquals(75, actions.remainingOrderAmount());

        // An order with unclaimed items/coins resets captured remaining state.
        actions.observeAcceptedOrderClick(
            new OrderInfo.UnfilledOrderInfo(product, "Enchanted Diamond", OrderType.Sell, 100, 10.0, 25, 10, 0),
            null);
        Assertions.assertNull(actions.remainingOrderAmount());

        // Disabled config ignores subsequent clicks.
        config.enabled = false;
        actions.observeAcceptedOrderClick(
            new OrderInfo.UnfilledOrderInfo(product, "Enchanted Diamond", OrderType.Sell, 50, 10.0, 10, 0, 0),
            null);
        Assertions.assertNull(actions.remainingOrderAmount());
    }

    @Test
    void cancelPendingActionsRetainsSessionFactsWhileResetSessionClearsEverything() {
        var config = new OrderActionsConfig();
        var running = new AtomicBoolean(true);
        var actions = new BazaarOrderActions(new BazaarData(), () -> config, running::get, false);
        var product = ProductIdentity.fromRuntime("Enchanted Diamond", "ENCHANTED_DIAMOND", null);

        actions.observeAcceptedOrderClick(
            new OrderInfo.UnfilledOrderInfo(product, "Enchanted Diamond", OrderType.Sell, 64, 10.0, 14, 0, 0),
            null);
        actions.setReopenBazaar();
        Assertions.assertTrue(actions.shouldReopenBazaar());
        Assertions.assertEquals(50, actions.remainingOrderAmount());

        // Hibernation cancels pending automation while keeping passive session facts.
        actions.cancelPendingActions();
        Assertions.assertFalse(actions.shouldReopenBazaar());
        Assertions.assertEquals(50, actions.remainingOrderAmount());

        // Full session reset clears both pending actions and session facts.
        actions.setReopenBazaar();
        actions.resetSession();
        Assertions.assertFalse(actions.shouldReopenBazaar());
        Assertions.assertNull(actions.remainingOrderAmount());

        // Inactive runtime does not arm reopen.
        running.set(false);
        actions.setReopenBazaar();
        Assertions.assertFalse(actions.shouldReopenBazaar());
    }
}
