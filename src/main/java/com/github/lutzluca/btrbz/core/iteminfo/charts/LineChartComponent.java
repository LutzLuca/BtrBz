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

    private ChartInput input = new ChartInput(
        List.of(), Instant.EPOCH, Instant.EPOCH.plusSeconds(1), null,
        true, true, VolumeMetric.MovingWeek, null);
    private boolean timeAxisVisible = true;
    private int minLeftGutter;

    private @Nullable ChartGeometry geometry;
    private @Nullable ChartSeriesLayout.Gap hoveredGap;
    private @Nullable TooltipCache tooltipCache;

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
        var next = new ChartInput(
            points, windowStart, normalizedEnd, expectedCadence,
            showBuyOrders, showSellOffers, volumeMetric, emptyMessage);
        if (next.equals(this.input)) {
            return;
        }
        this.input = next;
        this.geometry = null;
        this.hover.clear(this);
        this.hoveredGap = null;
    }

    public void timeAxisVisible(boolean visible) {
        if (this.timeAxisVisible != visible) {
            this.timeAxisVisible = visible;
            this.geometry = null;
        }
    }

    public void minLeftGutter(int gutter) {
        if (this.minLeftGutter != gutter) {
            this.minLeftGutter = gutter;
            this.geometry = null;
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

    @Override
    public void update(float delta, int mouseX, int mouseY) {
        var geo = this.ensureGeometry();

        if (this.isInsidePlot(geo, mouseX, mouseY) && geo.hasData()) {
            Instant cursorTime = this.timeAtLocalX(geo, mouseX - this.x);
            var picked = ChartSeriesLayout.pickVisible(
                this.input.points(), cursorTime, geo.maxGapMillis(), this.isolatedPixelToleranceMillis(geo),
                this::hasVisibleValue);
            if (picked.isPresent()) {
                this.hover.set(this, picked.orElseThrow());
                this.hoveredGap = null;
            } else {
                this.hover.clear(this);
                this.hoveredGap = findHoveredGap(geo.gaps(), cursorTime);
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
        var geo = this.ensureGeometry();
        var palette = UiTokens.colors();
        var font = Minecraft.getInstance().font;
        int plotLeft = this.x + geo.leftGutter();
        int plotTop = this.y + TOP_MARGIN;
        int plotRight = this.x + this.width - RIGHT_MARGIN;
        int plotBottom = this.y + this.height - this.bottomMargin();
        int plotFill = UiPalette.blend(palette.surface(), palette.surfaceRaised(), 0.50);

        GuiCompat.drawRectBatch(graphics, geo.chromeRects(), this.x, this.y);

        this.text.begin();
        for (int i = 0, size = geo.yTicks().size(); i < size; i++) {
            var tick = geo.yTicks().get(i);
            int lineY = this.y + tick.y();
            this.text.draw(graphics, font, tick.label(),
                plotLeft - TICK_MARK_LENGTH - LABEL_GUTTER_GAP - tick.width(), lineY - 4,
                palette.textSecondary(), false);
        }

        if (this.timeAxisVisible) {
            for (int i = 0, size = geo.timeTicks().size(); i < size; i++) {
                var tick = geo.timeTicks().get(i);
                if (tick.label() != null) {
                    this.text.draw(graphics, font, tick.label(),
                        this.x + tick.labelX(), plotBottom + 4, palette.textMuted(), false);
                }
            }
        }

        int gapLabelColor = UiTokens.withAlpha(palette.textMuted(), 0.85);
        for (int i = 0, size = geo.gaps().size(); i < size; i++) {
            var gap = geo.gaps().get(i);
            if (gap.label() != null) {
                int gx1 = Math.max(plotLeft + 2, this.x + gap.left());
                int gx2 = Math.min(plotRight - 2, this.x + gap.right());
                int labelX = gx1 + Math.max(0, (gx2 - gx1 - gap.labelWidth()) / 2);
                this.text.draw(graphics, font, gap.label(), labelX, plotTop + 6, gapLabelColor, false);
            }
        }

        GuiCompat.drawLineSegments(graphics, geo.segmentBatch(), this.x, this.y);
        GuiCompat.drawRectBatch(graphics, geo.dotRects(), this.x, this.y);

        var hoveredPoint = this.hover.point();
        if (hoveredPoint != null && geo.hasData() && this.isWithinWindow(hoveredPoint.timestamp())) {
            int crossX = this.x + this.localX(geo.leftGutter(), hoveredPoint.timestamp());
            graphics.fill(crossX, plotTop + 1, crossX + 1, plotBottom - 1,
                UiTokens.withAlpha(palette.textSecondary(), 0.55));
            this.drawHoverMarker(graphics, geo, hoveredPoint, true, palette.buyOrder(), plotFill);
            this.drawHoverMarker(graphics, geo, hoveredPoint, false, palette.sellOffer(), plotFill);
        }

        if (!geo.hasData() && geo.emptySequence() != null) {
            int textX = plotLeft + Math.max(8, (plotRight - plotLeft - geo.emptyWidth()) / 2);
            int textY = plotTop + Math.max(8, (plotBottom - plotTop - 8) / 2);
            this.text.draw(graphics, font, geo.emptySequence(), textX, textY, palette.textMuted(), false);
        }
    }

    @Override
    public boolean shouldDrawTooltip(double mouseX, double mouseY) {
        var geo = this.geometry;
        return geo != null
            && geo.hasData()
            && (this.hover.point() != null || this.hoveredGap != null)
            && this.isInsidePlot(geo, mouseX, mouseY);
    }

    @Override
    public void drawTooltip(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        var lines = this.resolveHoverTooltip();
        if (!lines.isEmpty()) {
            // The history tooltip needs its own positioner to stay on screen near the plot edges.
            GuiCompat.drawTooltip(graphics, lines, mouseX, mouseY, HistoryHoverTooltip.POSITIONER);
        }
    }

    private void drawHoverMarker(
        GuiGraphicsExtractor graphics,
        ChartGeometry geo,
        HistoryPoint point,
        boolean buyOrders,
        int color,
        int ringBg
    ) {
        if (buyOrders ? !this.input.showBuyOrders() : !this.input.showSellOffers()) {
            return;
        }
        Double value = this.extractValue(point, buyOrders);
        if (value == null || !Double.isFinite(value)) {
            return;
        }
        int cx = this.x + this.localX(geo.leftGutter(), point.timestamp());
        int cy = this.y + this.localY(geo.yAxis(), value);
        graphics.fill(cx - 2, cy - 2, cx + 3, cy + 3, ringBg);
        graphics.fill(cx - 1, cy - 1, cx + 2, cy + 2, color);
    }

    private ChartGeometry ensureGeometry() {
        long revision = TextRenderRevision.current();
        if (this.geometry != null
            && this.geometry.width() == this.width
            && this.geometry.height() == this.height
            && this.geometry.textRevision() == revision) {
            return this.geometry;
        }
        this.geometry = this.buildGeometry(revision);
        return this.geometry;
    }

    private ChartGeometry buildGeometry(long textRevision) {
        long maxGapMillis = ChartSeriesLayout.maxConnectedGapMillis(
            this.input.points(), this.input.expectedCadence());
        var font = Minecraft.getInstance().font;
        var palette = UiTokens.colors();

        var yAxis = this.computeAxis(this.height);
        int maxLabelWidth = 0;
        for (var tick : yAxis.ticks()) {
            maxLabelWidth = Math.max(maxLabelWidth, font.width(tick.label()));
        }
        int leftGutter = Math.max(this.minLeftGutter,
            Math.max(26, maxLabelWidth + LABEL_GUTTER_GAP + TICK_MARK_LENGTH));

        int dataWidth = this.dataPlotWidth(leftGutter);
        var lines = new ArrayList<Segment>();
        var singleDots = new ArrayList<Dot>();
        int pointCount = 0;

        if (this.input.showBuyOrders()) {
            pointCount += this.buildSeries(
                true, palette.buyOrder(), maxGapMillis, leftGutter, yAxis, dataWidth, lines, singleDots);
        }
        if (this.input.showSellOffers()) {
            pointCount += this.buildSeries(
                false, palette.sellOffer(), maxGapMillis, leftGutter, yAxis, dataWidth, lines, singleDots);
        }

        boolean hasData = pointCount > 0;
        GuiCompat.LineSegmentBatch segmentBatch = buildSegmentBatch(lines, this.volume ? 1.0f : 1.75f);
        GuiCompat.RectBatch dotRects = buildDotBatch(singleDots);

        var renderedY = new ArrayList<RenderedTick>(yAxis.ticks().size());
        for (var tick : yAxis.ticks()) {
            var seq = Component.literal(tick.label()).getVisualOrderText();
            renderedY.add(new RenderedTick(this.localY(yAxis, tick.value()), seq, font.width(seq)));
        }
        var yTicks = List.copyOf(renderedY);
        var timeTicks = this.buildTimeTicks(font, leftGutter);
        var gaps = hasData ? this.buildGaps(font, leftGutter, maxGapMillis) : List.<RenderedGap>of();
        var chromeRects = this.buildChromeRects(palette, leftGutter, yTicks, timeTicks, gaps);

        FormattedCharSequence emptySequence = null;
        int emptyWidth = 0;
        if (!hasData) {
            String message = this.input.emptyMessage() != null
                ? this.input.emptyMessage()
                : (this.input.showBuyOrders() || this.input.showSellOffers()
                    ? "No samples in this range"
                    : "Select Buy orders or Sell offers");
            emptySequence = Component.literal(message).getVisualOrderText();
            emptyWidth = font.width(emptySequence);
        }

        return new ChartGeometry(
            this.width, this.height, textRevision, maxGapMillis, leftGutter,
            yAxis, yTicks, timeTicks, chromeRects, segmentBatch, dotRects, gaps,
            hasData, emptySequence, emptyWidth);
    }

    private static GuiCompat.LineSegmentBatch buildSegmentBatch(List<Segment> lines, float strokeWidth) {
        int segCount = lines.size();
        if (segCount == 0) {
            return GuiCompat.LineSegmentBatch.EMPTY;
        }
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
        return GuiCompat.LineSegmentBatch.build(sx1, sy1, sx2, sy2, scolor, segCount, strokeWidth);
    }

    private static GuiCompat.RectBatch buildDotBatch(List<Dot> singleDots) {
        if (singleDots.isEmpty()) {
            return GuiCompat.RectBatch.EMPTY;
        }
        var builder = new GuiCompat.RectBatch.Builder(singleDots.size());
        for (var dot : singleDots) {
            builder.add(dot.x() - 1, dot.y() - 1, dot.x() + 2, dot.y() + 2, dot.color());
        }
        return builder.build();
    }

    private GuiCompat.RectBatch buildChromeRects(
        UiTokens.Colors palette,
        int leftGutter,
        List<RenderedTick> yTicks,
        List<RenderedTimeTick> timeTicks,
        List<RenderedGap> gaps
    ) {
        int plotLeft = leftGutter;
        int plotTop = TOP_MARGIN;
        int plotRight = this.width - RIGHT_MARGIN;
        int plotBottom = this.height - this.bottomMargin();

        var builder = new GuiCompat.RectBatch.Builder(
            8 + gaps.size() + yTicks.size() * 2 + timeTicks.size() * 2);

        int plotFill = UiPalette.blend(palette.surface(), palette.surfaceRaised(), 0.50);
        builder.add(plotLeft, plotTop, plotRight, plotBottom, plotFill);

        int gapFill = UiTokens.withAlpha(palette.surface(), 0.45);
        for (var gap : gaps) {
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
        for (var tick : yTicks) {
            int lineY = tick.y();
            builder.add(plotLeft + 1, lineY, plotRight - 1, lineY + 1, hGridColor);
            builder.add(plotLeft - TICK_MARK_LENGTH, lineY, plotLeft, lineY + 1, axisColor);
        }

        int vGridColor = UiTokens.withAlpha(palette.border(), 0.12);
        for (var tick : timeTicks) {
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
        for (var point : this.input.points()) {
            if (!this.isWithinWindow(point.timestamp())) {
                continue;
            }
            if (this.input.showBuyOrders()) {
                Double value = this.extractValue(point, true);
                if (value != null && Double.isFinite(value)) {
                    min = Math.min(min, value);
                    max = Math.max(max, value);
                }
            }
            if (this.input.showSellOffers()) {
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
        int leftGutter,
        ChartScale.YAxis yAxis,
        int dataWidth,
        List<Segment> lines,
        List<Dot> singleDots
    ) {
        var runs = ChartSeriesLayout.contiguousRuns(
            this.input.points(), this.input.windowStart(), this.input.windowEnd(), maxGap,
            point -> this.extractValue(point, buyOrders));
        int total = 0;
        for (var run : runs) {
            total += run.size();
            var reduced = ChartSeriesLayout.downsampleRun(
                run, this.input.windowStart(), this.input.windowEnd(), dataWidth);
            if (reduced.size() == 1) {
                var sample = reduced.getFirst();
                singleDots.add(new Dot(
                    this.localX(leftGutter, sample.time()),
                    this.localY(yAxis, sample.value()),
                    color));
                continue;
            }
            for (int index = 1; index < reduced.size(); index++) {
                var prev = reduced.get(index - 1);
                var curr = reduced.get(index);
                lines.add(new Segment(
                    this.localX(leftGutter, prev.time()), this.localY(yAxis, prev.value()),
                    this.localX(leftGutter, curr.time()), this.localY(yAxis, curr.value()),
                    color));
            }
        }
        return total;
    }

    private List<RenderedTimeTick> buildTimeTicks(Font font, int leftGutter) {
        int plotW = this.plotBoxWidth(leftGutter);
        int maxTicks = Math.clamp(plotW / 68, 2, 8);
        var raw = ChartScale.timeTicks(
            this.input.windowStart(), this.input.windowEnd(), maxTicks, ZoneId.systemDefault());
        var ticks = new ArrayList<RenderedTimeTick>(raw.size());
        int plotLeft = leftGutter;
        int plotRight = leftGutter + plotW;
        int lastEnd = Integer.MIN_VALUE;
        for (var tick : raw) {
            var seq = Component.literal(tick.label()).getVisualOrderText();
            int labelWidth = font.width(seq);
            int xPos = this.localX(leftGutter, tick.time());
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

    private List<RenderedGap> buildGaps(Font font, int leftGutter, long maxGapMillis) {
        var rawGaps = ChartSeriesLayout.findSharedGaps(
            this.input.points(), this.input.windowStart(), this.input.windowEnd(),
            maxGapMillis, this::hasVisibleValue);
        if (rawGaps.isEmpty()) {
            return List.of();
        }
        var label = Component.literal("No samples").getVisualOrderText();
        int labelWidth = font.width(label);
        var result = new ArrayList<RenderedGap>(rawGaps.size());
        for (var gap : rawGaps) {
            int left = this.localX(leftGutter, gap.start());
            int right = this.localX(leftGutter, gap.end());
            boolean showLabel = !this.volume && right - left >= labelWidth + 14;
            result.add(new RenderedGap(gap, left, right, showLabel ? label : null, labelWidth));
        }
        return List.copyOf(result);
    }

    private static @Nullable ChartSeriesLayout.Gap findHoveredGap(List<RenderedGap> gaps, Instant cursorTime) {
        for (var rendered : gaps) {
            var gap = rendered.gap();
            if (cursorTime.isAfter(gap.start()) && cursorTime.isBefore(gap.end())) {
                return gap;
            }
        }
        return null;
    }

    private List<ClientTooltipComponent> resolveHoverTooltip() {
        long textRevision = TextRenderRevision.current();
        TooltipKey key;
        var hoveredPoint = this.hover.point();
        if (hoveredPoint != null) {
            key = new TooltipKey.Point(
                hoveredPoint, this.input.volumeMetric(),
                this.input.showBuyOrders(), this.input.showSellOffers(), textRevision);
        } else if (this.hoveredGap != null) {
            key = new TooltipKey.Gap(this.hoveredGap, textRevision);
        } else {
            return List.of();
        }
        if (this.tooltipCache != null && this.tooltipCache.key().equals(key)) {
            return this.tooltipCache.lines();
        }
        List<ClientTooltipComponent> lines = switch (key) {
            case TooltipKey.Point p -> List.of(new HistoryHoverTooltip(
                p.point(), p.metric(), p.showBuy(), p.showSell(), ZoneId.systemDefault()));
            case TooltipKey.Gap g -> {
                var zone = ZoneId.systemDefault();
                var palette = UiTokens.colors();
                var title = Component.literal("No samples in this interval")
                    .withStyle(UiStyles.color(palette.textPrimary()));
                var span = Component.literal(
                    ChartScale.formatDetailTime(g.gap().start(), zone)
                        + " to " + ChartScale.formatDetailTime(g.gap().end(), zone))
                    .withStyle(UiStyles.color(palette.textMuted()));
                yield List.of(
                    ClientTooltipComponent.create(title.getVisualOrderText()),
                    ClientTooltipComponent.create(span.getVisualOrderText()));
            }
        };
        this.tooltipCache = new TooltipCache(key, lines);
        return lines;
    }

    private boolean hasVisibleValue(HistoryPoint point) {
        if (!this.isWithinWindow(point.timestamp())) {
            return false;
        }
        return (this.input.showBuyOrders() && this.extractValue(point, true) != null)
            || (this.input.showSellOffers() && this.extractValue(point, false) != null);
    }

    private @Nullable Double extractValue(HistoryPoint point, boolean buyOrders) {
        if (!this.volume) {
            return buyOrders ? point.buyOrderPrice() : point.sellOfferPrice();
        }
        Long count = this.input.volumeMetric().value(point, buyOrders);
        return count == null ? null : count.doubleValue();
    }

    private boolean isWithinWindow(Instant time) {
        return !time.isBefore(this.input.windowStart()) && !time.isAfter(this.input.windowEnd());
    }

    private boolean isInsidePlot(ChartGeometry geo, double mouseX, double mouseY) {
        return this.host != null
            && this.host.root().childAt(mouseX, mouseY) == this
            && mouseX >= this.x + geo.leftGutter()
            && mouseX < this.x + this.width - RIGHT_MARGIN
            && mouseY >= this.y + TOP_MARGIN
            && mouseY < this.y + this.height - this.bottomMargin();
    }

    private long isolatedPixelToleranceMillis(ChartGeometry geo) {
        long span = Math.max(1L, this.input.windowEnd().toEpochMilli() - this.input.windowStart().toEpochMilli());
        return Math.max(1_000L, span / Math.max(1, this.dataPlotWidth(geo.leftGutter())) * 6L);
    }

    private int bottomMargin() {
        return this.timeAxisVisible ? TIME_AXIS_HEIGHT : BOTTOM_WITHOUT_AXIS;
    }

    private int plotBoxWidth(int leftGutter) {
        return Math.max(1, this.width - leftGutter - RIGHT_MARGIN);
    }

    private int dataPlotWidth(int leftGutter) {
        return Math.max(1, this.plotBoxWidth(leftGutter) - PLOT_PAD_X * 2);
    }

    private int dataPlotHeight() {
        return Math.max(1, this.height - TOP_MARGIN - this.bottomMargin() - PLOT_PAD_Y * 2);
    }

    private int localX(int leftGutter, Instant time) {
        long startMs = this.input.windowStart().toEpochMilli();
        long spanMs = Math.max(1L, this.input.windowEnd().toEpochMilli() - startMs);
        double fraction = Math.clamp((double) (time.toEpochMilli() - startMs) / spanMs, 0.0, 1.0);
        return leftGutter + PLOT_PAD_X + (int) Math.round(fraction * this.dataPlotWidth(leftGutter));
    }

    private int localY(ChartScale.YAxis yAxis, double value) {
        double normalized = yAxis.normalize(value);
        return TOP_MARGIN + PLOT_PAD_Y + (int) Math.round((1.0 - normalized) * this.dataPlotHeight());
    }

    private Instant timeAtLocalX(ChartGeometry geo, double localX) {
        double fraction = Math.clamp(
            (localX - geo.leftGutter() - PLOT_PAD_X) / this.dataPlotWidth(geo.leftGutter()), 0.0, 1.0);
        long startMs = this.input.windowStart().toEpochMilli();
        long spanMs = Math.max(1L, this.input.windowEnd().toEpochMilli() - startMs);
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

    private record ChartInput(
        List<HistoryPoint> points,
        Instant windowStart,
        Instant windowEnd,
        @Nullable Duration expectedCadence,
        boolean showBuyOrders,
        boolean showSellOffers,
        VolumeMetric volumeMetric,
        @Nullable String emptyMessage
    ) {}

    private record ChartGeometry(
        int width,
        int height,
        long textRevision,
        long maxGapMillis,
        int leftGutter,
        ChartScale.YAxis yAxis,
        List<RenderedTick> yTicks,
        List<RenderedTimeTick> timeTicks,
        GuiCompat.RectBatch chromeRects,
        GuiCompat.LineSegmentBatch segmentBatch,
        GuiCompat.RectBatch dotRects,
        List<RenderedGap> gaps,
        boolean hasData,
        @Nullable FormattedCharSequence emptySequence,
        int emptyWidth
    ) {}

    private sealed interface TooltipKey {
        record Point(
            HistoryPoint point,
            VolumeMetric metric,
            boolean showBuy,
            boolean showSell,
            long textRevision
        ) implements TooltipKey {}

        record Gap(ChartSeriesLayout.Gap gap, long textRevision) implements TooltipKey {}
    }

    private record TooltipCache(TooltipKey key, List<ClientTooltipComponent> lines) {}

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
