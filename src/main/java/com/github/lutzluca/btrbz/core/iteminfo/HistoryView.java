package com.github.lutzluca.btrbz.core.iteminfo;

import com.github.lutzluca.btrbz.Assets;
import com.github.lutzluca.btrbz.core.appearance.UiPalette;
import com.github.lutzluca.btrbz.core.iteminfo.charts.ChartScale;
import com.github.lutzluca.btrbz.core.iteminfo.charts.ChartSeriesLayout;
import com.github.lutzluca.btrbz.core.iteminfo.charts.LineChartComponent;
import com.github.lutzluca.btrbz.core.ui.TextRenderRevision;
import com.github.lutzluca.btrbz.core.ui.UiButton;
import com.github.lutzluca.btrbz.core.ui.UiComponents;
import com.github.lutzluca.btrbz.core.ui.UiLegendToggle;
import com.github.lutzluca.btrbz.core.ui.UiSegmentedControl;
import com.github.lutzluca.btrbz.core.ui.UiSegmentedControl.Segment;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.data.coflnet.HistoryPoint;
import io.wispforest.owo.ui.component.LabelComponent;
import io.wispforest.owo.ui.container.FlowLayout;
import io.wispforest.owo.ui.container.UIContainers;
import io.wispforest.owo.ui.core.Insets;
import io.wispforest.owo.ui.core.Sizing;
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
final class HistoryView extends FlowLayout {
    private static final int TOOLBAR_HEIGHT = 20;
    private static final int SUMMARY_HEIGHT = 12;
    private static final int VOLUME_BAR_HEIGHT = 16;
    private static final int VOLUME_BAR_TOP_GAP = 6;
    private static final int MIN_VOLUME_BODY_HEIGHT = 230;
    private static final int COMPACT_WIDTH = 430;

    private final ItemInfoConfig config;
    private final Runnable save;
    private final LineChartComponent.HoverState hover = new LineChartComponent.HoverState();
    private final LineChartComponent priceChart = new LineChartComponent(false, this.hover);
    private final LineChartComponent volumeChart = new LineChartComponent(true, this.hover);

    private final UiSegmentedControl<HistoryRange> rangeControl;
    private final UiLegendToggle buyToggle;
    private final UiLegendToggle sellToggle;
    private final UiButton volumeToggle;
    private final UiButton refreshButton;
    private final UiSegmentedControl<VolumeMetric> metricControl;
    private final FlowLayout toolbarSlot = UIContainers.verticalFlow(Sizing.fill(100), Sizing.content());
    private final FlowLayout volumeBar;
    private final FlowLayout chartStack = UIContainers.verticalFlow(Sizing.fill(100), Sizing.content());
    private final LabelComponent summary = UiComponents.label("", UiStyles.palette().textSecondary());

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
    private long syncedAppearanceRevision = -1;

    HistoryView(
        ItemInfoConfig config,
        Runnable save,
        Consumer<HistoryRange> onSelectRange,
        Runnable onRefresh
    ) {
        super(Sizing.fill(100), Sizing.fill(100), Algorithm.VERTICAL);
        this.config = Objects.requireNonNull(config, "config");
        this.save = Objects.requireNonNull(save, "save");
        this.gap(5);

        var rangeSegments = Arrays.stream(HistoryRange.values())
            .map(range -> Segment.of(range, range.label()))
            .toList();
        this.rangeControl = UiSegmentedControl.content(rangeSegments, config.range, range -> {
            this.config.range = range;
            this.save.run();
            onSelectRange.accept(range);
        });

        this.buyToggle = new UiLegendToggle("Buy orders", () -> UiStyles.palette().buy(), config.showBuyOrders,
            active -> {
                this.config.showBuyOrders = active;
                this.save.run();
                this.syncCharts();
            });
        this.sellToggle = new UiLegendToggle("Sell offers", () -> UiStyles.palette().sell(), config.showSellOffers,
            active -> {
                this.config.showSellOffers = active;
                this.save.run();
                this.syncCharts();
            });
        this.volumeToggle = UiButton.subtle("", () -> {
            this.config.showVolume = !this.config.showVolume;
            this.save.run();
            this.updateVolumeToggleText();
            this.syncCharts();
        });
        this.volumeToggle.tooltip(Component.literal("Toggle secondary volume plot"));
        this.updateVolumeToggleText();

        this.refreshButton = UiButton.subtleIcon(Assets.REDO_ICON, Component.literal("Refresh history"), onRefresh);

        this.toolbarSlot.gap(4);
        this.child(this.toolbarSlot);

        var metricSegments = Arrays.stream(VolumeMetric.values())
            .map(metric -> Segment.of(metric, metric.label(), Component.literal(metric.description())))
            .toList();
        this.metricControl = UiSegmentedControl.compact(metricSegments, config.volumeMetric, metric -> {
            this.config.volumeMetric = metric;
            this.save.run();
            this.syncCharts();
        });
        this.volumeBar = UiComponents.row(6, this.metricControl, UiComponents.spacer());

        this.chartStack.gap(3);
        this.child(this.chartStack);

        this.summary.horizontalSizing(Sizing.fill(100));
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
        boolean showVolume = this.config.showVolume
            && availableHeight - (toolbarHeight - TOOLBAR_HEIGHT) >= MIN_VOLUME_BODY_HEIGHT;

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

        this.toolbarSlot.clearChildren();
        if (compactToolbar) {
            this.toolbarSlot.child(UiComponents.row(4, this.rangeControl, UiComponents.spacer(), this.refreshButton));
            this.toolbarSlot.child(UiComponents.row(4,
                this.buyToggle, this.sellToggle, UiComponents.spacer(), this.volumeToggle));
        } else {
            this.toolbarSlot.child(UiComponents.row(4,
                this.rangeControl,
                UiComponents.spacer(),
                this.buyToggle,
                this.sellToggle,
                toolbarDivider(),
                this.volumeToggle,
                this.refreshButton));
        }

        int chartBudget = Math.max(24, availableHeight - toolbarHeight - SUMMARY_HEIGHT - 10);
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
            this.priceChart.verticalSizing(Sizing.fixed(priceHeight));
            this.volumeChart.timeAxisVisible(true);
            this.volumeChart.verticalSizing(Sizing.fixed(volumeHeight));
        } else {
            this.priceChart.timeAxisVisible(true);
            this.priceChart.verticalSizing(Sizing.fixed(chartBudget));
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
        long appearanceRevision = UiStyles.appearanceRevision();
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
            && this.syncedTextRevision == textRevision
            && this.syncedAppearanceRevision == appearanceRevision) {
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
        this.syncedAppearanceRevision = appearanceRevision;
        this.updateVolumeToggleText();

        this.priceChart.setData(points, query.start(), query.end(), cadence,
            this.config.showBuyOrders, this.config.showSellOffers, this.config.volumeMetric, emptyMessage);
        int gutter;
        if (this.mountedVolume) {
            this.volumeChart.setData(points, query.start(), query.end(), cadence,
                this.config.showBuyOrders, this.config.showSellOffers, this.config.volumeMetric, emptyMessage);
            gutter = Math.max(
                this.priceChart.naturalLeftGutter(Math.max(80, this.lastHeight * 2 / 3)),
                this.volumeChart.naturalLeftGutter(Math.max(50, this.lastHeight / 3)));
            this.priceChart.minLeftGutter(gutter);
            this.volumeChart.minLeftGutter(gutter);
            this.volumeBar.padding(Insets.of(VOLUME_BAR_TOP_GAP, 0, 0, gutter));
        } else {
            gutter = this.priceChart.naturalLeftGutter(Math.max(100, this.lastHeight));
            this.priceChart.minLeftGutter(0);
        }
        this.summary.margins(Insets.left(gutter));
        this.summary.maxWidth(Math.max(40, this.lastWidth - gutter));
        this.updateSummary(points, query.start(), query.end());
    }

    private void updateVolumeToggleText() {
        var palette = UiStyles.palette();
        var label = Component.literal("Volume")
            .withStyle(UiStyles.color(this.config.showVolume ? palette.textPrimary() : palette.textMuted()));
        this.volumeToggle.setMessage(label);
    }

    private void updateSummary(List<HistoryPoint> points, Instant start, Instant end) {
        var palette = UiStyles.palette();
        MutableComponent line = Component.empty();
        boolean appended = false;

        if (this.config.showBuyOrders) {
            var stats = ChartSeriesLayout.stats(points, start, end, HistoryPoint::buyOrderPrice);
            if (stats.isPresent()) {
                appendSideStats(line, "Buy orders", palette.buy(), stats.orElseThrow(),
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
                appendSideStats(line, "Sell offers", palette.sell(), stats.orElseThrow(),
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

    private static FlowLayout toolbarDivider() {
        var line = UIContainers.verticalFlow(Sizing.fixed(1), Sizing.fixed(12));
        line.margins(Insets.horizontal(2));
        line.surface((graphics, component) -> graphics.fill(
            component.x(), component.y(), component.x() + 1, component.y() + component.height(),
            UiPalette.alpha(UiStyles.palette().outline(), 0.45)));
        return line;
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
