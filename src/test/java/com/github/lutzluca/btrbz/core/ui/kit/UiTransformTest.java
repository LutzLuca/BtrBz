package com.github.lutzluca.btrbz.core.ui.kit;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

final class UiTransformTest {
    @Test
    void inverseCoordinateMappingAndClickRoutingThroughScale() {
        var clicked = new boolean[]{false};
        var receivedX = new double[]{0.0};
        var receivedY = new double[]{0.0};
        var dragDeltaX = new double[]{0.0};

        var leaf = new UiNode() {
            @Override
            public boolean canFocus() {
                return true;
            }

            @Override
            public boolean onMouseDown(MouseButtonEvent event, boolean doubled) {
                clicked[0] = true;
                receivedX[0] = event.x();
                receivedY[0] = event.y();
                return true;
            }

            @Override
            public boolean onMouseDrag(MouseButtonEvent event, double deltaX, double deltaY) {
                dragDeltaX[0] = deltaX;
                return true;
            }
        };
        leaf.sizing(UiSizing.fixed(40), UiSizing.fixed(20));

        var content = UiFlow.vertical(UiSizing.fixed(100), UiSizing.fixed(60));
        content.padding(UiInsets.of(10));
        content.child(leaf);

        var transform = new UiTransform(content, 100, 60, 0.5);
        var root = UiFlow.vertical(UiSizing.fixed(200), UiSizing.fixed(200));
        root.padding(UiInsets.of(20));
        root.child(transform);

        var host = new UiHost<>(root, 0, 0, 200, 200);
        host.ensureLayout();

        // Transform sits at (20, 20) with scaled size (50, 30).
        // Leaf sits at logical (30, 30) -> (70, 50), which maps to screen (25, 25) -> (45, 35).
        Assertions.assertEquals(20, transform.x());
        Assertions.assertEquals(20, transform.y());
        Assertions.assertEquals(50, transform.width());
        Assertions.assertEquals(30, transform.height());

        var click = new MouseButtonEvent(30.0, 30.0, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
        Assertions.assertTrue(host.mouseClicked(click, false));
        Assertions.assertTrue(clicked[0]);
        Assertions.assertSame(leaf, host.focused());
        Assertions.assertEquals(40.0, receivedX[0], 1e-6);
        Assertions.assertEquals(40.0, receivedY[0], 1e-6);

        Assertions.assertTrue(host.mouseDragged(click, 6.0, 0.0));
        Assertions.assertEquals(12.0, dragDeltaX[0], 1e-6);
    }
}
