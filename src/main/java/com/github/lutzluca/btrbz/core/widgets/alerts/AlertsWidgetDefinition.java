package com.github.lutzluca.btrbz.core.widgets.alerts;

import com.github.lutzluca.btrbz.cache.CacheToken;
import com.github.lutzluca.btrbz.core.alert.AlertManager;
import com.github.lutzluca.btrbz.core.widgets.WidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.WidgetId;
import com.github.lutzluca.btrbz.core.widgets.WidgetPreview;
import com.github.lutzluca.btrbz.core.widgets.cache.MemoizedWidgetDataSource;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetConfigHandle;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetPreviewSessions;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetSettingsPanel;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.screen.ScreenTracker.BazaarMenuType;
import com.github.lutzluca.btrbz.utils.GameUtils;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.resources.Identifier;

public final class AlertsWidgetDefinition {
    public static final WidgetId ID = WidgetId.of(Identifier.fromNamespaceAndPath("btrbz", "alerts"));

    private AlertsWidgetDefinition() {}

    public static WidgetDefinition<AlertsWidgetData.Snapshot, AlertsWidgetConfig, Action> create(
        AlertManager manager,
        BazaarData data,
        Supplier<AlertsWidgetConfig> configSupplier,
        Runnable save,
        Runnable openInbox
    ) {
        return create(manager, data, configSupplier, save, openInbox, _ -> true);
    }

    public static WidgetDefinition<AlertsWidgetData.Snapshot, AlertsWidgetConfig, Action> create(
        AlertManager manager,
        BazaarData data,
        Supplier<AlertsWidgetConfig> configSupplier,
        Runnable save,
        Runnable openInbox,
        Predicate<String> canTradeOnBazaar
    ) {
        return create(manager, data, configSupplier, save, openInbox, canTradeOnBazaar, () -> true);
    }

    public static WidgetDefinition<AlertsWidgetData.Snapshot, AlertsWidgetConfig, Action> create(
        AlertManager manager,
        BazaarData data,
        Supplier<AlertsWidgetConfig> configSupplier,
        Runnable save,
        Runnable openInbox,
        Predicate<String> canTradeOnBazaar,
        BooleanSupplier remoteBazaarAccess,
        CacheToken... extraDependencies
    ) {
        var config = new WidgetConfigHandle<>(ID, configSupplier, AlertsWidgetConfig::new,
            value -> value.frame, AlertsWidgetConfig::resetPreferences);
        return WidgetDefinition.<AlertsWidgetData.Snapshot, AlertsWidgetConfig, Action>builder(ID, "Alerts")
            .description("Show alerts that reached their target. Open the product in the Bazaar or dismiss the alert.")
            .config(config)
            .supports(AlertsWidgetDefinition::supportsSession)
            .visibility((snapshot, _, _) -> manager.enabled() && !snapshot.entries().isEmpty())
            .data(new MemoizedWidgetDataSource<>(
                new AlertsWidgetData(manager, data, canTradeOnBazaar, remoteBazaarAccess, extraDependencies)))
            .cachePrepared()
            .preview(() -> new WidgetPreview<>(AlertsWidgetData.preview(),
                WidgetPreviewSessions.container(BazaarMenuType.Item), "default"))
            .viewFactory(AlertsWidgetView::new)
            .actionHandler((action, current) -> {
                if (!supportsSession(current) || !manager.enabled()) {
                    return;
                }
                switch (action) {
                    case Action.Toggle _ -> {
                        config.mutate("alert panel toggled", value -> value.collapsed = !value.collapsed);
                        save.run();
                    }
                    case Action.Inbox _ -> openInbox.run();
                    case Action.Dismiss dismiss -> manager.dismiss(dismiss.id());
                    case Action.Open open -> {
                        if (!remoteBazaarAccess.getAsBoolean()) {
                            return;
                        }
                        manager.inbox().stream()
                            .filter(event -> event.id().equals(open.id())).findFirst().ifPresent(event -> {
                                String productId = event.alert().product.productId();
                                if (!canTradeOnBazaar.test(productId)) {
                                    return;
                                }
                                boolean alreadyOpen = current.inBazaarMenu(BazaarMenuType.Item)
                                    && current.product()
                                        .map(product -> product.productId().equals(productId))
                                        .orElse(false);
                                if (alreadyOpen) {
                                    return;
                                }
                                GameUtils.setScreen(null);
                                GameUtils
                                    .runCommand(
                                        "bz " + data.refreshIndexedProduct(event.alert().product).strippedName());
                            });
                    }
                }
            })
            .settingsPanel(binding -> {
                var panel = WidgetSettingsPanel.panel();
                WidgetSettingsPanel.integer(panel, "Widget width", binding, value -> value.contentWidth,
                    (value, width) -> value.contentWidth = width, 100, 240,
                    "Set the expanded widget width. Hover a shortened product name to read the full alert condition.");
                WidgetSettingsPanel.bool(panel, "Collapsed", binding, value -> value.collapsed,
                    (value, collapsed) -> value.collapsed = collapsed, "Show only the Alerts header and count.");
                return panel;
            })
            .minSize(40, 22)
            .build();
    }

    public static boolean supportsSession(WidgetSession session) {
        return session.showBazaarWidgets();
    }

    public sealed interface Action {
        record Toggle() implements Action {}

        record Inbox() implements Action {}

        record Dismiss(UUID id) implements Action {}

        record Open(UUID id) implements Action {}
    }
}
