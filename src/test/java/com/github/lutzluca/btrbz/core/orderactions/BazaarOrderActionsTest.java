package com.github.lutzluca.btrbz.core.orderactions;

import com.github.lutzluca.btrbz.core.orderactions.BazaarOrderActions.CancelledOrderContext;
import com.github.lutzluca.btrbz.core.orderactions.BazaarOrderActions.OrderActionsConfig;
import com.github.lutzluca.btrbz.data.OrderModels.OrderInfo;
import com.github.lutzluca.btrbz.data.OrderModels.OrderType;
import com.github.lutzluca.btrbz.data.ProductIdentity;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.world.item.ItemStack;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("BazaarOrderActions lifecycle")
final class BazaarOrderActionsTest {

    private static BazaarOrderActions newActions(OrderActionsConfig config, AtomicBoolean running) {
        return new BazaarOrderActions(
            () -> config,
            running::get,
            (stack, product) -> new CancelledOrderContext(ItemStack.EMPTY, product),
            false);
    }

    @Test
    void unclaimedOrdersClearRemainingAmountAndFilledCaptureComputesDifference() {
        var config = new OrderActionsConfig();
        var running = new AtomicBoolean(true);
        var actions = newActions(config, running);
        var product = ProductIdentity.fromRuntime("Enchanted Diamond", "ENCHANTED_DIAMOND", null);

        actions.observeAcceptedOrderClick(
            new OrderInfo.UnfilledOrderInfo(product, "Enchanted Diamond", OrderType.Sell, 100, 10.0, 25, 0, 0),
            ItemStack.EMPTY);
        Assertions.assertEquals(75, actions.remainingOrderAmount());

        // An order with unclaimed items/coins resets captured remaining state.
        actions.observeAcceptedOrderClick(
            new OrderInfo.UnfilledOrderInfo(product, "Enchanted Diamond", OrderType.Sell, 100, 10.0, 25, 10, 0),
            ItemStack.EMPTY);
        Assertions.assertNull(actions.remainingOrderAmount());

        // Disabled config ignores subsequent clicks.
        config.enabled = false;
        actions.observeAcceptedOrderClick(
            new OrderInfo.UnfilledOrderInfo(product, "Enchanted Diamond", OrderType.Sell, 50, 10.0, 10, 0, 0),
            ItemStack.EMPTY);
        Assertions.assertNull(actions.remainingOrderAmount());
    }

    @Test
    void returnToBazaarRequiresOptInAndAnAcceptedConfirmationForEachClose() {
        var config = new OrderActionsConfig();
        var actions = newActions(config, new AtomicBoolean(true));

        actions.observeAcceptedConfirmation();
        Assertions.assertFalse(actions.consumePendingReopen());

        config.enabled = false; // Cancelled order actions are independent.
        config.reopenBazaar = true;
        Assertions.assertFalse(actions.consumePendingReopen());
        actions.observeAcceptedConfirmation();
        Assertions.assertTrue(actions.consumePendingReopen());
        Assertions.assertFalse(actions.consumePendingReopen());
    }

    @Test
    void disabledOrInactiveReopensCannotCarryOverToAnotherConfirmation() {
        var config = new OrderActionsConfig();
        config.reopenBazaar = true;
        var running = new AtomicBoolean(true);
        var actions = newActions(config, running);

        actions.observeAcceptedConfirmation();
        config.reopenBazaar = false;
        Assertions.assertFalse(actions.consumePendingReopen());
        config.reopenBazaar = true;
        Assertions.assertFalse(actions.consumePendingReopen());

        actions.observeAcceptedConfirmation();
        running.set(false);
        Assertions.assertFalse(actions.consumePendingReopen());
        actions.observeAcceptedConfirmation();
        running.set(true);
        Assertions.assertFalse(actions.consumePendingReopen());
    }

    @Test
    void suspensionCancelsOnlyPendingReopenAndResetClearsAllSessionState() {
        var config = new OrderActionsConfig();
        config.reopenBazaar = true;
        var running = new AtomicBoolean(true);
        var actions = newActions(config, running);
        var product = ProductIdentity.fromRuntime("Enchanted Diamond", "ENCHANTED_DIAMOND", null);

        actions.observeAcceptedOrderClick(
            new OrderInfo.UnfilledOrderInfo(product, "Enchanted Diamond", OrderType.Buy, 64, 10.0, 14, 0, 0),
            ItemStack.EMPTY);
        Assertions.assertEquals(50, actions.remainingOrderAmount());

        actions.onCancelOrderConfirmed(false, _ -> {});
        Assertions.assertNotNull(actions.activeReopenShortcut());

        actions.observeAcceptedConfirmation();
        actions.cancelPendingReopen();
        Assertions.assertFalse(actions.consumePendingReopen());
        Assertions.assertEquals(50, actions.remainingOrderAmount());
        Assertions.assertNotNull(actions.activeReopenShortcut());

        actions.observeAcceptedConfirmation();
        actions.resetSession();
        Assertions.assertFalse(actions.consumePendingReopen());
        Assertions.assertNull(actions.remainingOrderAmount());
        Assertions.assertNull(actions.activeReopenShortcut());
    }

    @Test
    void cancelledBuyOrderShortcutSurvivesOrderOptionsCloseAndRespectsClearOnClose() {
        var config = new OrderActionsConfig();
        var running = new AtomicBoolean(true);
        var actions = newActions(config, running);
        var product = ProductIdentity.fromRuntime("Enchanted Diamond", "ENCHANTED_DIAMOND", null);
        var copied = new AtomicInteger(-1);

        actions.observeAcceptedOrderClick(
            new OrderInfo.UnfilledOrderInfo(product, "Enchanted Diamond", OrderType.Buy, 128, 10.0, 28, 0, 0),
            ItemStack.EMPTY);
        Assertions.assertEquals(100, actions.remainingOrderAmount());
        Assertions.assertNull(actions.activeReopenShortcut());

        // Cancelling without copy promotes the reopen shortcut and retains remaining amount until OrderOptions closes.
        actions.onCancelOrderConfirmed(false, copied::set);
        Assertions.assertEquals(-1, copied.get());
        Assertions.assertEquals(100, actions.remainingOrderAmount());
        Assertions.assertNotNull(actions.activeReopenShortcut());
        Assertions.assertEquals(product, actions.activeReopenShortcut().product());

        // Closing OrderOptions clears remaining amount without losing the reopen shortcut.
        actions.onOrderOptionsClosed();
        Assertions.assertNull(actions.remainingOrderAmount());
        Assertions.assertNotNull(actions.activeReopenShortcut());

        // Closing Orders hides the shortcut when clearOnClose is enabled, but keeps it when disabled.
        actions.onOrdersClosed();
        Assertions.assertNull(actions.activeReopenShortcut());
        config.clearOnClose = false;
        Assertions.assertNotNull(actions.activeReopenShortcut());

        // Resetting session clears the shortcut completely.
        actions.resetSession();
        Assertions.assertNull(actions.activeReopenShortcut());
    }

    @Test
    void confirmCancelWithCopyCopiesRemainingAmountAndClearsOptionsContext() {
        var config = new OrderActionsConfig();
        var running = new AtomicBoolean(true);
        var actions = newActions(config, running);
        var product = ProductIdentity.fromRuntime("Enchanted Diamond", "ENCHANTED_DIAMOND", null);
        var copied = new AtomicInteger(-1);

        actions.observeAcceptedOrderClick(
            new OrderInfo.UnfilledOrderInfo(product, "Enchanted Diamond", OrderType.Buy, 64, 10.0, 14, 0, 0),
            ItemStack.EMPTY);
        actions.onCancelOrderConfirmed(true, copied::set);

        Assertions.assertEquals(50, copied.get());
        Assertions.assertNull(actions.remainingOrderAmount());
        Assertions.assertNotNull(actions.activeReopenShortcut());
    }

    @Test
    void inactiveRemoteAccessSuppressesReopenAndClearsPendingWhileKeepingCopyRemaining() {
        var config = new OrderActionsConfig();
        config.reopenBazaar = true;
        var running = new AtomicBoolean(true);
        var remoteAccess = new AtomicBoolean(true);
        var actions = new BazaarOrderActions(
            () -> config,
            running::get,
            remoteAccess::get,
            (stack, product) -> new CancelledOrderContext(ItemStack.EMPTY, product),
            false);
        var product = ProductIdentity.fromRuntime("Enchanted Diamond", "ENCHANTED_DIAMOND", null);
        var copied = new AtomicInteger(-1);

        actions.observeAcceptedConfirmation();
        remoteAccess.set(false);
        actions.onRemoteAccessChanged(false);
        Assertions.assertFalse(actions.consumePendingReopen());

        actions.observeAcceptedConfirmation();
        remoteAccess.set(true);
        Assertions.assertFalse(actions.consumePendingReopen(),
            "Confirmation observed while remote access was inactive must not arm a pending reopen");

        // Cancelling and copying remaining still works without a Booster Cookie.
        remoteAccess.set(false);
        actions.observeAcceptedOrderClick(
            new OrderInfo.UnfilledOrderInfo(product, "Enchanted Diamond", OrderType.Buy, 64, 10.0, 14, 0, 0),
            ItemStack.EMPTY);
        actions.onCancelOrderConfirmed(true, copied::set);
        Assertions.assertEquals(50, copied.get());
    }
}
