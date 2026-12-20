package com.github.lutzluca.btrbz.core.iteminfo;

import com.github.lutzluca.btrbz.core.iteminfo.charts.ChartScale;
import com.github.lutzluca.btrbz.core.iteminfo.charts.ChartSeriesLayout;
import com.github.lutzluca.btrbz.core.iteminfo.charts.LineChartComponent;
import com.github.lutzluca.btrbz.core.ui.TextRenderRevision;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.kit.UiDivider;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiInsets;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitButton;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitLegendToggle;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitSegmentedControl;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitSegmentedControl.Segment;
import com.github.lutzluca.btrbz.core.ui.kit.UiLabel;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.style.UiIcons;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.data.coflnet.HistoryPoint;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.jetbrains.annotations.Nullable;

/** Chart-first History tab with compact controls, enclosing axes, and aligned inline summary. */
final class HistoryView extends UiFlow {
    private static final int TOOLBAR_HEIGHT = 20;
    private static final int SUMMARY_HEIGHT = 12;
    private static final int VOLUME_BAR_HEIGHT = 16;
    private static final int VOLUME_BAR_TOP_GAP = 6;
    private static final int MIN_PRICE_CHART_HEIGHT = 72;
    private static final int MIN_VOLUME_BODY_HEIGHT = 230;
    private static final int COMPACT_WIDTH = 430;

    private final ItemInfoConfig config;
    private final Runnable save;
    private final LineChartComponent.HoverState hover = new LineChartComponent.HoverState();
    private final LineChartComponent priceChart = new LineChartComponent(false, this.hover);
    private final LineChartComponent volumeChart = new LineChartComponent(true, this.hover);

    private final UiKitSegmentedControl<HistoryRange> rangeControl;
    private final UiKitLegendToggle buyToggle;
    private final UiKitLegendToggle sellToggle;
    private final UiKitButton volumeToggle;
    private final UiKitButton refreshButton;
    private final UiKitSegmentedControl<VolumeMetric> metricControl;
    private final UiFlow toolbarSlot = UiFlow.vertical(UiSizing.fill(), UiSizing.content());
    private final UiFlow volumeBar;
    private final UiFlow chartStack = UiFlow.vertical(UiSizing.fill(), UiSizing.content());
    private final UiLabel summary = new UiLabel(Component.empty(), UiTokens.colors().textSecondary());

    private @Nullable ItemInfoSession.Data lastData;
    private int lastWidth = -1;
    private int lastHeight = -1;
    private boolean lastCompactToolbar;
    private boolean lastVolumeVisible;
    private boolean mountedVolume;
    private @Nullable List<HistoryPoint> syncedPoints;
    private @Nullable Instant syncedStart;
    private @Nullable Instant syncedEnd;
    private @Nullable Duration syncedCadence;
    private boolean syncedBuy;
    private boolean syncedSell;
    private @Nullable VolumeMetric syncedMetric;
    private @Nullable String syncedEmptyMessage;
    private boolean syncedMountedVolume;
    private int syncedWidth = -1;
    private int syncedHeight = -1;
    private long syncedTextRevision = -1;

    HistoryView(
        ItemInfoConfig config,
        Runnable save,
        Consumer<HistoryRange> onSelectRange,
        Runnable onRefresh
    ) {
        super(Axis.VERTICAL, UiSizing.fill(), UiSizing.content());
        this.config = Objects.requireNonNull(config, "config");
        this.save = Objects.requireNonNull(save, "save");
        this.gap(5);

        var rangeSegments = Arrays.stream(HistoryRange.values())
            .map(range -> Segment.of(range, range.label()))
            .toList();
        this.rangeControl = UiKitSegmentedControl.content(rangeSegments, config.range, range -> {
            this.config.range = range;
            this.save.run();
            onSelectRange.accept(range);
        });

        var colors = UiTokens.colors();
        this.buyToggle = new UiKitLegendToggle("Buy orders", colors::buyOrder, config.showBuyOrders,
            active -> {
                this.config.showBuyOrders = active;
                this.save.run();
                this.syncCharts();
            });
        this.sellToggle = new UiKitLegendToggle("Sell offers", colors::sellOffer, config.showSellOffers,
            active -> {
                this.config.showSellOffers = active;
                this.save.run();
                this.syncCharts();
            });
        this.volumeToggle = UiKitButton.subtle("", () -> {
            this.config.showVolume = !this.config.showVolume;
            this.save.run();
            this.updateVolumeToggleText();
            this.syncCharts();
        });
        this.volumeToggle.tooltip(Component.literal("Toggle secondary volume plot"));
        this.updateVolumeToggleText();

        this.refreshButton = UiKitButton.subtleIcon(
            UiIcons.REFRESH, 10, Component.literal("Refresh history"), onRefresh);

        this.toolbarSlot.gap(4);
        this.child(this.toolbarSlot);

        var metricSegments = Arrays.stream(VolumeMetric.values())
            .map(metric -> Segment.of(metric, metric.label(), Component.literal(metric.description())))
            .toList();
        this.metricControl = UiKitSegmentedControl.compact(metricSegments, config.volumeMetric, metric -> {
            this.config.volumeMetric = metric;
            this.save.run();
            this.syncCharts();
        });
        this.volumeBar = UiFlow.row(this.metricControl);

        this.chartStack.gap(3);
        this.child(this.chartStack);

        this.summary.sizing(UiSizing.fill(), UiSizing.fixed(SUMMARY_HEIGHT));
        this.child(this.summary);
        this.lastVolumeVisible = !config.showVolume;
    }

    void update(ItemInfoSession.Data data, int availableWidth, int availableHeight) {
        this.lastData = data;
        this.rangeControl.select(data.range());
        this.refreshButton.active(data.product() != null
            && data.product().bazaarProductId().isPresent()
            && !data.history().updating());
        this.applyLayout(availableWidth, availableHeight);
        this.syncCharts();
    }

    private void applyLayout(int availableWidth, int availableHeight) {
        boolean compactToolbar = availableWidth < COMPACT_WIDTH;
        int toolbarHeight = compactToolbar ? TOOLBAR_HEIGHT * 2 + 4 : TOOLBAR_HEIGHT;
        boolean volumeSpaceAvailable = availableHeight - (toolbarHeight - TOOLBAR_HEIGHT) >= MIN_VOLUME_BODY_HEIGHT;
        boolean showVolume = this.config.showVolume && volumeSpaceAvailable;

        if (this.lastWidth == availableWidth
            && this.lastHeight == availableHeight
            && this.lastCompactToolbar == compactToolbar
            && this.lastVolumeVisible == showVolume
            && !this.chartStack.children().isEmpty()
            && !this.toolbarSlot.children().isEmpty()) {
            return;
        }
        this.lastWidth = availableWidth;
        this.lastHeight = availableHeight;
        this.lastCompactToolbar = compactToolbar;
        this.lastVolumeVisible = showVolume;
        this.hover.clearAll();

        this.volumeToggle.active(volumeSpaceAvailable);
        this.volumeToggle.tooltip(Component.literal(volumeSpaceAvailable
            ? "Toggle secondary volume plot"
            : "Increase window height to show volume plot"));

        this.toolbarSlot.clearChildren();
        if (compactToolbar) {
            this.toolbarSlot.child(UiFlow.row(this.rangeControl, UiFlow.spacer(), this.refreshButton).gap(4));
            this.toolbarSlot.child(UiFlow.row(
                this.buyToggle, this.sellToggle, UiFlow.spacer(), this.volumeToggle).gap(4));
        } else {
            var divider = new UiDivider()
                .sizing(UiSizing.fixed(1), UiSizing.fixed(12))
                .margins(UiInsets.both(2, 0));
            this.toolbarSlot.child(UiFlow.row(
                this.rangeControl,
                UiFlow.spacer(),
                this.buyToggle,
                this.sellToggle,
                divider,
                this.volumeToggle,
                this.refreshButton).gap(4));
        }

        int chartBudget = Math.max(MIN_PRICE_CHART_HEIGHT, availableHeight - toolbarHeight - SUMMARY_HEIGHT - 10);
        if (showVolume != this.mountedVolume || this.chartStack.children().isEmpty()) {
            this.chartStack.clearChildren();
            this.chartStack.child(this.priceChart);
            if (showVolume) {
                this.chartStack.child(this.volumeBar);
                this.chartStack.child(this.volumeChart);
            }
            this.mountedVolume = showVolume;
        }

        if (showVolume) {
            int remaining = Math.max(108, chartBudget - VOLUME_BAR_HEIGHT - VOLUME_BAR_TOP_GAP - 6);
            int volumeHeight = Math.clamp(remaining * 30 / 100, 52, 74);
            int priceHeight = Math.max(72, remaining - volumeHeight);
            this.priceChart.timeAxisVisible(false);
            this.priceChart.verticalSizing(UiSizing.fixed(priceHeight));
            this.volumeChart.timeAxisVisible(true);
            this.volumeChart.verticalSizing(UiSizing.fixed(volumeHeight));
        } else {
            this.priceChart.timeAxisVisible(true);
            this.priceChart.verticalSizing(UiSizing.fixed(chartBudget));
        }
    }

    private void syncCharts() {
        var data = this.lastData;
        if (data == null) {
            return;
        }
        if (this.lastWidth > 0 && this.lastHeight > 0) {
            this.applyLayout(this.lastWidth, this.lastHeight);
        }
        var history = data.history();
        var response = history.value();
        var query = response != null && history.query() != null ? history.query() : data.query();
        var points = response == null ? List.<HistoryPoint>of() : response.points();
        var cadence = response == null ? null : response.source().cadence();
        String emptyMessage = resolveEmptyMessage(history, points);
        long textRevision = TextRenderRevision.current();
        if (Objects.equals(this.syncedPoints, points)
            && Objects.equals(this.syncedStart, query.start())
            && Objects.equals(this.syncedEnd, query.end())
            && Objects.equals(this.syncedCadence, cadence)
            && this.syncedBuy == this.config.showBuyOrders
            && this.syncedSell == this.config.showSellOffers
            && this.syncedMetric == this.config.volumeMetric
            && Objects.equals(this.syncedEmptyMessage, emptyMessage)
            && this.syncedMountedVolume == this.mountedVolume
            && this.syncedWidth == this.lastWidth
            && this.syncedHeight == this.lastHeight
            && this.syncedTextRevision == textRevision) {
            return;
        }
        this.syncedPoints = points;
        this.syncedStart = query.start();
        this.syncedEnd = query.end();
        this.syncedCadence = cadence;
        this.syncedBuy = this.config.showBuyOrders;
        this.syncedSell = this.config.showSellOffers;
        this.syncedMetric = this.config.volumeMetric;
        this.syncedEmptyMessage = emptyMessage;
        this.syncedMountedVolume = this.mountedVolume;
        this.syncedWidth = this.lastWidth;
        this.syncedHeight = this.lastHeight;
        this.syncedTextRevision = textRevision;
        this.updateVolumeToggleText();

        this.priceChart.setData(points, query.start(), query.end(), cadence,
            this.config.showBuyOrders, this.config.showSellOffers, this.config.volumeMetric, emptyMessage);
        int gutter;
        if (this.mountedVolume) {
            this.volumeChart.setData(points, query.start(), query.end(), cadence,
                this.config.showBuyOrders, this.config.showSellOffers, this.config.volumeMetric, emptyMessage);
            gutter = Math.max(
                this.priceChart.naturalLeftGutter(this.priceChart.verticalSizing().value()),
                this.volumeChart.naturalLeftGutter(this.volumeChart.verticalSizing().value()));
            this.priceChart.minLeftGutter(gutter);
            this.volumeChart.minLeftGutter(gutter);
            this.volumeBar.padding(UiInsets.of(VOLUME_BAR_TOP_GAP, 0, gutter, 0));
        } else {
            gutter = this.priceChart.naturalLeftGutter(this.priceChart.verticalSizing().value());
            this.priceChart.minLeftGutter(0);
        }
        this.summary.margins(UiInsets.of(0, 0, gutter, 0));
        this.updateSummary(points, query.start(), query.end());
    }

    private void updateVolumeToggleText() {
        var palette = UiTokens.colors();
        int color = !this.volumeToggle.active()
            ? palette.textDisabled()
            : this.config.showVolume ? palette.textPrimary() : palette.textMuted();
        var label = Component.literal("Volume").withStyle(UiStyles.color(color));
        this.volumeToggle.message(label);
    }

    private void updateSummary(List<HistoryPoint> points, Instant start, Instant end) {
        var palette = UiTokens.colors();
        MutableComponent line = Component.empty();
        boolean appended = false;

        if (this.config.showBuyOrders) {
            var stats = ChartSeriesLayout.stats(points, start, end, HistoryPoint::buyOrderPrice);
            if (stats.isPresent()) {
                appendSideStats(line, "Buy orders", palette.buyOrder(), stats.orElseThrow(),
                    palette.textSecondary(), palette.textMuted());
                appended = true;
            }
        }
        if (this.config.showSellOffers) {
            var stats = ChartSeriesLayout.stats(points, start, end, HistoryPoint::sellOfferPrice);
            if (stats.isPresent()) {
                if (appended) {
                    line.append(Component.literal("    ").withStyle(UiStyles.color(palette.textMuted())));
                }
                appendSideStats(line, "Sell offers", palette.sellOffer(), stats.orElseThrow(),
                    palette.textSecondary(), palette.textMuted());
                appended = true;
            }
        }
        if (!appended) {
            line = Component.literal("Range low / avg / high shown once samples load")
                .withStyle(UiStyles.color(palette.textMuted()));
        }
        this.summary.text(line);
    }

    private static void appendSideStats(
        MutableComponent target,
        String label,
        int labelColor,
        ChartSeriesLayout.RangeStats stats,
        int valueColor,
        int mutedColor
    ) {
        String delta = stats.percentChange() == null
            ? ""
            : String.format(Locale.ROOT, "  Δ %+.1f%%", stats.percentChange());
        target.append(Component.literal(label + " ").withStyle(UiStyles.color(labelColor)));
        target.append(Component.literal(
            ChartScale.formatCompactPrice(stats.low()) + "–" + ChartScale.formatCompactPrice(stats.high()))
            .withStyle(UiStyles.color(valueColor)));
        target.append(Component.literal(" avg " + ChartScale.formatCompactPrice(stats.average()) + delta)
            .withStyle(UiStyles.color(mutedColor)));
    }

    private static @Nullable String resolveEmptyMessage(
        ItemInfoSession.HistoryState history,
        List<HistoryPoint> points
    ) {
        if (!points.isEmpty()) {
            return null;
        }
        if (history.updating()) {
            return "Loading Coflnet history...";
        }
        if (history.failure() != null) {
            return "History unavailable. Click refresh to retry.";
        }
        return "No samples in this range";
    }
}
