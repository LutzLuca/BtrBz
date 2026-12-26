package com.github.lutzluca.btrbz.core.widgets.presets;

import com.github.lutzluca.btrbz.core.config.ProfileConfig;
import com.github.lutzluca.btrbz.core.widgets.WidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.WidgetId;
import com.github.lutzluca.btrbz.core.widgets.WidgetPreview;
import com.github.lutzluca.btrbz.core.widgets.cache.MemoizedWidgetDataSource;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetConfigHandle;
import com.github.lutzluca.btrbz.core.widgets.presets.OrderPresetsWidgetData.Snapshot;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetPreviewSessions;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetLayoutTokens;
import com.github.lutzluca.btrbz.screen.ScreenTracker.BazaarMenuType;
import java.util.function.Supplier;
import net.minecraft.resources.Identifier;

public final class OrderPresetsWidgetDefinition {
    public static final WidgetId ID = WidgetId.of(Identifier.fromNamespaceAndPath("btrbz", "order_presets"));

    private OrderPresetsWidgetDefinition() {}

    public static WidgetDefinition<Snapshot, OrderPresetsWidgetConfig, Action> create(
        OrderPresetsComponent component,
        Supplier<OrderPresetsWidgetConfig> configSupplier,
        ProfileConfig profileConfig
    ) {
        var config = new WidgetConfigHandle<>(ID,
            configSupplier, OrderPresetsWidgetConfig::new,
            value -> value.frame, OrderPresetsWidgetConfig::resetPreferences);
        var data = new MemoizedWidgetDataSource<>(
            new OrderPresetsWidgetData(component, config));

        return WidgetDefinition.<Snapshot, OrderPresetsWidgetConfig, Action>builder(ID, "Presets")
            .description("Offers reusable quantity presets when choosing how many items to buy or sell.")
            .config(config)
            .supports(OrderPresetsWidgetDefinition::supportsSession)
            .data(data)
            .cachePrepared()
            .preview(() -> new WidgetPreview<>(OrderPresetsWidgetData.preview(),
                WidgetPreviewSessions.container(BazaarMenuType.BuyOrderSetupVolume), "default"))
            .viewFactory(OrderPresetsWidgetView::new)
            .actionHandler((action, current) -> {
                if (!canApply(current, component.inTransaction())) {
                    return;
                }
                switch (action) {
                    case Action.Apply apply -> component.apply(apply.preset());
                }
            })
            .settingsPanel(binding -> OrderPresetsWidgetSettings.create(binding, profileConfig))
            .placementProfile("default", "Container")
            .placementProfile("sign", "Sign")
            .minSize(WidgetLayoutTokens.panelWidth(40), 42)
            .build();
    }

    public static boolean supportsSession(WidgetSession session) {
        return session.inBazaarMenu(BazaarMenuType.BuyOrderSetupVolume)
            || (session.inSign() && session.previousBazaarMenu(BazaarMenuType.BuyOrderSetupVolume));
    }

    static boolean canApply(WidgetSession current, boolean inTransaction) {
        return current.inBazaarMenu(BazaarMenuType.BuyOrderSetupVolume)
            || (current.inSign()
                && current.previousBazaarMenu(BazaarMenuType.BuyOrderSetupVolume)
                && inTransaction);
    }

    public sealed interface Action permits Action.Apply {
        record Apply(OrderPreset preset) implements Action {}
    }
}
