package com.github.lutzluca.btrbz.core.alert;

import com.github.lutzluca.btrbz.core.ui.ProductSearchRow;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.kit.UiAlign;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiInsets;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitButton;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitSurfaces;
import com.github.lutzluca.btrbz.core.ui.kit.UiLabel;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.kit.UiWrappedLabel;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetTooltips;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.IndexedProduct;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.jetbrains.annotations.Nullable;

/** Renders the Inbox, Watching, and History alert lists and refreshes their live market quotes. */
final class AlertListView {
    private static final DateTimeFormatter CAPTURE_TIME = DateTimeFormatter
        .ofPattern("dd MMM, HH:mm", Locale.ENGLISH).withZone(ZoneId.systemDefault());

    private final BazaarData data;
    private final AlertManager manager;
    private final Predicate<String> canTradeOnBazaar;
    private final BooleanSupplier remoteBazaarAccess;
    private final Callbacks callbacks;
    private final UiFlow rows = UiFlow.vertical(UiSizing.fill(100), UiSizing.content()).gap(6);
    private final List<ActiveQuote> activeQuotes = new ArrayList<>();

    private int contentWidth;
    private @Nullable UUID armedDeleteId;
    private AlertScreen.Tab currentTab = AlertScreen.Tab.Active;

    AlertListView(
        BazaarData data,
        AlertManager manager,
        Predicate<String> canTradeOnBazaar,
        BooleanSupplier remoteBazaarAccess,
        Callbacks callbacks
    ) {
        this.data = data;
        this.manager = manager;
        this.canTradeOnBazaar = canTradeOnBazaar;
        this.remoteBazaarAccess = remoteBazaarAccess;
        this.callbacks = callbacks;
    }

    void clear() {
        this.rows.clearChildren();
        this.activeQuotes.clear();
        this.armedDeleteId = null;
    }

    void clearArmedDelete() {
        this.armedDeleteId = null;
    }

    boolean hasArmedDelete() {
        return this.armedDeleteId != null;
    }

    UiFlow mount(int contentWidth, AlertScreen.Tab tab) {
        this.contentWidth = contentWidth;
        this.refresh(tab);
        return this.rows;
    }

    void refresh(AlertScreen.Tab tab) {
        this.currentTab = tab;
        this.rows.clearChildren();
        this.activeQuotes.clear();
        if (tab == AlertScreen.Tab.Active) {
            for (var alert : this.manager.alerts()) {
                this.rows.child(this.activeAlertRow(alert));
            }
        } else {
            for (var entry : tab == AlertScreen.Tab.Inbox ? this.manager.inbox() : this.manager.history()) {
                this.rows.child(this.reachedAlertRow(entry));
            }
        }
        if (this.rows.children().isEmpty()) {
            this.rows.child(this.buildEmptyState(tab));
        }
        this.refreshActiveQuotes();
    }

    private UiFlow buildEmptyState(AlertScreen.Tab tab) {
        var colors = UiTokens.colors();
        var card = UiFlow.vertical(UiSizing.fill(100), UiSizing.content())
            .padding(UiInsets.both(12, 16))
            .gap(8)
            .horizontalAlignment(UiAlign.Horizontal.CENTER);
        card.surface(UiKitSurfaces.subtleCard());

        String headline = switch (tab) {
            case Inbox -> "No pending alerts";
            case Active -> "No active watches";
            default -> "No alert history yet";
        };
        String body = switch (tab) {
            case Inbox -> "Triggered price and liquidity alerts appear here until you dismiss them.";
            case Active -> "Create a price or liquidity watch to get notified when the Bazaar hits your target.";
            default -> "Dismissed alerts are archived here so you can review or re-watch them later.";
        };
        card.child(new UiLabel(Component.literal(headline).withStyle(UiStyles.heading()), colors.textPrimary()));
        card.child(new UiWrappedLabel(Component.literal(body), colors.textMuted()));

        var actions = UiFlow.row().gap(6);
        actions.horizontalSizing(UiSizing.content());
        if (tab == AlertScreen.Tab.Active || tab == AlertScreen.Tab.Inbox) {
            actions.child(UiKitButton.primary("Create alert", this.callbacks.onCreateAlert()));
        }
        if (tab == AlertScreen.Tab.Inbox && !this.manager.history().isEmpty()) {
            actions.child(UiKitButton.text("View history", this.callbacks.onOpenHistory()));
        }
        if (!actions.children().isEmpty()) {
            card.child(actions);
        }
        return card;
    }

    void refreshActiveQuotes() {
        for (var quote : this.activeQuotes) {
            var alert = quote.alert();
            var observation = this.manager.currentObservation(alert);
            if (observation.isEmpty()) {
                quote.label().text(Component.literal("Waiting for fresh market data.").withStyle(UiStyles.muted()));
                quote.label().tooltip((Component) null);
                continue;
            }
            boolean reached = alert.condition.isReached(observation.get());
            String state = quote.event() ? reached ? "Still met" : "No longer met" : reached ? "Target met" : "Now";
            if (!quote.event() && this.manager.awaitingDismissal(alert)) {
                state = "Paused until dismissed";
            } else if (!quote.event() && alert.waitingForReset()) {
                state = "Waiting for a new crossing";
            }
            var value = Component.literal(state + ": ").withStyle(UiStyles.heading())
                .append(AlertNotice.valueText(observation.get()));
            MutableComponent tooltip;
            switch (observation.get()) {
                case AlertCondition.Observation.Price price -> {
                    double difference = price.value() - ((AlertCondition.Price) alert.condition).price();
                    tooltip = value.copy();
                    if (difference != 0) {
                        tooltip.append(Component.literal(" (").withStyle(UiStyles.primary()))
                            .append(AlertNotice.coins(Math.abs(difference)))
                            .append(Component.literal(difference > 0 ? " above)" : " below)")
                                .withStyle(UiStyles.primary()));
                    }
                }
                case AlertCondition.Observation.Liquidity liquidity -> {
                    long difference = liquidity.quantity() - ((AlertCondition.Liquidity) alert.condition).quantity();
                    tooltip = value.copy().append(Component.literal(" (" + AlertNotice.items(Math.abs(difference))
                        + (difference < 0 ? " short)" : " extra)"))
                        .withStyle(UiStyles.primary()));
                }
            }
            quote.label().text(value);
            quote.label().tooltip(tooltip);
        }
    }

    private UiFlow activeAlertRow(Alert alert) {
        var product = this.data.refreshIndexedProduct(alert.product);
        var current = new UiLabel(Component.empty(), UiTokens.colors().textPrimary());
        this.activeQuotes.add(new ActiveQuote(alert, current, false));
        var meta = Component
            .literal(alert.lifecycle == AlertLifecycle.Repeat ? "Repeats after dismissal" : "One-time alert")
            .withStyle(UiStyles.muted());
        return this.alertRow(alert, product, Component.literal(alert.lifecycle.description()), meta, current,
            UiKitButton.text("Edit", () -> {
                this.armedDeleteId = null;
                this.callbacks.onEdit().accept(alert.id);
            }),
            this.deleteButton(alert.id, false));
    }

    private UiFlow reachedAlertRow(ReachedAlert entry) {
        var alert = entry.alert();
        var product = this.data.refreshIndexedProduct(alert.product);
        var observed = AlertNotice.from(entry, product).observation();
        UiLabel current = null;
        var buttons = new ArrayList<UiKitButton>();
        if (entry.pending()) {
            current = new UiLabel(Component.empty(), UiTokens.colors().textPrimary());
            this.activeQuotes.add(new ActiveQuote(alert, current, true));
            if (this.canTradeOnBazaar.test(product.productId())) {
                var openButton = UiKitButton.text("Open Bazaar",
                    () -> this.callbacks.onOpenBazaar().accept(product));
                if (!this.remoteBazaarAccess.getAsBoolean()) {
                    openButton.active(false);
                    openButton.tooltip(WidgetTooltips.wrapped(
                        "Requires an active Booster Cookie to open via /bz."));
                }
                buttons.add(openButton);
            }
            var done = UiKitButton.text("Dismiss", () -> this.callbacks.onDismiss().accept(entry.id()));
            done.tooltip(WidgetTooltips.wrapped(
                "Move to History and stop reminders. A repeating watch resumes."));
            buttons.add(done);
        } else if (this.manager.alerts().stream().noneMatch(active -> active.matches(alert))) {
            var again = UiKitButton.text("Watch again", () -> {
                this.armedDeleteId = null;
                this.callbacks.onWatchAgain().accept(entry.id());
            });
            again.tooltip(Component.literal("Create a new alert with this saved condition."));
            buttons.add(again);
        }
        if (!entry.pending()) {
            buttons.add(this.deleteButton(entry.id(), true));
        }
        var details = Component.literal("Triggered " + captureTime(entry.reachedAt()) + "\n").append(observed);
        if (!entry.pending()) {
            details.append("\nDismissed " + captureTime(entry.dismissedAt()));
        }
        var meta = entry.pending()
            ? null
            : Component.literal("Triggered " + captureTime(entry.reachedAt())).withStyle(UiStyles.muted());
        return this.alertRow(alert, product, details, meta, current, buttons.toArray(UiKitButton[]::new));
    }

    private UiKitButton deleteButton(UUID id, boolean history) {
        boolean armed = id.equals(this.armedDeleteId);
        var button = UiKitButton.text(
            armed
                ? Component.literal("Confirm").withStyle(UiStyles.color(UiTokens.colors().error()))
                : Component.literal("Delete"),
            _ -> {
                if (!armed) {
                    this.armedDeleteId = id;
                    this.refresh(this.currentTab);
                    return;
                }
                this.armedDeleteId = null;
                this.callbacks.onDelete().accept(id, history);
            });
        button.tooltip(Component.literal(armed
            ? "Click again to permanently delete this alert"
            : "Delete this alert"));
        return button;
    }

    private UiFlow alertRow(
        Alert alert,
        IndexedProduct product,
        @Nullable Component details,
        @Nullable Component metaLine,
        @Nullable UiLabel current,
        UiKitButton... buttons
    ) {
        var card = UiFlow.vertical(UiSizing.fill(100), UiSizing.content())
            .padding(UiInsets.of(7))
            .gap(4);
        card.surface(UiKitSurfaces.raisedCard());

        int detailsWidth = this.contentWidth - 18;
        int actionWidth = 0;
        for (var button : buttons) {
            actionWidth += Minecraft.getInstance().font.width(button.message()) + 16;
        }
        actionWidth += Math.max(0, buttons.length - 1) * 6;
        var conditionText = AlertNotice.conditionText(alert.condition);
        boolean inlineActions = detailsWidth >= Minecraft.getInstance().font.width(conditionText) + actionWidth + 6;
        int textWidth = inlineActions ? detailsWidth - actionWidth - 6 : detailsWidth;

        card.child(new ProductSearchRow(this.data, product, detailsWidth, false, null));

        var lines = UiFlow.vertical(UiSizing.expand(100), UiSizing.content()).gap(3);
        var condition = new UiLabel(conditionText, UiTokens.colors().textPrimary()).maxWidth(textWidth);
        lines.child(condition);
        if (details != null) {
            condition.tooltip(WidgetTooltips.wrapped(List.of(details)));
        }
        if (current != null) {
            lines.child(current.maxWidth(textWidth));
        }
        if (metaLine != null) {
            lines.child(new UiLabel(metaLine, UiTokens.colors().textMuted()).maxWidth(textWidth));
        }

        var actions = UiFlow.row(buttons).gap(6);
        actions.horizontalSizing(UiSizing.content());
        if (inlineActions) {
            card.child(UiFlow.row(lines, actions).gap(6));
        } else {
            lines.horizontalSizing(UiSizing.fill(100));
            card.child(lines).child(actions);
        }
        return card;
    }

    private static String captureTime(long timestamp) {
        return CAPTURE_TIME.format(Instant.ofEpochMilli(timestamp));
    }

    record Callbacks(
        Consumer<UUID> onEdit,
        BiConsumer<UUID, Boolean> onDelete,
        Consumer<UUID> onDismiss,
        Consumer<UUID> onWatchAgain,
        Consumer<IndexedProduct> onOpenBazaar,
        Runnable onCreateAlert,
        Runnable onOpenHistory
    ) {}

    private record ActiveQuote(Alert alert, UiLabel label, boolean event) {}
}
