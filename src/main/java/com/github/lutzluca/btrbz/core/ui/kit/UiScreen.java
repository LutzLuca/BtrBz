package com.github.lutzluca.btrbz.core.ui.kit;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/** Vanilla Screen backed by UiHost and a root UiFlow container. */
public abstract class UiScreen extends Screen {
    private @Nullable UiHost<UiFlow> uiHost;

    protected UiScreen(Component title) {
        super(title);
    }

    protected abstract void build(UiFlow root);

    public @Nullable UiHost<UiFlow> uiHost() {
        return this.uiHost;
    }

    @Override
    protected void init() {
        super.init();
        if (this.uiHost != null) {
            this.uiHost.dispose();
        }
        var root = UiFlow.vertical(UiSizing.fill(), UiSizing.fill());
        this.uiHost = new UiHost<>(root, 0, 0, Math.max(1, this.width), Math.max(1, this.height));
        this.build(root);
        this.uiHost.ensureLayout();
    }

    protected boolean useBackgroundBlur() {
        return false;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        if (this.useBackgroundBlur() && this.minecraft != null && this.minecraft.level != null) {
            this.extractBlurredBackground(graphics);
        }
        if (this.uiHost != null) {
            this.uiHost.moveAndResize(0, 0, Math.max(1, this.width), Math.max(1, this.height));
            this.uiHost.render(graphics, mouseX, mouseY, partialTick);
            this.uiHost.renderTooltip(graphics, mouseX, mouseY);
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
        if (this.uiHost != null && this.uiHost.mouseClicked(click, doubled)) {
            return true;
        }
        return super.mouseClicked(click, doubled);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent click) {
        if (this.uiHost != null && this.uiHost.mouseReleased(click)) {
            return true;
        }
        return super.mouseReleased(click);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent click, double deltaX, double deltaY) {
        if (this.uiHost != null && this.uiHost.mouseDragged(click, deltaX, deltaY)) {
            return true;
        }
        return super.mouseDragged(click, deltaX, deltaY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (this.uiHost != null && this.uiHost.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount)) {
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (this.uiHost != null && this.uiHost.keyPressed(event)) {
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (this.uiHost != null && this.uiHost.charTyped(event)) {
            return true;
        }
        return super.charTyped(event);
    }

    @Override
    public void removed() {
        if (this.uiHost != null) {
            this.uiHost.dispose();
            this.uiHost = null;
        }
        super.removed();
    }
}
