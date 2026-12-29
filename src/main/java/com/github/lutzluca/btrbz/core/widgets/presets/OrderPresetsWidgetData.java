package com.github.lutzluca.btrbz.core.widgets.presets;

import com.github.lutzluca.btrbz.cache.CacheDependencies;
import com.github.lutzluca.btrbz.core.config.ProfileConfig;
import com.github.lutzluca.btrbz.core.widgets.cache.WidgetDataSource;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetConfigHandle;
import com.github.lutzluca.btrbz.core.widgets.data.BazaarWidgetViewData;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.Nullable;

public final class OrderPresetsWidgetData implements WidgetDataSource<OrderPresetsWidgetData.Snapshot> {
    private final OrderPresetsComponent component;
    private final CacheDependencies dependencies;

    public OrderPresetsWidgetData(
        OrderPresetsComponent component,
        WidgetConfigHandle<OrderPresetsWidgetConfig> configHandle
    ) {
        this.component = component;
        this.dependencies = component.dataDependencies().and(
            CacheDependencies.of(configHandle.contentChanges()));
    }

    @Override
    public CacheDependencies cacheDependencies() {
        return this.dependencies;
    }

    @Override
    public boolean sessionSensitive() {
        return false;
    }

    @Override
    public Snapshot snapshot(WidgetSession session) {
        var currentState = this.component.currentState();
        var presets = this.component.presetsForState(currentState).stream().map(state -> {
            var preset = state.preset();
            String label = switch (preset) {
                case OrderPreset.Maximum _ -> "Max";
                case OrderPreset.Clipboard clipboard -> BazaarWidgetViewData.formatInt(clipboard.amount());
                case OrderPreset.Fixed fixed -> BazaarWidgetViewData.formatInt(fixed.amount());
            };

            String tooltip = switch (state) {
                case OrderPresetsComponent.PresetState.Available available -> switch (preset) {
                    case OrderPreset.Maximum _ ->
                        "Click to enter max (" + BazaarWidgetViewData.formatInt(available.resolvedVolume())
                            + " items)";
                    case OrderPreset.Clipboard clipboard ->
                        "Click to enter clipboard (" + BazaarWidgetViewData.formatInt(clipboard.amount()) + " items)";
                    case OrderPreset.Fixed fixed ->
                        "Click to enter " + BazaarWidgetViewData.formatInt(fixed.amount()) + " items";
                };
                case OrderPresetsComponent.PresetState.MaximumUnavailable _ -> "Reading order limit...";
                case OrderPresetsComponent.PresetState.PriceUnavailable _ -> "Price unavailable";
                case OrderPresetsComponent.PresetState.PurseUnavailable _ -> "Purse unavailable";
                case OrderPresetsComponent.PresetState.InsufficientCoins _ -> "Insufficient coins";
                case OrderPresetsComponent.PresetState.CannotAffordSingleItem unavailable ->
                    "Missing " + BazaarWidgetViewData.formatCompact(unavailable.missingCoins()) + " coins";
            };

            return new Preset(
                preset, label, tooltip, state instanceof OrderPresetsComponent.PresetState.Available);
        }).toList();

        return new Snapshot(
            presets,
            currentState.productId(),
            currentState.activeSetId(),
            currentState.activeSetName(),
            currentState.availableSets(),
            currentState.canAssign(),
            currentState.selectingSet(),
            currentState.scope());
    }

    public static Snapshot preview() {
        return new Snapshot(List.of(
            new Preset(new OrderPreset.Maximum(), "Max", "Click to enter max (1,280 items)", true),
            new Preset(new OrderPreset.Clipboard(320), "320", "Click to enter clipboard (320 items)", true),
            new Preset(new OrderPreset.Fixed(64), "64", "Click to enter 64 items", true),
            new Preset(new OrderPreset.Fixed(1024), "1,024", "Click to enter 1,024 items", true),
            new Preset(new OrderPreset.Fixed(71680), "71,680", "Insufficient coins", false)));
    }

    public record Preset(OrderPreset preset, String label, String tooltip, boolean available) {
        public Preset {
            Objects.requireNonNull(preset, "preset");
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(tooltip, "tooltip");
        }
    }

    public record Snapshot(
        List<Preset> presets,
        @Nullable String productId,
        @Nullable String activeSetId,
        String activeSetName,
        List<OrderPresetsComponent.SetOption> availableSets,
        boolean canAssign,
        boolean selectingSet,
        ProfileConfig.Scope scope
    ) {
        public Snapshot {
            presets = List.copyOf(presets);
            Objects.requireNonNull(activeSetName, "activeSetName");
            availableSets = List.copyOf(availableSets);
            Objects.requireNonNull(scope, "scope");
        }

        public Snapshot(List<Preset> presets) {
            this(
                presets,
                null,
                null,
                OrderPresetsData.DEFAULT_SET_NAME,
                List.of(new OrderPresetsComponent.SetOption(null, OrderPresetsData.DEFAULT_SET_NAME, List.of())),
                false,
                false,
                ProfileConfig.Scope.OutsideSkyBlock.INSTANCE);
        }
    }
}
