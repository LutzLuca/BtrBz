package com.github.lutzluca.btrbz.core.ui.kit;

import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

final class UiFlowTest {
    @Test
    void verticalFlowStacksAndExpandsChildren() {
        var root = UiFlow.vertical(UiSizing.fixed(200), UiSizing.fixed(100));
        root.padding(UiInsets.of(10));
        root.gap(5);

        var header = box(UiSizing.fill(100), UiSizing.fixed(20));
        var body = box(UiSizing.fill(100), UiSizing.expand(100));
        var footer = box(UiSizing.fixed(80), UiSizing.fixed(15));
        root.child(header).child(body).child(footer);

        root.layout(10, 20, 200, 100);

        Assertions.assertEquals(20, header.x());
        Assertions.assertEquals(30, header.y());
        Assertions.assertEquals(180, header.width());
        Assertions.assertEquals(20, header.height());

        Assertions.assertEquals(20, body.x());
        Assertions.assertEquals(55, body.y());
        Assertions.assertEquals(180, body.width());
        Assertions.assertEquals(35, body.height());

        Assertions.assertEquals(20, footer.x());
        Assertions.assertEquals(95, footer.y());
        Assertions.assertEquals(80, footer.width());
        Assertions.assertEquals(15, footer.height());
    }

    @Test
    void expandedLabelWrapsAfterReservingSpaceForItsSiblings() {
        var row = UiFlow.horizontal(UiSizing.fill(), UiSizing.content()).gap(3);
        var name = new UiNode() {
            @Override
            protected int determineContentHeight(int resolvedWidth, int availableHeight) {
                return resolvedWidth < 132 ? 20 : 9;
            }
        };
        name.sizing(UiSizing.expand(), UiSizing.content());
        row.child(box(UiSizing.fixed(16), UiSizing.fixed(16))).child(name)
            .child(box(UiSizing.fixed(56), UiSizing.fixed(9)));

        var size = row.measure(UiSize.of(188, 100));
        row.layout(0, 0, size.width(), size.height());
        Assertions.assertEquals(110, name.width());
        Assertions.assertEquals(20, size.height());
        Assertions.assertEquals(name.height(), size.height());
        Assertions.assertEquals(16, row.measure(UiSize.of(240, 100)).height());
    }

    @Test
    void horizontalFlowCentersAndPushesRightWithSpacer() {
        var row = UiFlow.horizontal(UiSizing.fixed(160), UiSizing.fixed(24));
        row.verticalAlignment(UiAlign.Vertical.CENTER);

        var left = box(UiSizing.fixed(40), UiSizing.fixed(10));
        var spacer = box(UiSizing.expand(100), UiSizing.fixed(0));
        var right = box(UiSizing.fixed(30), UiSizing.fixed(12));
        row.child(left).child(spacer).child(right);

        row.layout(0, 0, 160, 24);

        Assertions.assertEquals(0, left.x());
        Assertions.assertEquals(7, left.y());
        Assertions.assertEquals(90, spacer.width());
        Assertions.assertEquals(130, right.x());
        Assertions.assertEquals(6, right.y());
    }

    @Test
    void setChildrenAttachesNewAndDetachesRemoved() {
        var root = UiFlow.vertical(UiSizing.fixed(100), UiSizing.fixed(100));
        var host = new UiHost<>(root, 0, 0, 100, 100);

        var first = box(UiSizing.fixed(20), UiSizing.fixed(20));
        var second = box(UiSizing.fixed(20), UiSizing.fixed(20));
        root.setChildren(List.of(first, second));
        Assertions.assertSame(host, first.host());
        Assertions.assertSame(host, second.host());

        var third = box(UiSizing.fixed(20), UiSizing.fixed(20));
        root.setChildren(List.of(second, third));
        Assertions.assertNull(first.host());
        Assertions.assertSame(host, second.host());
        Assertions.assertSame(host, third.host());
    }

    private static UiNode box(UiSizing horizontal, UiSizing vertical) {
        var node = new UiNode() {
        };
        node.sizing(horizontal, vertical);
        return node;
    }
}
