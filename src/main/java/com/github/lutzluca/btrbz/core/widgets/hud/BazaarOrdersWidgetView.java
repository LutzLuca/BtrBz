package com.github.lutzluca.btrbz.core.widgets.hud;

import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.kit.UiAlign;
import com.github.lutzluca.btrbz.core.ui.kit.UiDivider;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiIconView;
import com.github.lutzluca.btrbz.core.ui.kit.UiInsets;
import com.github.lutzluca.btrbz.core.ui.kit.UiLabel;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.style.UiDrawableIcon;
import com.github.lutzluca.btrbz.core.ui.style.UiIcons;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.WidgetView;
import com.github.lutzluca.btrbz.core.widgets.data.BazaarWidgetViewData;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import com.github.lutzluca.btrbz.core.widgets.trackedorders.TrackedOrdersWidgetView;
import com.github.lutzluca.btrbz.core.widgets.ui.BazaarUi;
import com.github.lutzluca.btrbz.core.ui.kit.RetainedRows;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetLayoutTokens;
import com.github.lutzluca.btrbz.data.OrderModels.TrackedOrderId;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

public final class BazaarOrdersWidgetView
    implements WidgetView<BazaarWidgetViewData.OrdersData, BazaarOrdersWidgetConfig, Void> {
    private final UiFlow root = UiFlow.vertical(UiSizing.fixed(1), UiSizing.content());

    private final Detailed detailed = new Detailed();
    private final Counts counts = new Counts();
    private final UiDivider hintDivider = new UiDivider();
    private final UiLabel toggleHint = new UiLabel(Component.empty(), UiTokens.colors().textMuted());
    private final Supplier<Component> toggleKeyLabel;

    BazaarOrdersWidgetView(Supplier<Component> toggleKeyLabel) {
        this.toggleKeyLabel = toggleKeyLabel;
        this.root.gap(WidgetLayoutTokens.SECTION_GAP);
    }

    @Override
    public UiNode root() {
        return this.root;
    }

    @Override
    public void update(
        BazaarWidgetViewData.OrdersData data,
        BazaarOrdersWidgetConfig config,
        WidgetSession session,
        Consumer<Void> actions
    ) {
        this.root.horizontalSizing(UiSizing.fixed(config.contentWidth));

        var children = new ArrayList<UiNode>(2);
        if (config.mode == BazaarOrdersWidgetConfig.HudMode.StatusCounts) {
            this.counts.update(data, config.contentWidth);
            children.add(this.counts.root);
        } else {
            this.detailed.update(data, config);
            children.add(this.detailed.root);
        }

        if (config.showToggleHint()) {
            this.toggleHint.text(Component.translatable(
                "text.btrbz.bazaar_orders_hud_hint",
                this.toggleKeyLabel.get()));
            children.add(this.hintDivider);
            children.add(this.toggleHint);
        }

        this.root.setChildren(children);
    }

    private static final class Detailed {
        private final UiFlow root = UiFlow.vertical(UiSizing.fill(100), UiSizing.content());

        private final UiFlow header = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content());
        private final UiLabel title = new UiLabel(
            Component.literal("Bazaar Orders").withStyle(UiStyles.heading()),
            UiTokens.colors().textPrimary());
        private final UiLabel count = new UiLabel(Component.empty(), UiTokens.colors().textMuted());
        private final UiLabel empty = new UiLabel(Component.empty(), UiTokens.colors().textMuted());

        private final UiFlow rows = UiFlow.vertical(UiSizing.fill(100), UiSizing.content());
        private final RetainedRows<TrackedOrderId, BazaarHudOrderRowComponent> retainedRows = new RetainedRows<>();

        private final Overflow overflow = new Overflow();

        private Detailed() {
            this.root.gap(WidgetLayoutTokens.SECTION_GAP);
            this.header.verticalAlignment(UiAlign.Vertical.CENTER);
            this.header.child(this.title);
            this.header.child(BazaarUi.spacer());
            this.header.child(this.count);

            this.rows.gap(WidgetLayoutTokens.LIST_GAP);
        }

        private void update(BazaarWidgetViewData.OrdersData data, BazaarOrdersWidgetConfig config) {
            this.title.text(TrackedOrdersWidgetView.headerTitleComponent("Bazaar Orders", data.counts().total()));
            this.count.text(TrackedOrdersWidgetView.headerStatusComponent(data));
            this.empty.text(Component.literal(emptyText(data)));

            int visible = Math.min(config.supportedVisibleOrders(), data.orders().size());
            var orderedRows = this.retainedRows.reconcile(
                data.orders().subList(0, visible),
                BazaarWidgetViewData.Order::id,
                (order, _) -> new BazaarHudOrderRowComponent(order, config),
                (row, order, _) -> row.update(order, config));

            this.rows.setChildren(orderedRows);

            var children = new ArrayList<UiNode>(3);
            children.add(this.header);

            if (data.orders().isEmpty()) {
                children.add(this.empty);
                this.root.setChildren(children);
                return;
            }

            children.add(this.rows);

            if (data.orders().size() > visible) {
                this.overflow.update(data.orders().subList(visible, data.orders().size()));
                children.add(this.overflow.root);
            }
            this.root.setChildren(children);
        }
    }

    private static final class Counts {
        private final UiFlow root = UiFlow.vertical(UiSizing.fill(100), UiSizing.content());

        private final UiFlow header = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content());
        private final UiLabel active = new UiLabel(Component.empty(), UiTokens.colors().textMuted());
        private final UiLabel empty = new UiLabel(
            Component.literal("No active or filled orders"),
            UiTokens.colors().textMuted());

        private final UiFlow grid = UiFlow.vertical(UiSizing.fill(100), UiSizing.content());
        private final List<StatusSummary> summaries = new ArrayList<>();
        private final List<UiFlow> rows = List.of(
            UiFlow.horizontal(UiSizing.fill(100), UiSizing.fixed(9)),
            UiFlow.horizontal(UiSizing.fill(100), UiSizing.fixed(9)),
            UiFlow.horizontal(UiSizing.fill(100), UiSizing.fixed(9)));
        private final List<UiNode> rowSpacers = List.of(BazaarUi.spacer(), BazaarUi.spacer(), BazaarUi.spacer());

        private Counts() {
            this.root.gap(WidgetLayoutTokens.SECTION_GAP);
            this.header.verticalAlignment(UiAlign.Vertical.CENTER);
            this.header.child(new UiLabel(
                Component.literal("Bazaar Orders").withStyle(UiStyles.heading()),
                UiTokens.colors().textPrimary()));
            this.header.child(BazaarUi.spacer());
            this.header.child(this.active);

            this.grid.gap(WidgetLayoutTokens.LINE_GAP);

            for (int index = 0; index < 5; index++) {
                this.summaries.add(new StatusSummary());
            }

            for (var row : this.rows) {
                row.verticalAlignment(UiAlign.Vertical.CENTER);
            }
        }

        private void update(BazaarWidgetViewData.OrdersData data, int contentWidth) {
            this.active.text(Component.literal(data.counts().total() + " active"));

            var entries = visibleStatusEntries(data);
            int columnWidth = Math.max(1, (contentWidth - WidgetLayoutTokens.HEADER_GAP) / 2);

            for (int index = 0; index < entries.size(); index++) {
                this.summaries.get(index).update(entries.get(index), columnWidth);
            }

            var gridRows = new ArrayList<UiNode>(3);
            for (int index = 0; index < entries.size(); index += 2) {
                var row = this.rows.get(index / 2);
                var rowChildren = new ArrayList<UiNode>(3);
                rowChildren.add(this.summaries.get(index).root);
                rowChildren.add(this.rowSpacers.get(index / 2));
                if (index + 1 < entries.size()) {
                    rowChildren.add(this.summaries.get(index + 1).root);
                }
                row.setChildren(rowChildren);
                gridRows.add(row);
            }
            this.grid.setChildren(gridRows);

            this.root.setChildren(List.of(this.header, entries.isEmpty() ? this.empty : this.grid));
        }
    }

    private static final class StatusSummary {
        private final UiFlow root = UiFlow.horizontal(UiSizing.fixed(1), UiSizing.fixed(9));
        private final UiLabel label = new UiLabel(Component.empty(), UiTokens.colors().textPrimary());
        private final UiLabel count = new UiLabel(Component.empty(), UiTokens.colors().textPrimary());

        private StatusSummary() {
            this.root.verticalAlignment(UiAlign.Vertical.CENTER);
            this.root.child(this.label);
            this.root.child(BazaarUi.spacer());
            this.root.child(this.count);
        }

        private void update(StatusEntry entry, int width) {
            this.root.horizontalSizing(UiSizing.fixed(width));
            this.label.text(Component.literal(entry.label()).withStyle(ChatFormatting.BOLD));
            this.count.text(Component.literal(entry.count() + "x").withStyle(UiStyles.quantity()));
            this.label.color(entry.color());
            this.count.color(UiTokens.colors().textPrimary());
        }
    }

    private static final class Overflow {
        private final UiFlow root = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content());
        private final UiLabel more = new UiLabel(Component.empty(), UiTokens.colors().textMuted());
        private final List<StatusCount> statuses = List.of(
            new StatusCount(UiIcons.STATUS_UNDERCUT), new StatusCount(UiIcons.STATUS_MATCHED),
            new StatusCount(UiIcons.STATUS_BEST), new StatusCount(UiIcons.STATUS_UNKNOWN));

        private Overflow() {
            this.root.verticalAlignment(UiAlign.Vertical.CENTER);
            this.root.gap(6);
            this.more.margins(UiInsets.of(1, 0, 0, 0));
        }

        private void update(List<BazaarWidgetViewData.Order> orders) {
            long[] counts = new long[4];

            for (var order : orders) {
                switch (order.status()) {
                    case Undercut -> counts[0]++;
                    case Matched -> counts[1]++;
                    case Top -> counts[2]++;
                    case Unknown -> counts[3]++;
                }
            }

            this.more.text(Component.literal("+" + orders.size()).withStyle(UiStyles.quantity())
                .append(Component.literal(" more").withStyle(UiStyles.muted())));

            var children = new ArrayList<UiNode>(5);
            children.add(this.more);
            for (int index = 0; index < counts.length; index++) {
                if (counts[index] <= 0) {
                    continue;
                }
                this.statuses.get(index).update(counts[index]);
                children.add(this.statuses.get(index).root);
            }
            this.root.setChildren(children);
        }
    }

    private static final class StatusCount {
        private final UiFlow root = UiFlow.horizontal(UiSizing.content(), UiSizing.content());
        private final UiLabel count = new UiLabel(Component.empty(), UiTokens.colors().textSecondary());

        private StatusCount(UiDrawableIcon icon) {
            this.root.verticalAlignment(UiAlign.Vertical.CENTER);
            this.root.gap(3);
            this.count.margins(UiInsets.of(1, 0, 0, 0));
            this.root.child(UiIconView.of(icon, 9));
            this.root.child(this.count);
        }

        private void update(long value) {
            this.count.text(Component.literal(Long.toString(value)).withStyle(UiStyles.quantity()));
        }
    }

    public static String emptyText(BazaarWidgetViewData.OrdersData data) {
        return data.filledOrderCount() == 0 ? "No active or filled orders" : "No active orders";
    }

    public static List<StatusEntry> visibleStatusEntries(BazaarWidgetViewData.OrdersData data) {
        var counts = data.counts();
        var entries = new ArrayList<StatusEntry>();
        addStatusEntry(entries, "Undercut", counts.undercut(), UiStyles.palette().undercut());
        addStatusEntry(entries, "Matched", counts.matched(), UiStyles.palette().matched());
        addStatusEntry(entries, "Best", counts.top(), UiStyles.palette().best());
        addStatusEntry(entries, "Filled", data.filledOrderCount(), UiStyles.palette().filled());
        addStatusEntry(entries, "Unknown", counts.unknown(), UiStyles.palette().unknown());
        return List.copyOf(entries);
    }

    private static void addStatusEntry(List<StatusEntry> entries, String label, int count, int color) {
        if (count > 0) {
            entries.add(new StatusEntry(label, count, color));
        }
    }

    public record StatusEntry(String label, int count, int color) {}
}
