package com.github.lutzluca.btrbz.core.widgets.trackedorders;

import com.github.lutzluca.btrbz.core.orderdisplay.OrderTooltipFormatter;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.kit.UiAlign;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiLabel;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.ScrollOffsetView;
import com.github.lutzluca.btrbz.core.widgets.WidgetView;
import com.github.lutzluca.btrbz.core.widgets.data.BazaarWidgetViewData;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import com.github.lutzluca.btrbz.core.widgets.ui.BazaarUi;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetLayoutTokens;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;

final class TrackedOrdersWidgetView implements
    WidgetView<BazaarWidgetViewData.OrdersData, TrackedOrdersWidgetConfig, TrackedOrdersAction>,
    ScrollOffsetView {
    private final UiFlow root = UiFlow.vertical(UiSizing.fixed(1), UiSizing.content());
    private final UiLabel status = new UiLabel(Component.empty(), UiTokens.colors().textMuted());

    private final BazaarTrackedOrderListComponent list = new BazaarTrackedOrderListComponent();

    TrackedOrdersWidgetView() {
        this.root.gap(WidgetLayoutTokens.SECTION_GAP);

        var header = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
            .verticalAlignment(UiAlign.Vertical.CENTER);

        header.child(new UiLabel(
            Component.literal("Tracked Orders").withStyle(UiStyles.heading()),
            UiTokens.colors().textPrimary()));
        header.child(BazaarUi.spacer());
        header.child(this.status);

        this.root.child(header);
        this.root.child(this.list);
    }

    @Override
    public UiNode root() {
        return this.root;
    }

    @Override
    public double scrollOffset() {
        return this.list.scrollOffset();
    }

    @Override
    public void scrollOffset(double offset) {
        this.list.scrollOffset(offset);
    }

    @Override
    public void update(
        BazaarWidgetViewData.OrdersData data,
        TrackedOrdersWidgetConfig config,
        WidgetSession session,
        Consumer<TrackedOrdersAction> actions
    ) {
        var sorted = TrackedOrdersWidget.sortedOrders(data.orders(), config.sort);

        this.root.horizontalSizing(UiSizing.fixed(config.contentWidth));
        this.status.text(Component.literal(TrackedOrdersWidget.headerStatus(data, sorted.size())));

        this.list.update(sorted, config, true, order -> OrderTooltipFormatter.format(order.tooltip()), actions);
    }
}
