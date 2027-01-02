package com.github.lutzluca.btrbz.core.widgets.dailylimit;

import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.kit.UiAlign;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiLabel;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiProgressBar;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.WidgetView;
import com.github.lutzluca.btrbz.core.widgets.data.BazaarWidgetViewData;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import com.github.lutzluca.btrbz.core.widgets.ui.BazaarUi;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetChrome;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetDisplayOptions;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetTooltips;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.network.chat.Component;

final class DailyLimitWidgetView implements WidgetView<DailyLimitWidgetData.Snapshot, DailyLimitWidgetConfig, Void> {
    private final UiFlow root = UiFlow.vertical(
        UiSizing.fixed(DailyLimitWidgetDefinition.MINIMUM_CONTENT_WIDTH),
        UiSizing.content());

    private final UiFlow expandedHeader = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
        .verticalAlignment(UiAlign.Vertical.CENTER)
        .gap(WidgetChrome.COLLAPSE_TOGGLE_GAP);
    private final UiLabel expandedTitle = new UiLabel(
        Component.literal("Daily Limit").withStyle(UiStyles.heading()),
        UiTokens.colors().textPrimary());
    private final UiLabel expandedPercent = new UiLabel(Component.empty(), UiTokens.colors().textMuted());

    private final UiFlow collapsedHeader = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
        .verticalAlignment(UiAlign.Vertical.CENTER)
        .gap(WidgetChrome.COLLAPSE_TOGGLE_GAP);
    private final UiLabel collapsedTitle = new UiLabel(
        Component.literal("Daily Limit").withStyle(UiStyles.heading()),
        UiTokens.colors().textPrimary());
    private final UiLabel collapsedPercent = new UiLabel(Component.empty(), UiTokens.colors().textMuted());

    private final UiLabel value = new UiLabel(Component.empty(), UiTokens.colors().money());
    private final UiProgressBar progress = new UiProgressBar(4);

    private List<UiNode> expandedChildren = List.of();
    private List<ClientTooltipComponent> estimateTooltip = List.of();
    private Runnable onToggleCollapse = () -> {};
    private String displayedValue = "";

    DailyLimitWidgetView() {
        this.root.gap(3);
        this.root.horizontalAlignment(UiAlign.Horizontal.LEFT);

        this.expandedHeader.child(WidgetChrome.collapseToggle("Daily Limit", () -> this.onToggleCollapse.run()));
        this.expandedHeader.child(this.expandedTitle);
        this.expandedHeader.child(BazaarUi.spacer());
        this.expandedHeader.child(this.expandedPercent);

        this.collapsedHeader.child(WidgetChrome.expandToggle("Daily Limit", () -> this.onToggleCollapse.run()));
        this.collapsedHeader.child(this.collapsedTitle);
        this.collapsedHeader.child(BazaarUi.spacer());
        this.collapsedHeader.child(this.collapsedPercent);

        this.expandedChildren = List.of(this.expandedHeader, this.value);
        this.estimateTooltip = WidgetTooltips.wrapped(
            "Estimated from Bazaar transactions observed by the mod. Activity missed while data is unavailable "
                + "may not be included.");

        this.root.setChildren(this.expandedChildren);
        this.root.tooltip(this.estimateTooltip);
    }

    @Override
    public UiNode root() {
        return this.root;
    }

    @Override
    public void update(
        DailyLimitWidgetData.Snapshot data,
        DailyLimitWidgetConfig config,
        WidgetSession session,
        Consumer<Void> actions
    ) {
        Component percentText;
        Component valueText;
        String display;
        if (!data.usageAvailable()) {
            percentText = Component.empty();
            valueText = Component.literal("Profile unverified / " + number(data.limit(), config.numberStyle))
                .withStyle(UiStyles.muted());
            display = "unverified|" + number(data.limit(), config.numberStyle);
            this.expandedPercent.text(percentText);
            this.collapsedPercent.text(percentText);
            this.value.text(valueText);
            this.progress.progress(0.0).fillColor(UiTokens.colors().textMuted());
            this.expandedChildren = List.of(this.expandedHeader, this.value);
            this.estimateTooltip = WidgetTooltips.wrapped(
                "Daily Bazaar usage is tracked separately per verified SkyBlock profile. "
                    + "Waiting for Hypixel to confirm your active profile.");
        } else {
            double fraction = data.limit() > 0 ? data.used() / (double) data.limit() : 0.0;
            boolean capped = data.limit() > 0 && data.used() >= data.limit();
            int rounded = (int) Math.round(fraction * 100.0);
            int percent = capped ? Math.max(100, rounded) : Math.min(99, rounded);
            var colors = UiTokens.colors();
            int barColor = percent >= 90
                ? colors.error()
                : percent >= 75 ? colors.sellOffer() : colors.textSecondary();
            int pctColor = percent >= 90
                ? colors.error()
                : percent >= 75 ? colors.sellOffer() : colors.textMuted();
            String badgeText = capped ? "CAP " + percent + "%" : percent + "%";
            percentText = Component.literal(badgeText).withStyle(
                percent >= 90 ? UiStyles.color(pctColor).withBold(true) : UiStyles.color(pctColor));
            display = formattedValue(data, config.numberStyle) + "|" + badgeText;
            valueText = Component.literal(number(data.used(), config.numberStyle)).withStyle(UiStyles.money())
                .append(
                    Component.literal(" / " + number(data.limit(), config.numberStyle)).withStyle(UiStyles.muted()));
            this.expandedPercent.text(percentText);
            this.collapsedPercent.text(percentText);
            this.value.text(valueText);
            this.progress.progress(fraction).fillColor(barColor);
            this.expandedChildren = config.showProgressBar
                ? List.of(this.expandedHeader, this.value, this.progress)
                : List.of(this.expandedHeader, this.value);
            this.estimateTooltip = WidgetTooltips.wrapped(
                "Estimated from Bazaar transactions observed on this verified SkyBlock profile. "
                    + "Hypixel does not expose daily limit usage in-game or via keyless API, "
                    + "and Community Shop upgrades do not increase the cap.");
        }

        if (!display.equals(this.displayedValue)) {
            this.displayedValue = display;

            var font = Minecraft.getInstance().font;
            int headerRowWidth = WidgetChrome.COLLAPSE_TOGGLE_RESERVATION
                + font.width(this.expandedTitle.text())
                + (percentText.getString().isEmpty() ? 0 : font.width(percentText) + 8);
            this.root.horizontalSizing(UiSizing.fixed(Math.max(
                DailyLimitWidgetDefinition.MINIMUM_CONTENT_WIDTH,
                Math.max(headerRowWidth, font.width(valueText) + 4))));
        }
        this.root.tooltip(this.estimateTooltip);
    }

    @Override
    public void updateCollapsed(boolean collapsed, Runnable onToggleCollapse) {
        this.onToggleCollapse = onToggleCollapse;
        this.root.setChildren(collapsed ? List.of(this.collapsedHeader) : this.expandedChildren);
        this.root.tooltip(this.estimateTooltip);
    }

    static String formattedValue(
        DailyLimitWidgetData.Snapshot data,
        WidgetDisplayOptions.NumberStyle style
    ) {
        return number(data.used(), style) + " / " + number(data.limit(), style);
    }

    private static String number(long value, WidgetDisplayOptions.NumberStyle style) {
        return style == WidgetDisplayOptions.NumberStyle.Compact
            ? BazaarWidgetViewData.formatCompact((double) value)
            : BazaarWidgetViewData.formatInt(value);
    }
}
