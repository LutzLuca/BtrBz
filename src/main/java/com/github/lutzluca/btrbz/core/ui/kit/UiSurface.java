package com.github.lutzluca.btrbz.core.ui.kit;

import net.minecraft.client.gui.GuiGraphicsExtractor;

@FunctionalInterface
public interface UiSurface {
    UiSurface EMPTY = (_, _) -> {};

    void draw(GuiGraphicsExtractor graphics, UiNode node);

    static UiSurface flat(int color) {
        return (graphics, node) -> graphics.fill(
            node.x(), node.y(), node.x() + node.width(), node.y() + node.height(), color);
    }
}
