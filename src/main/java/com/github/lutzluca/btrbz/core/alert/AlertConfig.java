package com.github.lutzluca.btrbz.core.alert;

import com.github.lutzluca.btrbz.core.config.ConfigUi;
import com.github.lutzluca.btrbz.core.config.ConfigImages;
import com.github.lutzluca.btrbz.core.config.OptionGrouping;
import dev.isxander.yacl3.api.ButtonOption;
import dev.isxander.yacl3.api.Option;
import dev.isxander.yacl3.api.OptionGroup;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public final class AlertConfig {

    public boolean enabled = true;
    public boolean toastOnAlert = true;
    public boolean detailedAlertToasts;
    public boolean alsoSendChatMessage;
    public boolean remindPending = true;
    public List<Alert> alerts = new ArrayList<>();
    public List<ReachedAlert> reachedAlerts = new ArrayList<>();

    public Option.Builder<Boolean> createEnabledOption() {
        return Option
            .<Boolean>createBuilder()
            .name(Component.literal("Enable Alerts"))
            .description(ConfigUi.createDescription(() -> ConfigUi.paragraphs(
                ConfigUi.text(
                    "Watch saved price and liquidity targets and notify you when one is reached."),
                ConfigUi.note(
                    "If a target is already reached when you turn alerts back on, its alert may fire immediately."))))
            .binding(true, () -> this.enabled, val -> this.enabled = val)
            .controller(ConfigUi::createBooleanController);
    }

    public Option.Builder<Boolean> createToastOnAlertOption() {
        return Option
            .<Boolean>createBuilder()
            .name(Component.literal("Show Alert Toasts"))
            .description(ConfigUi.createDescription(
                "Show a toast when an alert reaches its target, plus reminders for undismissed alerts. "
                    + "Dismiss alerts in the widget or Inbox."))
            .binding(true, () -> this.toastOnAlert, val -> this.toastOnAlert = val)
            .controller(ConfigUi::createBooleanController);
    }

    public Option.Builder<Boolean> createDetailedAlertToastsOption() {
        return Option.<Boolean>createBuilder()
            .name(Component.literal("Detailed Alert Toasts"))
            .description(ConfigUi.createDescription(() -> ConfigUi.paragraphs(
                ConfigUi.text("Include the saved target and the price or available quantity that triggered the alert."),
                ConfigUi.example("Liquidity target reached\nDiamond\n"
                    + "Instant sell 1,200 items at ≥ 4 coins\nTriggered with 1,500 items available"),
                ConfigUi.text("Turn this off to show only the product "
                    + "and which target was reached."))))
            .binding(false, () -> this.detailedAlertToasts, value -> this.detailedAlertToasts = value)
            .controller(ConfigUi::createBooleanController);
    }

    public Option.Builder<Boolean> createChatMessageOption() {
        return Option.<Boolean>createBuilder()
            .name(Component.literal("Chat Notifications"))
            .description(ConfigUi.createDescription(
                "Send alert notifications and reminders to chat with clickable actions. "
                    + "Turn off both chat and toasts to use only the widget and Inbox."))
            .binding(false, () -> this.alsoSendChatMessage, value -> this.alsoSendChatMessage = value)
            .controller(ConfigUi::createBooleanController);
    }

    public Option.Builder<Boolean> createReminderOption() {
        return Option.<Boolean>createBuilder()
            .name(Component.literal("Remind About Pending Alerts"))
            .description(ConfigUi.createDescription(
                "Remind you of undismissed alerts when you return and every 10 minutes. "
                    + "Reminders appear in chat or as toasts, depending on your settings. "
                    + "New alerts still notify you when this is off."))
            .binding(true, () -> this.remindPending, value -> this.remindPending = value)
            .controller(ConfigUi::createBooleanController);
    }

    public OptionGroup createGroup(Consumer<Screen> openAlerts) {
        var toasts = new OptionGrouping(this.createToastOnAlertOption())
            .addOptions(this.createDetailedAlertToastsOption());
        var alerts = new OptionGrouping(this.createEnabledOption())
            .addSubgroups(toasts)
            .addOptions(this.createChatMessageOption(), this.createReminderOption());

        return OptionGroup.createBuilder()
            .name(Component.literal("Alerts"))
            .description(ConfigUi.createDescription(() -> ConfigUi.paragraphs(
                ConfigUi.text("Get an alert when a Bazaar price or available quantity hits your target."),
                ConfigUi.text("Price alerts compare Instant buy or Instant sell with your target. "
                    + "Instant buy is the lowest sell offer. Instant sell is the highest buy order. "
                    + "At or below and At or above include equality."),
                ConfigUi.note("Price alerts wait if that side of the market has no orders or no valid price."),
                ConfigUi.text("Use liquidity alerts to watch how many items you can buy or sell instantly."),
                ConfigUi.text("Choose Once or Repeat after dismissal for each alert. "
                    + "Undismissed alerts stay in your Inbox across reconnects. "
                    + "Dismiss an alert to move it to History and stop its reminders."),
                ConfigUi.note("Open /btrbz alert to create, edit, or remove alerts.")), ConfigImages.PriceAlert))
            .options(alerts.build())
            .option(ButtonOption.createBuilder()
                .name(Component.literal("Open Alerts"))
                .text(Component.literal("Open"))
                .description(
                    ConfigUi.createDescription("Search Bazaar products and manage price and liquidity alerts."))
                .action((screen, _) -> openAlerts.accept(screen))
                .build())
            .collapsed(true)
            .build();
    }
}
