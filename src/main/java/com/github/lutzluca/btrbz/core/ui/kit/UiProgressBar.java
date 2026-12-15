package com.github.lutzluca.btrbz.core.ui.kit;

import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.WidgetMath;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Compact progress bar for Daily Limit and order fill indicators. */
public final class UiProgressBar extends UiNode {
    private double progress;
    private int fillColor;

    public UiProgressBar(int height) {
        this.fillColor = UiTokens.colors().success();
        this.sizing(UiSizing.fill(100), UiSizing.fixed(Math.max(1, height)));
    }

    public UiProgressBar progress(double progress) {
        this.progress = WidgetMath.clamp(progress, 0.0, 1.0);
        return this;
    }

    public UiProgressBar fillColor(int argb) {
        this.fillColor = argb;
        return this;
    }

    @Override
    public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
        if (!this.visible || this.width <= 0 || this.height <= 0) {
            return;
        }
        int radius = this.height >= 3 ? 1 : 0;
        UiKitSurfaces.drawRoundedRect(
            graphics, this.x, this.y, this.width, this.height, UiTokens.colors().progressTrack(), radius);
        int fillW = (int) Math.round(this.width * this.progress);
        if (fillW > 0) {
            UiKitSurfaces.drawRoundedRect(graphics, this.x, this.y, fillW, this.height, this.fillColor, radius);
        }
    }
}
