package com.github.lutzluca.btrbz.core.widgets.ui;

import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiHost;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.widgets.WidgetId;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetBounds;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.List;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

final class WidgetSlotInputAbsorptionTest {
    @Test
    void interactiveWidgetSlotBlocksClickAndScrollPassThroughWhileEmptyCanvasDoesNot() {
        var canvas = new WidgetCanvasComponent();
        var content = UiFlow.vertical(UiSizing.fixed(80), UiSizing.fixed(50));
        var slot = new WidgetSlotComponent(
            WidgetId.parse("btrbz:test_slot"),
            content,
            0xF018181A,
            new WidgetBounds(10, 10, 80, 50),
            80,
            50,
            1.0,
            false,
            false);
        canvas.synchronizeSlots(List.of(slot), true);

        var host = new UiHost<>(canvas, 0, 0, 200, 200);
        host.ensureLayout();

        var insideClick = new MouseButtonEvent(20, 20, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
        var outsideClick = new MouseButtonEvent(150, 150, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));

        Assertions.assertTrue(host.mouseClicked(insideClick, false));
        host.mouseReleased(insideClick);
        Assertions.assertTrue(host.mouseScrolled(20, 20, 0, -1.0));

        Assertions.assertFalse(host.mouseClicked(outsideClick, false));
        Assertions.assertFalse(host.mouseScrolled(150, 150, 0, -1.0));
    }
}
