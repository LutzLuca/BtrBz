package com.github.lutzluca.btrbz.core.widgets.manager;

import com.github.lutzluca.btrbz.core.widgets.layout.WidgetBounds;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetCanvas;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/** Pure 4px magnetic snapping against screen edges, centers, container bounds, and sibling widgets. */
final class WidgetSnapper {
    static final int SNAP_THRESHOLD = 4;
    private static final int EDGE_MARGIN = 8;

    private WidgetSnapper() {}

    static SnapResult snap(
        int rawX,
        int rawY,
        int width,
        int height,
        WidgetCanvas canvas,
        @Nullable WidgetBounds containerBounds,
        List<WidgetBounds> siblings
    ) {
        int leftEdge = canvas.x();
        int rightEdge = canvas.x() + canvas.width();
        int topEdge = canvas.y();
        int bottomEdge = canvas.y() + canvas.height();

        var xTargets = new ArrayList<Integer>(16 + siblings.size() * 3);
        xTargets.add(leftEdge);
        xTargets.add(leftEdge + EDGE_MARGIN);
        xTargets.add(leftEdge + canvas.width() / 2);
        xTargets.add(rightEdge - EDGE_MARGIN);
        xTargets.add(rightEdge);
        if (containerBounds != null) {
            xTargets.add(containerBounds.x() - EDGE_MARGIN);
            xTargets.add(containerBounds.x());
            xTargets.add(containerBounds.x() + containerBounds.width() / 2);
            xTargets.add(containerBounds.x() + containerBounds.width());
            xTargets.add(containerBounds.x() + containerBounds.width() + EDGE_MARGIN);
        }
        for (var sibling : siblings) {
            xTargets.add(sibling.x());
            xTargets.add(sibling.x() + sibling.width() / 2);
            xTargets.add(sibling.x() + sibling.width());
        }

        var yTargets = new ArrayList<Integer>(16 + siblings.size() * 3);
        yTargets.add(topEdge);
        yTargets.add(topEdge + EDGE_MARGIN);
        yTargets.add(topEdge + canvas.height() / 2);
        yTargets.add(bottomEdge - EDGE_MARGIN);
        yTargets.add(bottomEdge);
        if (containerBounds != null) {
            yTargets.add(containerBounds.y() - EDGE_MARGIN);
            yTargets.add(containerBounds.y());
            yTargets.add(containerBounds.y() + containerBounds.height() / 2);
            yTargets.add(containerBounds.y() + containerBounds.height());
            yTargets.add(containerBounds.y() + containerBounds.height() + EDGE_MARGIN);
        }
        for (var sibling : siblings) {
            yTargets.add(sibling.y());
            yTargets.add(sibling.y() + sibling.height() / 2);
            yTargets.add(sibling.y() + sibling.height());
        }

        var snapX = snapAxis(rawX, width, xTargets);
        var snapY = snapAxis(rawY, height, yTargets);
        return new SnapResult(snapX.value(), snapY.value(), snapX.guide(), snapY.guide());
    }

    private static AxisSnap snapAxis(int rawPos, int span, List<Integer> targets) {
        int bestPos = rawPos;
        int bestDist = SNAP_THRESHOLD + 1;
        Integer bestGuide = null;

        int center = rawPos + span / 2;
        int end = rawPos + span;

        for (int target : targets) {
            int distStart = Math.abs(rawPos - target);
            if (distStart < bestDist) {
                bestDist = distStart;
                bestPos = target;
                bestGuide = target;
            }
            int distCenter = Math.abs(center - target);
            if (distCenter < bestDist) {
                bestDist = distCenter;
                bestPos = target - span / 2;
                bestGuide = target;
            }
            int distEnd = Math.abs(end - target);
            if (distEnd < bestDist) {
                bestDist = distEnd;
                bestPos = target - span;
                bestGuide = target;
            }
        }

        return bestDist <= SNAP_THRESHOLD
            ? new AxisSnap(bestPos, bestGuide)
            : new AxisSnap(rawPos, null);
    }

    private record AxisSnap(int value, @Nullable Integer guide) {}

    record SnapResult(int x, int y, @Nullable Integer guideX, @Nullable Integer guideY) {}
}
