package com.github.lutzluca.btrbz.core.widgets.presets;

import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.kit.UiAlign;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiKeyedList;
import com.github.lutzluca.btrbz.core.ui.kit.UiLabel;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.WidgetView;
import com.github.lutzluca.btrbz.core.widgets.presets.OrderPresetsWidgetDefinition.Action;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import com.github.lutzluca.btrbz.core.widgets.ui.BazaarOrderRowComponent;
import com.github.lutzluca.btrbz.core.widgets.ui.BazaarUi;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetLayoutTokens;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;

final class OrderPresetsWidgetView
    implements WidgetView<OrderPresetsWidgetData.Snapshot, OrderPresetsWidgetConfig, Action> {
    private static final int ROW_HEIGHT = 15;
    private static final int HEADER_HEIGHT = 13;

    private final UiFlow root = BazaarUi.panel(1);
    private final UiFlow header = UiFlow.horizontal(UiSizing.fill(100), UiSizing.fixed(HEADER_HEIGHT));
    private final UiKeyedList<String, BazaarOrderRowComponent.BazaarRow, BazaarOrderRowComponent> list;

    OrderPresetsWidgetView() {
        this.list = new UiKeyedList<>(ROW_HEIGHT, WidgetLayoutTokens.LIST_GAP, true);
        this.root.gap(WidgetLayoutTokens.SECTION_GAP);

        this.header.verticalAlignment(UiAlign.Vertical.CENTER);
        this.header.child(new UiLabel(
            Component.literal("Presets").withStyle(UiStyles.heading()),
            UiTokens.colors().textPrimary()));

        this.root.child(this.header);
        this.root.child(this.list);
    }

    @Override
    public UiNode root() {
        return this.root;
    }

    @Override
    public void update(
        OrderPresetsWidgetData.Snapshot data,
        OrderPresetsWidgetConfig config,
        WidgetSession session,
        Consumer<Action> actions
    ) {
        this.root.horizontalSizing(UiSizing.fixed(config.contentWidth));

        var rows = new ArrayList<BazaarOrderRowComponent.BazaarRow>();

        for (var preset : data.presets()) {
            if (preset.preset() instanceof OrderPreset.Clipboard && !config.clipboard) {
                continue;
            }

            if (!preset.available() && !config.showDisabled) {
                continue;
            }

            List<Component> tooltip = !preset.tooltip().isBlank()
                ? List.of(Component.literal(preset.tooltip()))
                : List.of();

            Consumer<Boolean> click = preset.available()
                ? _ -> actions.accept(new Action.Apply(preset.preset()))
                : null;

            var labelStyle = presetStyle(preset);

            rows.add(new BazaarOrderRowComponent.BazaarRow(
                rowId(preset),
                Component.literal(preset.label()).withStyle(labelStyle),
                "",
                "",
                UiTokens.colors().textMuted(),
                0,
                tooltip,
                click,
                false,
                0));
        }

        int height = WidgetLayoutTokens.listViewportHeight(
            ROW_HEIGHT, Math.min(config.visibleRows, Math.max(1, rows.size())));
        boolean reserveScrollbarSpace = WidgetLayoutTokens.requiresScrollbar(ROW_HEIGHT, rows.size(), height);

        this.list.reconcile(
            rows,
            BazaarOrderRowComponent.BazaarRow::id,
            (row, _) -> new BazaarOrderRowComponent(this.list, row, true, ROW_HEIGHT, reserveScrollbarSpace),
            (row, item, _) -> row.update(item, true, ROW_HEIGHT, reserveScrollbarSpace),
            height,
            true);
    }

    private static Style presetStyle(OrderPresetsWidgetData.Preset preset) {
        if (!preset.available()) {
            return UiStyles.muted();
        }
        return switch (preset.preset()) {
            case OrderPreset.Maximum _ -> UiStyles.money();
            case OrderPreset.Clipboard _ -> UiStyles.action();
            case OrderPreset.Fixed _ -> UiStyles.quantity();
        };
    }

    private static String rowId(OrderPresetsWidgetData.Preset preset) {
        return switch (preset.preset()) {
            case OrderPreset.Maximum _ -> "maximum";
            case OrderPreset.Clipboard _ -> "clipboard";
            case OrderPreset.Fixed fixed -> "fixed-" + fixed.amount();
        };
    }
}
