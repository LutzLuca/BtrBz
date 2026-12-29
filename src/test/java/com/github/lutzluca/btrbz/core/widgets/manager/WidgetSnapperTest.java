package com.github.lutzluca.btrbz.core.widgets.manager;

import com.github.lutzluca.btrbz.core.widgets.layout.WidgetBounds;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetCanvas;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

final class WidgetSnapperTest {
    @Test
    void snapsToScreenEdgesCentersContainerAndSiblingsWithinThreshold() {
        var canvas = new WidgetCanvas(0, 0, 800, 500);
        var container = new WidgetBounds(312, 139, 176, 222);
        var sibling = new WidgetBounds(16, 110, 200, 120);

        // Snap left edge to sibling left edge (within 4px)
        var nearSibling = WidgetSnapper.snap(19, 240, 180, 90, canvas, container, List.of(sibling));
        Assertions.assertEquals(16, nearSibling.x());
        Assertions.assertEquals(16, nearSibling.guideX());
        Assertions.assertNull(nearSibling.guideY());

        // Snap right edge to container left - 8px clearance (312 - 8 = 304)
        var nearContainer = WidgetSnapper.snap(202, 200, 100, 60, canvas, container, List.of());
        Assertions.assertEquals(204, nearContainer.x());
        Assertions.assertEquals(304, nearContainer.guideX());

        // Snap center X to canvas center (400)
        var nearCenter = WidgetSnapper.snap(353, 50, 100, 40, canvas, null, List.of());
        Assertions.assertEquals(350, nearCenter.x());
        Assertions.assertEquals(400, nearCenter.guideX());

        // Beyond 4px threshold does not snap
        var free = WidgetSnapper.snap(55, 65, 100, 40, canvas, container, List.of(sibling));
        Assertions.assertEquals(55, free.x());
        Assertions.assertEquals(65, free.y());
        Assertions.assertNull(free.guideX());
        Assertions.assertNull(free.guideY());
    }

    @Test
    void rejectsOutOfBoundsSnapCandidatesThatClampingWouldInvalidate() {
        var canvas = new WidgetCanvas(0, 0, 800, 500);
        var rightSibling = new WidgetBounds(750, 100, 50, 40);

        // An 80px wide widget at rawX=750 would be clamped to 720, so snapping left to 750 must be rejected.
        var clamped = WidgetSnapper.snap(750, 200, 80, 40, canvas, null, List.of(rightSibling));
        Assertions.assertEquals(750, clamped.x());
        Assertions.assertNull(clamped.guideX());
    }
}
