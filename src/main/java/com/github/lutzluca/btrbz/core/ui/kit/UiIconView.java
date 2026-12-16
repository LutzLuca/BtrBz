package com.github.lutzluca.btrbz.core.ui.kit;

import com.github.lutzluca.btrbz.core.ui.style.UiDrawableIcon;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import java.util.Objects;
import java.util.function.IntSupplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Renders a UiDrawableIcon centered inside its node bounds, decoupling visual size from hit target size. */
public final class UiIconView extends UiNode {
    private UiDrawableIcon icon;
    private int iconSize;
    private IntSupplier color;
    private boolean focusable;

    public UiIconView(UiDrawableIcon icon, int iconSize, int targetSize, IntSupplier color) {
        this.icon = Objects.requireNonNull(icon, "icon");
        this.iconSize = Math.max(1, iconSize);
        this.color = Objects.requireNonNull(color, "color");
        int box = Math.max(this.iconSize, targetSize);
        this.sizing(UiSizing.fixed(box), UiSizing.fixed(box));
    }

    public static UiIconView of(UiDrawableIcon icon, int size) {
        return new UiIconView(icon, size, size, () -> 0xFFFFFFFF);
    }

    public static UiIconView tinted(UiDrawableIcon icon, int iconSize, int targetSize, IntSupplier color) {
        return new UiIconView(icon, iconSize, targetSize, color);
    }

    public UiIconView icon(UiDrawableIcon icon) {
        this.icon = Objects.requireNonNull(icon, "icon");
        return this;
    }

    public UiIconView focusable(boolean focusable) {
        this.focusable = focusable;
        return this;
    }

    @Override
    public boolean canFocus() {
        return this.focusable;
    }

    @Override
    public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
        if (!this.visible) {
            return;
        }
        super.draw(graphics, mouseX, mouseY, partialTick, delta);
        int drawX = this.x + (this.width - this.iconSize) / 2;
        int drawY = this.y + (this.height - this.iconSize) / 2;
        this.icon.draw(graphics, drawX, drawY, this.iconSize, this.color.getAsInt());
        if (this.isKeyboardFocused()) {
            graphics.outline(this.x, this.y, this.width, this.height, UiTokens.colors().focusRing());
        }
    }
}
