package com.github.lutzluca.btrbz.core.ui;

import io.wispforest.owo.ui.component.LabelComponent;
import io.wispforest.owo.ui.core.OwoUIGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

final class RetainedLabelComponent extends LabelComponent {
    private final RetainedTextRow retainedText = new RetainedTextRow();

    RetainedLabelComponent(Component text) {
        super(text);
    }

    @Override
    public void draw(OwoUIGraphics graphics, int mouseX, int mouseY, float partialTicks, float delta) {
        // owo accounts for GUI scale, while retained components can add another matrix scale.
        // Derive the local offset which still maps to one framebuffer pixel.
        double verticalScale = Math.hypot(graphics.pose().m10(), graphics.pose().m11());
        double pixelOffset = 1.0 / (Minecraft.getInstance().getWindow().getGuiScale() * verticalScale);

        // drawText invokes the callback once per wrapped line, in order.
        this.retainedText.begin();

        graphics.push();
        try {
            graphics.translate(0, pixelOffset);
            this.drawText((renderX, renderY, text, shadow, color) -> this.retainedText.draw(
                graphics, this.textRenderer, text, renderX, renderY, color.argb(), shadow));
        } finally {
            graphics.pop();
        }
    }

    @Override
    public void drawTooltip(OwoUIGraphics graphics, int mouseX, int mouseY, float partialTicks, float delta) {
        if (!this.shouldDrawTooltip(mouseX, mouseY)) {
            return;
        }
        // owo-lib's LabelComponent passes styleAt(...) directly to GuiGraphicsExtractor.componentHoverEffect,
        // which throws NPE in MC 26.2 when the cursor sits inside the label bounds without a hovered glyph style.
        if (this.styleAt(mouseX - this.x, mouseY - this.y) != null) {
            super.drawTooltip(graphics, mouseX, mouseY, partialTicks, delta);
            return;
        }
        var tooltip = this.tooltip();
        if (tooltip != null && !tooltip.isEmpty()) {
            graphics.drawTooltip(this.textRenderer, mouseX, mouseY, tooltip);
        }
    }
}
