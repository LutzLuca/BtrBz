package com.github.lutzluca.btrbz.core.ui.kit;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

final class UiScrollViewTest {
    @Test
    void deferredScrollRestorationAppliesAfterFirstLayout() {
        var content = UiFlow.vertical(UiSizing.fill(100), UiSizing.content());
        for (int i = 0; i < 10; i++) {
            var row = new UiNode() {
            };
            row.sizing(UiSizing.fill(100), UiSizing.fixed(20));
            content.child(row);
        }

        var scroller = new UiScrollView(UiSizing.fixed(100), UiSizing.fixed(60), content);
        scroller.restoreScrollOffset(80.0);
        Assertions.assertEquals(80.0, scroller.scrollOffset(), 1e-6);

        var host = new UiHost<>(scroller, 0, 0, 100, 60);
        host.ensureLayout();

        Assertions.assertEquals(140.0, scroller.maxScroll(), 1e-6);
        Assertions.assertEquals(80.0, scroller.scrollOffset(), 1e-6);
        Assertions.assertEquals(80.0, scroller.currentScrollPosition(), 1e-6);
    }

    @Test
    void hitTestTranslatesThroughScrollOffsetWithoutRelayout() {
        var hitIndex = new int[]{-1};
        var content = UiFlow.vertical(UiSizing.fill(100), UiSizing.content());
        for (int i = 0; i < 6; i++) {
            int rowIdx = i;
            var row = new UiNode() {
                @Override
                public boolean onMouseDown(MouseButtonEvent event, boolean doubled) {
                    hitIndex[0] = rowIdx;
                    return true;
                }
            };
            row.sizing(UiSizing.fill(100), UiSizing.fixed(20));
            content.child(row);
        }

        var scroller = new UiScrollView(UiSizing.fixed(100), UiSizing.fixed(40), content);
        var host = new UiHost<>(scroller, 0, 0, 100, 40);
        host.ensureLayout();

        // Scroll down 40px so row 2 is at viewport top (y=0..20).
        scroller.scrollToOffset(40.0, true);
        // Child layout stays anchored at y=0 (no re-layout during scroll).
        Assertions.assertEquals(0, content.y());

        var click = new MouseButtonEvent(10.0, 5.0, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
        Assertions.assertTrue(host.mouseClicked(click, false));
        Assertions.assertEquals(2, hitIndex[0]);
    }
}
