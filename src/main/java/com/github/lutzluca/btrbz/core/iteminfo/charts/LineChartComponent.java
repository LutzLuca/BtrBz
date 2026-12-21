package com.github.lutzluca.btrbz.core.iteminfo.charts;

import com.github.lutzluca.btrbz.compat.mc.GuiCompat;
import com.github.lutzluca.btrbz.compat.mc.TextCompat;
import com.github.lutzluca.btrbz.core.appearance.UiPalette;
import com.github.lutzluca.btrbz.core.iteminfo.VolumeMetric;
import com.github.lutzluca.btrbz.core.ui.TextRenderRevision;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.data.coflnet.HistoryPoint;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;

/** Clean line-chart renderer backed by {@link ChartScale} and {@link ChartSeriesLayout}. */
public final class LineChartComponent extends UiNode {
    private static final int RIGHT_MARGIN = 4;
    private static final int TOP_MARGIN = 3;
    private static final int PLOT_PAD_X = 4;
    private static final int PLOT_PAD_Y = 7;
    private static final int TIME_AXIS_HEIGHT = 15;
    private static final int BOTTOM_WITHOUT_AXIS = 3;
    private static final int LABEL_GUTTER_GAP = 5;
    private static final int TICK_MARK_LENGTH = 2;

    private final boolean volume;
    private final HoverState hover;
    private final TextCompat.RetainedRow text = new TextCompat.RetainedRow();

    private List<HistoryPoint> points = List.of();
    private Instant windowStart = Instant.EPOCH;
    private Instant windowEnd = Instant.EPOCH.plusSeconds(1);
    private @Nullable Duration expectedCadence;
    private boolean showBuyOrders = true;
    private boolean showSellOffers = true;
    private VolumeMetric volumeMetric = VolumeMetric.MovingWeek;
    private boolean timeAxisVisible = true;
    private @Nullable String emptyMessage;
    private int minLeftGutter;

    private boolean layoutDirty = true;
    private int cachedWidth = -1;
    private int cachedHeight = -1;
    private long cachedTextRevision = -1;
    private long cachedMaxGapMillis = Long.MAX_VALUE;
    private int leftGutter = 34;
    private ChartScale.YAxis yAxis = ChartScale.yAxis(0, 1, 2, false);
    private List<RenderedTick> yTicks = List.of();
    private List<RenderedTimeTick> timeTicks = List.of();
    private GuiCompat.RectBatch chromeRects = GuiCompat.RectBatch.EMPTY;
    private GuiCompat.LineSegmentBatch segmentBatch = GuiCompat.LineSegmentBatch.EMPTY;
    private GuiCompat.RectBatch dotRects = GuiCompat.RectBatch.EMPTY;
    private List<RenderedGap> gaps = List.of();
    private boolean hasData;
    private @Nullable String cachedEmptyText;
    private long cachedEmptyRevision = -1;
    private FormattedCharSequence cachedEmptySequence = FormattedCharSequence.EMPTY;
    private int cachedEmptyWidth;

    private @Nullable HistoryPoint tooltipPoint;
    private @Nullable ChartSeriesLayout.Gap tooltipGap;
    private @Nullable VolumeMetric tooltipMetric;
    private boolean tooltipBuy;
    private boolean tooltipSell;
    private long tooltipTextRevision = -1;
    private List<ClientTooltipComponent> hoverTooltip = List.of();
    private @Nullable ChartSeriesLayout.Gap hoveredGap;

    public LineChartComponent(boolean volume, HoverState hover) {
        this.volume = volume;
        this.hover = Objects.requireNonNull(hover, "hover");
        this.sizing(UiSizing.fill(), UiSizing.fixed(160));
        this.cursor(CursorTypes.POINTING_HAND);
    }

    public void setData(
        List<HistoryPoint> points,
        Instant windowStart,
        Instant windowEnd,
        @Nullable Duration expectedCadence,
        boolean showBuyOrders,
        boolean showSellOffers,
        VolumeMetric volumeMetric,
        @Nullable String emptyMessage
    ) {
        Instant normalizedEnd = windowEnd.isAfter(windowStart) ? windowEnd : windowStart.plusSeconds(1);
        if (Objects.equals(this.points, points)
            && Objects.equals(this.windowStart, windowStart)
            && Objects.equals(this.windowEnd, normalizedEnd)
            && Objects.equals(this.expectedCadence, expectedCadence)
            && this.showBuyOrders == showBuyOrders
            && this.showSellOffers == showSellOffers
            && this.volumeMetric == volumeMetric
            && Objects.equals(this.emptyMessage, emptyMessage)) {
            return;
        }
        this.points = points;
        this.windowStart = windowStart;
        this.windowEnd = normalizedEnd;
        this.expectedCadence = expectedCadence;
        this.showBuyOrders = showBuyOrders;
        this.showSellOffers = showSellOffers;
        this.volumeMetric = volumeMetric;
        this.emptyMessage = emptyMessage;
        this.layoutDirty = true;
        this.hover.clear(this);
        this.hoveredGap = null;
    }

    public void timeAxisVisible(boolean visible) {
        if (this.timeAxisVisible != visible) {
            this.timeAxisVisible = visible;
            this.layoutDirty = true;
        }
    }

    public void minLeftGutter(int gutter) {
        if (this.minLeftGutter != gutter) {
            this.minLeftGutter = gutter;
            this.layoutDirty = true;
        }
    }

    public int naturalLeftGutter(int estimatedHeight) {
        var font = Minecraft.getInstance().font;
        var axis = this.computeAxis(Math.max(48, estimatedHeight));
        int maxLabel = 0;
        for (var tick : axis.ticks()) {
            maxLabel = Math.max(maxLabel, font.width(tick.label()));
        }
        return Math.max(26, maxLabel + LABEL_GUTTER_GAP + TICK_MARK_LENGTH);
    }

    public int leftGutter() {
        return this.leftGutter;
    }

    @Override
    public void update(float delta, int mouseX, int mouseY) {
        if (this.layoutDirty
            || this.cachedWidth != this.width
            || this.cachedHeight != this.height
            || this.cachedTextRevision != TextRenderRevision.current()) {
            this.rebuildGeometry();
        }

        if (this.isInsidePlot(mouseX, mouseY) && this.hasData) {
            Instant cursorTime = this.timeAtLocalX(mouseX - this.x);
            var picked = ChartSeriesLayout.pickVisible(
                this.points, cursorTime, this.cachedMaxGapMillis, this.isolatedPixelToleranceMillis(),
                this::hasVisibleValue);
            if (picked.isPresent()) {
                this.hover.set(this, picked.orElseThrow());
                this.hoveredGap = null;
            } else {
                this.hover.clear(this);
                this.hoveredGap = this.findHoveredGap(cursorTime);
            }
        } else {
            this.hover.clear(this);
            this.hoveredGap = null;
        }
    }

    @Override
    public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
        if (!this.visible) {
            return;
        }
        super.draw(graphics, mouseX, mouseY, partialTick, delta);
        var palette = UiTokens.colors();
        var font = Minecraft.getInstance().font;
        int plotLeft = this.x + this.leftGutter;
        int plotTop = this.y + TOP_MARGIN;
        int plotRight = this.x + this.width - RIGHT_MARGIN;
        int plotBottom = this.y + this.height - this.bottomMargin();
        int plotFill = UiPalette.blend(palette.surface(), palette.surfaceRaised(), 0.50);

        GuiCompat.drawRectBatch(graphics, this.chromeRects, this.x, this.y);

        this.text.begin();
        for (int i = 0, size = this.yTicks.size(); i < size; i++) {
            var tick = this.yTicks.get(i);
            int lineY = this.y + tick.y();
            this.text.draw(graphics, font, tick.label(),
                plotLeft - TICK_MARK_LENGTH - LABEL_GUTTER_GAP - tick.width(), lineY - 4,
                palette.textSecondary(), false);
        }

        if (this.timeAxisVisible) {
            for (int i = 0, size = this.timeTicks.size(); i < size; i++) {
                var tick = this.timeTicks.get(i);
                if (tick.label() != null) {
                    this.text.draw(graphics, font, tick.label(),
                        this.x + tick.labelX(), plotBottom + 4, palette.textMuted(), false);
                }
            }
        }

        // Label wide shared gaps near the top of the shaded zone.
        int gapLabelColor = UiTokens.withAlpha(palette.textMuted(), 0.85);
        for (int i = 0, size = this.gaps.size(); i < size; i++) {
            var gap = this.gaps.get(i);
            if (gap.label() != null) {
                int gx1 = Math.max(plotLeft + 2, this.x + gap.left());
                int gx2 = Math.min(plotRight - 2, this.x + gap.right());
                int labelX = gx1 + Math.max(0, (gx2 - gx1 - gap.labelWidth()) / 2);
                this.text.draw(graphics, font, gap.label(), labelX, plotTop + 6, gapLabelColor, false);
            }
        }

        GuiCompat.drawLineSegments(graphics, this.segmentBatch, this.x, this.y);
        GuiCompat.drawRectBatch(graphics, this.dotRects, this.x, this.y);

        var hoveredPoint = this.hover.point();
        if (hoveredPoint != null && this.hasData && this.isWithinWindow(hoveredPoint.timestamp())) {
            int crossX = this.x + this.localX(hoveredPoint.timestamp());
            graphics.fill(crossX, plotTop + 1, crossX + 1, plotBottom - 1,
                UiTokens.withAlpha(palette.textSecondary(), 0.55));
            this.drawHoverMarker(graphics, hoveredPoint, true, palette.buyOrder(), plotFill);
            this.drawHoverMarker(graphics, hoveredPoint, false, palette.sellOffer(), plotFill);
        }

        if (!this.hasData) {
            String message = this.emptyMessage != null
                ? this.emptyMessage
                : (this.showBuyOrders || this.showSellOffers
                    ? "No samples in this range"
                    : "Select Buy orders or Sell offers");
            long revision = TextRenderRevision.current();
            if (!message.equals(this.cachedEmptyText) || this.cachedEmptyRevision != revision) {
                this.cachedEmptyText = message;
                this.cachedEmptyRevision = revision;
                this.cachedEmptySequence = Component.literal(message).getVisualOrderText();
                this.cachedEmptyWidth = font.width(this.cachedEmptySequence);
            }
            int textX = plotLeft + Math.max(8, (plotRight - plotLeft - this.cachedEmptyWidth) / 2);
            int textY = plotTop + Math.max(8, (plotBottom - plotTop - 8) / 2);
            this.text.draw(graphics, font, this.cachedEmptySequence, textX, textY, palette.textMuted(), false);
        }
    }

    @Override
    public boolean shouldDrawTooltip(double mouseX, double mouseY) {
        return this.hasData
            && (this.hover.point() != null || this.hoveredGap != null)
            && this.isInsidePlot(mouseX, mouseY);
    }

    @Override
    public void drawTooltip(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        var hoveredPoint = this.hover.point();
        if (hoveredPoint != null) {
            this.ensurePointTooltip(hoveredPoint);
        } else if (this.hoveredGap != null) {
            this.ensureGapTooltip(this.hoveredGap);
        }
        if (!this.hoverTooltip.isEmpty()) {
            // The history tooltip needs its own positioner to stay on screen near the plot edges.
            GuiCompat.drawTooltip(graphics, this.hoverTooltip, mouseX, mouseY, HistoryHoverTooltip.POSITIONER);
        }
    }

    private void drawHoverMarker(
        GuiGraphicsExtractor graphics,
        HistoryPoint point,
        boolean buyOrders,
        int color,
        int ringBg
    ) {
        if (buyOrders ? !this.showBuyOrders : !this.showSellOffers) {
            return;
        }
        Double value = this.extractValue(point, buyOrders);
        if (value == null || !Double.isFinite(value)) {
            return;
        }
        int cx = this.x + this.localX(point.timestamp());
        int cy = this.y + this.localY(value);
        graphics.fill(cx - 2, cy - 2, cx + 3, cy + 3, ringBg);
        graphics.fill(cx - 1, cy - 1, cx + 2, cy + 2, color);
    }

    private void rebuildGeometry() {
        this.layoutDirty = false;
        this.cachedWidth = this.width;
        this.cachedHeight = this.height;
        this.cachedTextRevision = TextRenderRevision.current();
        this.cachedMaxGapMillis = ChartSeriesLayout.maxConnectedGapMillis(this.points, this.expectedCadence);

        var font = Minecraft.getInstance().font;
        var palette = UiTokens.colors();

        this.yAxis = this.computeAxis(this.height);
        int maxLabelWidth = 0;
        for (var tick : this.yAxis.ticks()) {
            maxLabelWidth = Math.max(maxLabelWidth, font.width(tick.label()));
        }
        this.leftGutter = Math.max(this.minLeftGutter,
            Math.max(26, maxLabelWidth + LABEL_GUTTER_GAP + TICK_MARK_LENGTH));

        int dataWidth = this.dataPlotWidth();
        var lines = new ArrayList<Segment>();
        var singleDots = new ArrayList<Dot>();
        int pointCount = 0;

        if (this.showBuyOrders) {
            pointCount += this.buildSeries(
                true, palette.buyOrder(), this.cachedMaxGapMillis, dataWidth, lines, singleDots);
        }
        if (this.showSellOffers) {
            pointCount += this.buildSeries(
                false, palette.sellOffer(), this.cachedMaxGapMillis, dataWidth, lines, singleDots);
        }

        this.hasData = pointCount > 0;
        int segCount = lines.size();
        if (segCount == 0) {
            this.segmentBatch = GuiCompat.LineSegmentBatch.EMPTY;
        } else {
            int[] sx1 = new int[segCount];
            int[] sy1 = new int[segCount];
            int[] sx2 = new int[segCount];
            int[] sy2 = new int[segCount];
            int[] scolor = new int[segCount];
            for (int i = 0; i < segCount; i++) {
                var seg = lines.get(i);
                sx1[i] = seg.x1();
                sy1[i] = seg.y1();
                sx2[i] = seg.x2();
                sy2[i] = seg.y2();
                scolor[i] = seg.color();
            }
            this.segmentBatch = GuiCompat.LineSegmentBatch.build(
                sx1, sy1, sx2, sy2, scolor, segCount, this.volume ? 1.0f : 1.75f);
        }
        if (singleDots.isEmpty()) {
            this.dotRects = GuiCompat.RectBatch.EMPTY;
        } else {
            var dotBuilder = new GuiCompat.RectBatch.Builder(singleDots.size());
            for (var dot : singleDots) {
                dotBuilder.add(dot.x() - 1, dot.y() - 1, dot.x() + 2, dot.y() + 2, dot.color());
            }
            this.dotRects = dotBuilder.build();
        }

        var renderedY = new ArrayList<RenderedTick>(this.yAxis.ticks().size());
        for (var tick : this.yAxis.ticks()) {
            var seq = Component.literal(tick.label()).getVisualOrderText();
            renderedY.add(new RenderedTick(this.localY(tick.value()), seq, font.width(seq)));
        }
        this.yTicks = List.copyOf(renderedY);
        this.timeTicks = this.buildTimeTicks(font);
        this.gaps = this.buildGaps(font);
        this.chromeRects = this.buildChromeRects(palette);
    }

    private GuiCompat.RectBatch buildChromeRects(UiTokens.Colors palette) {
        int plotLeft = this.leftGutter;
        int plotTop = TOP_MARGIN;
        int plotRight = this.width - RIGHT_MARGIN;
        int plotBottom = this.height - this.bottomMargin();

        var builder = new GuiCompat.RectBatch.Builder(
            8 + this.gaps.size() + this.yTicks.size() * 2 + this.timeTicks.size() * 2);

        int plotFill = UiPalette.blend(palette.surface(), palette.surfaceRaised(), 0.50);
        builder.add(plotLeft, plotTop, plotRight, plotBottom, plotFill);

        int gapFill = UiTokens.withAlpha(palette.surface(), 0.45);
        for (var gap : this.gaps) {
            int gx1 = Math.max(plotLeft + 1, gap.left());
            int gx2 = Math.min(plotRight - 1, gap.right());
            if (gx2 > gx1) {
                builder.add(gx1, plotTop + 1, gx2, plotBottom - 1, gapFill);
            }
        }

        int axisColor = UiTokens.withAlpha(palette.border(), 0.55);
        int softEdge = UiTokens.withAlpha(palette.border(), 0.16);
        builder.add(plotLeft, plotTop, plotLeft + 1, plotBottom, axisColor);
        builder.add(plotLeft, plotBottom - 1, plotRight, plotBottom, axisColor);
        builder.add(plotLeft, plotTop, plotRight, plotTop + 1, softEdge);
        builder.add(plotRight - 1, plotTop, plotRight, plotBottom, softEdge);

        int hGridColor = UiTokens.withAlpha(palette.border(), 0.28);
        for (var tick : this.yTicks) {
            int lineY = tick.y();
            builder.add(plotLeft + 1, lineY, plotRight - 1, lineY + 1, hGridColor);
            builder.add(plotLeft - TICK_MARK_LENGTH, lineY, plotLeft, lineY + 1, axisColor);
        }

        int vGridColor = UiTokens.withAlpha(palette.border(), 0.12);
        for (var tick : this.timeTicks) {
            int lineX = tick.x();
            builder.add(lineX, plotTop + 1, lineX + 1, plotBottom - 1, vGridColor);
            if (this.timeAxisVisible && tick.label() != null) {
                builder.add(lineX, plotBottom, lineX + 1, plotBottom + 2, axisColor);
            }
        }

        return builder.build();
    }

    private ChartScale.YAxis computeAxis(int componentHeight) {
        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        for (var point : this.points) {
            if (!this.isWithinWindow(point.timestamp())) {
                continue;
            }
            if (this.showBuyOrders) {
                Double value = this.extractValue(point, true);
                if (value != null && Double.isFinite(value)) {
                    min = Math.min(min, value);
                    max = Math.max(max, value);
                }
            }
            if (this.showSellOffers) {
                Double value = this.extractValue(point, false);
                if (value != null && Double.isFinite(value)) {
                    min = Math.min(min, value);
                    max = Math.max(max, value);
                }
            }
        }
        int plotH = Math.max(24, componentHeight - TOP_MARGIN - this.bottomMargin() - PLOT_PAD_Y * 2);
        int targetIntervals = Math.clamp(plotH / 34, 2, 5);
        return ChartScale.yAxis(min, max, targetIntervals, this.volume);
    }

    private int buildSeries(
        boolean buyOrders,
        int color,
        long maxGap,
        int dataWidth,
        List<Segment> lines,
        List<Dot> singleDots
    ) {
        var runs = ChartSeriesLayout.contiguousRuns(
            this.points, this.windowStart, this.windowEnd, maxGap,
            point -> this.extractValue(point, buyOrders));
        int total = 0;
        for (var run : runs) {
            total += run.size();
            var reduced = ChartSeriesLayout.downsampleRun(run, this.windowStart, this.windowEnd, dataWidth);
            if (reduced.size() == 1) {
                var sample = reduced.getFirst();
                singleDots.add(new Dot(this.localX(sample.time()), this.localY(sample.value()), color));
                continue;
            }
            for (int index = 1; index < reduced.size(); index++) {
                var prev = reduced.get(index - 1);
                var curr = reduced.get(index);
                lines.add(new Segment(
                    this.localX(prev.time()), this.localY(prev.value()),
                    this.localX(curr.time()), this.localY(curr.value()),
                    color));
            }
        }
        return total;
    }

    private List<RenderedTimeTick> buildTimeTicks(Font font) {
        int plotW = this.plotBoxWidth();
        int maxTicks = Math.clamp(plotW / 68, 2, 8);
        var raw = ChartScale.timeTicks(this.windowStart, this.windowEnd, maxTicks, ZoneId.systemDefault());
        var ticks = new ArrayList<RenderedTimeTick>(raw.size());
        int plotLeft = this.leftGutter;
        int plotRight = this.leftGutter + plotW;
        int lastEnd = Integer.MIN_VALUE;
        for (var tick : raw) {
            var seq = Component.literal(tick.label()).getVisualOrderText();
            int labelWidth = font.width(seq);
            int xPos = this.localX(tick.time());
            int centeredX = xPos - labelWidth / 2;
            boolean fitsCentered = centeredX >= plotLeft && centeredX + labelWidth <= plotRight
                && centeredX >= lastEnd + 8;
            if (fitsCentered) {
                ticks.add(new RenderedTimeTick(xPos, centeredX, seq));
                lastEnd = centeredX + labelWidth;
            } else {
                // Keep subtle vertical guide at the true timestamp, suppress crowded/clipped edge label.
                ticks.add(new RenderedTimeTick(xPos, xPos, null));
            }
        }
        return List.copyOf(ticks);
    }

    private List<RenderedGap> buildGaps(Font font) {
        if (!this.hasData) {
            return List.of();
        }
        var rawGaps = ChartSeriesLayout.findSharedGaps(
            this.points, this.windowStart, this.windowEnd, this.cachedMaxGapMillis, this::hasVisibleValue);
        if (rawGaps.isEmpty()) {
            return List.of();
        }
        var label = Component.literal("No samples").getVisualOrderText();
        int labelWidth = font.width(label);
        var result = new ArrayList<RenderedGap>(rawGaps.size());
        for (var gap : rawGaps) {
            int left = this.localX(gap.start());
            int right = this.localX(gap.end());
            boolean showLabel = !this.volume && right - left >= labelWidth + 14;
            result.add(new RenderedGap(gap, left, right, showLabel ? label : null, labelWidth));
        }
        return List.copyOf(result);
    }

    private @Nullable ChartSeriesLayout.Gap findHoveredGap(Instant cursorTime) {
        for (var rendered : this.gaps) {
            var gap = rendered.gap();
            if (cursorTime.isAfter(gap.start()) && cursorTime.isBefore(gap.end())) {
                return gap;
            }
        }
        return null;
    }

    private void ensurePointTooltip(HistoryPoint point) {
        long textRevision = TextRenderRevision.current();
        if (Objects.equals(this.tooltipPoint, point)
            && this.tooltipGap == null
            && this.tooltipMetric == this.volumeMetric
            && this.tooltipBuy == this.showBuyOrders
            && this.tooltipSell == this.showSellOffers
            && this.tooltipTextRevision == textRevision) {
            return;
        }
        this.tooltipPoint = point;
        this.tooltipGap = null;
        this.tooltipMetric = this.volumeMetric;
        this.tooltipBuy = this.showBuyOrders;
        this.tooltipSell = this.showSellOffers;
        this.tooltipTextRevision = textRevision;
        this.hoverTooltip = List.of(new HistoryHoverTooltip(
            point, this.volumeMetric, this.showBuyOrders, this.showSellOffers, ZoneId.systemDefault()));
    }

    private void ensureGapTooltip(ChartSeriesLayout.Gap gap) {
        long textRevision = TextRenderRevision.current();
        if (Objects.equals(this.tooltipGap, gap)
            && this.tooltipPoint == null
            && this.tooltipTextRevision == textRevision) {
            return;
        }
        this.tooltipPoint = null;
        this.tooltipGap = gap;
        this.tooltipTextRevision = textRevision;
        var zone = ZoneId.systemDefault();
        var palette = UiTokens.colors();
        var title = Component.literal("No samples in this interval").withStyle(UiStyles.color(palette.textPrimary()));
        var span = Component.literal(
            ChartScale.formatDetailTime(gap.start(), zone) + " to " + ChartScale.formatDetailTime(gap.end(), zone))
            .withStyle(UiStyles.color(palette.textMuted()));
        this.hoverTooltip = List.of(
            ClientTooltipComponent.create(title.getVisualOrderText()),
            ClientTooltipComponent.create(span.getVisualOrderText()));
    }

    private boolean hasVisibleValue(HistoryPoint point) {
        if (!this.isWithinWindow(point.timestamp())) {
            return false;
        }
        return (this.showBuyOrders && this.extractValue(point, true) != null)
            || (this.showSellOffers && this.extractValue(point, false) != null);
    }

    private @Nullable Double extractValue(HistoryPoint point, boolean buyOrders) {
        if (!this.volume) {
            return buyOrders ? point.buyOrderPrice() : point.sellOfferPrice();
        }
        Long count = this.volumeMetric.value(point, buyOrders);
        return count == null ? null : count.doubleValue();
    }

    private boolean isWithinWindow(Instant time) {
        return !time.isBefore(this.windowStart) && !time.isAfter(this.windowEnd);
    }

    private boolean isInsidePlot(double mouseX, double mouseY) {
        return this.host != null && !this.host.hasOverlays()
            && this.host.root().childAt(mouseX, mouseY) == this
            && mouseX >= this.x + this.leftGutter
            && mouseX < this.x + this.width - RIGHT_MARGIN
            && mouseY >= this.y + TOP_MARGIN
            && mouseY < this.y + this.height - this.bottomMargin();
    }

    private long isolatedPixelToleranceMillis() {
        long span = Math.max(1L, this.windowEnd.toEpochMilli() - this.windowStart.toEpochMilli());
        return Math.max(1_000L, span / Math.max(1, this.dataPlotWidth()) * 6L);
    }

    private int bottomMargin() {
        return this.timeAxisVisible ? TIME_AXIS_HEIGHT : BOTTOM_WITHOUT_AXIS;
    }

    private int plotBoxWidth() {
        return Math.max(1, this.width - this.leftGutter - RIGHT_MARGIN);
    }

    private int dataPlotWidth() {
        return Math.max(1, this.plotBoxWidth() - PLOT_PAD_X * 2);
    }

    private int dataPlotHeight() {
        return Math.max(1, this.height - TOP_MARGIN - this.bottomMargin() - PLOT_PAD_Y * 2);
    }

    private int localX(Instant time) {
        long startMs = this.windowStart.toEpochMilli();
        long spanMs = Math.max(1L, this.windowEnd.toEpochMilli() - startMs);
        double fraction = Math.clamp((double) (time.toEpochMilli() - startMs) / spanMs, 0.0, 1.0);
        return this.leftGutter + PLOT_PAD_X + (int) Math.round(fraction * this.dataPlotWidth());
    }

    private int localY(double value) {
        double normalized = this.yAxis.normalize(value);
        return TOP_MARGIN + PLOT_PAD_Y + (int) Math.round((1.0 - normalized) * this.dataPlotHeight());
    }

    private Instant timeAtLocalX(double localX) {
        double fraction = Math.clamp((localX - this.leftGutter - PLOT_PAD_X) / this.dataPlotWidth(), 0.0, 1.0);
        long startMs = this.windowStart.toEpochMilli();
        long spanMs = Math.max(1L, this.windowEnd.toEpochMilli() - startMs);
        return Instant.ofEpochMilli(startMs + Math.round(fraction * spanMs));
    }

    /** Shared crosshair state synchronized across stacked price and volume charts. */
    public static final class HoverState {
        private @Nullable Object owner;
        private @Nullable HistoryPoint point;

        public @Nullable HistoryPoint point() {
            return this.point;
        }

        public void set(Object owner, HistoryPoint point) {
            this.owner = owner;
            this.point = point;
        }

        public void clear(Object owner) {
            if (this.owner == owner) {
                this.owner = null;
                this.point = null;
            }
        }

        public void clearAll() {
            this.owner = null;
            this.point = null;
        }
    }

    private record RenderedTick(int y, FormattedCharSequence label, int width) {}

    private record RenderedTimeTick(int x, int labelX, @Nullable FormattedCharSequence label) {}

    private record RenderedGap(
        ChartSeriesLayout.Gap gap,
        int left,
        int right,
        @Nullable FormattedCharSequence label,
        int labelWidth
    ) {}

    private record Segment(int x1, int y1, int x2, int y2, int color) {}

    private record Dot(int x, int y, int color) {}
}
