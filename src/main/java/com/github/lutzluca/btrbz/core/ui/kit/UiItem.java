package com.github.lutzluca.btrbz.core.ui.kit;

import java.util.Objects;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.item.ItemStack;

/** Renders an ItemStack scaled cleanly to the node's box. */
public final class UiItem extends UiNode {
    private ItemStack stack;

    public UiItem(ItemStack stack, int size) {
        this.stack = Objects.requireNonNull(stack, "stack");
        this.sizing(UiSizing.fixed(size), UiSizing.fixed(size));
    }

    public UiItem stack(ItemStack stack) {
        this.stack = Objects.requireNonNull(stack, "stack");
        return this;
    }

    public ItemStack stack() {
        return this.stack;
    }

    @Override
    public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
        if (!this.visible) {
            return;
        }
        super.draw(graphics, mouseX, mouseY, partialTick, delta);
        if (this.stack.isEmpty() || this.width <= 0 || this.height <= 0) {
            return;
        }
        if (this.width == 16 && this.height == 16) {
            graphics.item(this.stack, this.x, this.y);
            return;
        }
        float scaleX = this.width / 16f;
        float scaleY = this.height / 16f;
        graphics.pose().pushMatrix();
        try {
            graphics.pose().translate(this.x, this.y);
            graphics.pose().scale(scaleX, scaleY);
            graphics.item(this.stack, 0, 0);
        } finally {
            graphics.pose().popMatrix();
        }
    }
}
