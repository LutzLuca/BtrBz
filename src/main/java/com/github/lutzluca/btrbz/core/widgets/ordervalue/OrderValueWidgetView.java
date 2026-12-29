package com.github.lutzluca.btrbz.core.widgets.ordervalue;

import com.github.lutzluca.btrbz.core.appearance.UiColor;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.kit.UiAlign;
import com.github.lutzluca.btrbz.core.ui.kit.UiDivider;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiInsets;
import com.github.lutzluca.btrbz.core.ui.kit.UiLabel;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.WidgetView;
import com.github.lutzluca.btrbz.core.widgets.data.BazaarWidgetViewData;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import com.github.lutzluca.btrbz.core.widgets.ui.BazaarUi;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetChrome;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetTooltips;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

final class OrderValueWidgetView implements WidgetView<OrderValueWidgetData.Snapshot, OrderValueWidgetConfig, Void> {
    private final UiFlow root = UiFlow.vertical(UiSizing.fixed(1), UiSizing.content());
    private final UiFlow expandedHeader = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
        .verticalAlignment(UiAlign.Vertical.CENTER)
        .gap(WidgetChrome.COLLAPSE_TOGGLE_GAP);
    private final UiFlow collapsedHeader = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
        .verticalAlignment(UiAlign.Vertical.CENTER)
        .gap(WidgetChrome.COLLAPSE_TOGGLE_GAP);
    private final UiLabel collapsedTotal = new UiLabel(Component.empty(), UiTokens.colors().money());

    private final ValueLine buyLocked = new ValueLine("Buy Orders (Locked)", UiColor.Buy, false);
    private final ValueLine buyItems = new ValueLine("Buy Orders (Items)", UiColor.Buy, false);

    private final ValueLine sellClaimable = new ValueLine("Sell Offers (Claimable)", UiColor.Sell, false);
    private final ValueLine sellPending = new ValueLine("Sell Offers (Pending)", UiColor.Sell, false);

    private final UiDivider divider = new UiDivider();
    private final ValueLine total = new ValueLine("Estimated Worth", UiColor.TextPrimary, true);

    private List<UiNode> expandedChildren = List.of();
    private Runnable onToggleCollapse = () -> {};

    OrderValueWidgetView() {
        this.root.gap(4);
        this.divider.margins(UiInsets.both(0, 1));

        this.expandedHeader.child(WidgetChrome.collapseToggle("Bazaar Overview", () -> this.onToggleCollapse.run()));
        this.expandedHeader.child(new UiLabel(
            Component.literal("Bazaar Overview").withStyle(UiStyles.heading()),
            UiTokens.colors().textPrimary()));

        this.collapsedHeader.child(WidgetChrome.expandToggle("Bazaar Overview", () -> this.onToggleCollapse.run()));
        this.collapsedHeader.child(new UiLabel(
            Component.literal("Bazaar Overview").withStyle(UiStyles.heading()),
            UiTokens.colors().textPrimary()));
        this.collapsedHeader.child(BazaarUi.spacer());
        this.collapsedHeader.child(this.collapsedTotal);
        this.total.root.tooltip(WidgetTooltips.wrapped(
            "Estimated total across locked buy coins, unclaimed filled items and coins, and pending sell offers."));
    }

    @Override
    public UiNode root() {
        return this.root;
    }

    @Override
    public void update(
        OrderValueWidgetData.Snapshot data,
        OrderValueWidgetConfig config,
        WidgetSession session,
        Consumer<Void> actions
    ) {
        this.buyLocked.update(data.buyLocked());
        this.buyItems.update(data.buyItems());
        this.sellClaimable.update(data.sellClaimable());
        this.sellPending.update(data.sellPending());
        this.total.update(data.total());
        this.collapsedTotal.text(Component.literal(number(data.total())).withStyle(UiStyles.money()));

        this.root.horizontalSizing(UiSizing.fixed(config.contentWidth));

        var children = new ArrayList<UiNode>();
        children.add(this.expandedHeader);

        boolean hasBreakdown = false;
        if (config.display == OrderValueWidgetConfig.ValueDisplay.Detailed) {
            if (data.buyLocked() != 0) {
                children.add(this.buyLocked.root);
                hasBreakdown = true;
            }
            if (data.buyItems() != 0) {
                children.add(this.buyItems.root);
                hasBreakdown = true;
            }
            if (data.sellClaimable() != 0) {
                children.add(this.sellClaimable.root);
                hasBreakdown = true;
            }
            if (data.sellPending() != 0) {
                children.add(this.sellPending.root);
                hasBreakdown = true;
            }
        }

        if (hasBreakdown) {
            children.add(this.divider);
        }
        children.add(this.total.root);

        this.expandedChildren = List.copyOf(children);
    }

    @Override
    public void updateCollapsed(boolean collapsed, Runnable onToggleCollapse) {
        this.onToggleCollapse = onToggleCollapse;
        this.root.setChildren(collapsed ? List.of(this.collapsedHeader) : this.expandedChildren);
    }

    private static String number(long value) {
        return BazaarWidgetViewData.formatCompact((double) value);
    }

    private static final class ValueLine {
        private final UiFlow root = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content()).gap(6);
        private final UiLabel value;
        private final boolean emphasized;

        private ValueLine(String name, UiColor role, boolean emphasized) {
            this.emphasized = emphasized;
            var title = Component.literal(name);
            if (emphasized) {
                title.withStyle(ChatFormatting.BOLD);
            }
            this.root.child(new UiLabel(title, role.color(UiStyles.palette())));
            this.root.child(BazaarUi.spacer());

            this.value = new UiLabel(Component.empty(), UiTokens.colors().money());
            this.root.child(this.value);
        }

        private void update(long amount) {
            var amountPart = Component.literal(number(amount)).withStyle(UiStyles.money());
            if (this.emphasized) {
                amountPart.withStyle(ChatFormatting.BOLD);
                this.value.text(amountPart.append(Component.literal(" coins").withStyle(UiStyles.muted())));
                return;
            }
            this.value.text(amountPart);
        }
    }
}
