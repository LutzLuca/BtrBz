package com.github.lutzluca.btrbz.core.ui;

import com.github.lutzluca.btrbz.compat.mc.InputCompat;
import com.github.lutzluca.btrbz.core.ui.kit.UiHost;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiSize;
import io.wispforest.owo.ui.base.BaseUIComponent;
import io.wispforest.owo.ui.core.OwoUIGraphics;
import io.wispforest.owo.ui.core.Sizing;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;

/** Temporary owo adapter hosting a {@link UiNode} inside legacy screens during the migration stack. */
public final class UiHostOwoBridge extends BaseUIComponent {
    private final UiHost<UiNode> host;

    public UiHostOwoBridge(UiNode node) {
        this.host = new UiHost<>(node, 0, 0, 1, 1);
        this.sizing(Sizing.fill(100), Sizing.content());
    }

    public UiHostOwoBridge(UiNode node, Sizing horizontal, Sizing vertical) {
        this.host = new UiHost<>(node, 0, 0, 1, 1);
        this.sizing(horizontal, vertical);
    }

    @Override
    protected int determineHorizontalContentSize(Sizing sizing) {
        return Math.max(1, this.host.root().measure(UiSize.of(Integer.MAX_VALUE / 4, Integer.MAX_VALUE / 4)).width());
    }

    @Override
    protected int determineVerticalContentSize(Sizing sizing) {
        int availableW = this.width > 0 ? this.width : 260;
        return Math.max(1, this.host.root().measure(UiSize.of(availableW, Integer.MAX_VALUE / 4)).height());
    }

    @Override
    public void mount(io.wispforest.owo.ui.core.ParentUIComponent parent, int x, int y) {
        super.mount(parent, x, y);
        this.host.moveAndResize(this.x, this.y, Math.max(1, this.width), Math.max(1, this.height));
    }

    @Override
    public void dismount(DismountReason reason) {
        super.dismount(reason);
        if (reason == DismountReason.REMOVED) {
            this.host.dispose();
        }
    }

    @Override
    public boolean canFocus(FocusSource source) {
        return true;
    }

    @Override
    public void draw(OwoUIGraphics graphics, int mouseX, int mouseY, float partialTicks, float delta) {
        this.host.moveAndResize(this.x, this.y, Math.max(1, this.width), Math.max(1, this.height));
        this.host.render(graphics, mouseX, mouseY, partialTicks);
    }

    @Override
    public boolean shouldDrawTooltip(double mouseX, double mouseY) {
        return this.isInBoundingBox(mouseX, mouseY);
    }

    @Override
    public void drawTooltip(OwoUIGraphics graphics, int mouseX, int mouseY, float partialTicks, float delta) {
        this.host.renderTooltip(graphics, mouseX, mouseY);
    }

    @Override
    public boolean onMouseDown(MouseButtonEvent click, boolean doubled) {
        return this.host.mouseClicked(InputCompat.at(click, this.x + click.x(), this.y + click.y()), doubled);
    }

    @Override
    public boolean onMouseDrag(MouseButtonEvent click, double deltaX, double deltaY) {
        return this.host.mouseDragged(InputCompat.at(click, this.x + click.x(), this.y + click.y()), deltaX, deltaY);
    }

    @Override
    public boolean onMouseUp(MouseButtonEvent click) {
        return this.host.mouseReleased(InputCompat.at(click, this.x + click.x(), this.y + click.y()));
    }

    @Override
    public boolean onMouseScroll(double mouseX, double mouseY, double amount) {
        return this.host.mouseScrolled(this.x + mouseX, this.y + mouseY, 0.0, amount);
    }

    @Override
    public boolean onKeyPress(KeyEvent input) {
        return this.host.keyPressed(input);
    }

    @Override
    public boolean onCharTyped(CharacterEvent input) {
        return this.host.charTyped(input);
    }
}
