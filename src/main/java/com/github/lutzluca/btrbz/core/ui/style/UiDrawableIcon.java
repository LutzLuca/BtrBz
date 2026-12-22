package com.github.lutzluca.btrbz.core.ui.style;

import com.github.lutzluca.btrbz.compat.mc.GuiCompat;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

/** Small drawable icon contract supporting both crisp pixel textures and procedural primitives. */
@FunctionalInterface
public interface UiDrawableIcon {
    void draw(GuiGraphicsExtractor graphics, int x, int y, int size, int color);

    default void draw(GuiGraphicsExtractor graphics, int x, int y, int size) {
        this.draw(graphics, x, y, size, 0xFFFFFFFF);
    }

    static UiDrawableIcon texture(Identifier texture, int sourceSize) {
        return (graphics, x, y, size, color) -> GuiCompat.drawTexture(
            graphics, texture, x, y, size, size, sourceSize, sourceSize, color);
    }
}
