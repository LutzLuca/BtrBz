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
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetDisplayOptions;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetTooltips;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

final class DailyLimitWidgetView implements WidgetView<DailyLimitWidgetData.Snapshot, DailyLimitWidgetConfig, Void> {
    private final UiFlow root = UiFlow.vertical(
        UiSizing.fixed(DailyLimitWidgetDefinition.MINIMUM_CONTENT_WIDTH),
        UiSizing.content());

    private final UiLabel header = new UiLabel(Component.literal("Daily Limit"), UiTokens.colors().textPrimary());
    private final UiLabel value = new UiLabel(Component.empty(), UiTokens.colors().money());
    private final UiProgressBar progress = new UiProgressBar(4);

    private String displayedValue = "";

    DailyLimitWidgetView() {
        this.root.gap(3);
        this.root.horizontalAlignment(UiAlign.Horizontal.CENTER);

        this.root.child(this.header);
        this.root.child(this.value);

        this.root.tooltip(WidgetTooltips.wrapped(
            "Estimated from Bazaar transactions observed by the mod. Activity missed while data is unavailable "
                + "may not be included."));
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
        Component headerText;
        Component valueText;
        String display;
        if (!data.usageAvailable()) {
            headerText = Component.literal("Daily Limit").withStyle(UiStyles.heading());
            valueText = Component.literal("Profile unverified / " + number(data.limit(), config.numberStyle))
                .withStyle(UiStyles.muted());
            display = "unverified|" + number(data.limit(), config.numberStyle);
            this.header.text(headerText);
            this.value.text(valueText);
            this.progress.progress(0.0).fillColor(UiTokens.colors().textMuted());
            this.root.setChildren(List.of(this.header, this.value));
            this.root.tooltip(WidgetTooltips.wrapped(
                "Daily Bazaar usage is tracked separately per verified SkyBlock profile. "
                    + "Waiting for Hypixel to confirm your active profile."));
        } else {
            double fraction = data.limit() > 0 ? data.used() / (double) data.limit() : 0.0;
            int percent = (int) Math.round(fraction * 100.0);
            int barColor = percent >= 90
                ? UiTokens.colors().error()
                : percent >= 75 ? UiTokens.colors().warning() : UiTokens.colors().accent();
            int pctColor = percent >= 75 ? barColor : UiTokens.colors().textMuted();
            display = formattedValue(data, config.numberStyle) + "|" + percent;
            valueText = Component.literal(number(data.used(), config.numberStyle)).withStyle(UiStyles.money())
                .append(
                    Component.literal(" / " + number(data.limit(), config.numberStyle)).withStyle(UiStyles.muted()));
            headerText = Component.literal("Daily Limit ").withStyle(UiStyles.heading())
                .append(Component.literal("(" + percent + "%)").withStyle(UiStyles.color(pctColor)));
            this.header.text(headerText);
            this.value.text(valueText);
            this.progress.progress(fraction).fillColor(barColor);
            this.root.setChildren(config.showProgressBar
                ? List.of(this.header, this.value, this.progress)
                : List.of(this.header, this.value));
            this.root.tooltip(WidgetTooltips.wrapped(
                "Estimated from Bazaar transactions observed on this verified SkyBlock profile. "
                    + "Hypixel does not expose daily limit usage in-game or via keyless API, "
                    + "and Community Shop upgrades do not increase the cap."));
        }

        if (!display.equals(this.displayedValue)) {
            this.displayedValue = display;

            var font = Minecraft.getInstance().font;
            this.root.horizontalSizing(UiSizing.fixed(Math.max(
                DailyLimitWidgetDefinition.MINIMUM_CONTENT_WIDTH,
                Math.max(font.width(headerText), font.width(valueText)) + 4)));
        }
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
