package com.github.lutzluca.btrbz.core.ui.kit;

import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Subtle 1px horizontal divider rule. */
public final class UiDivider extends UiNode {
    public UiDivider() {
        this.sizing(UiSizing.fill(100), UiSizing.fixed(1));
    }

    @Override
    public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
        if (!this.visible) {
            return;
        }
        graphics.fill(this.x, this.y, this.x + this.width, this.y + this.height, UiTokens.colors().divider());
    }
}
