package com.github.lutzluca.btrbz.core.ui.kit;

import com.github.lutzluca.btrbz.compat.mc.GuiCompat;
import java.util.List;
import java.util.Objects;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.jetbrains.annotations.Nullable;

/**
 * First-class scaled and conservatively clipped subtree.
 *
 * <p>Provides a single inverse coordinate mapping used by UiHost for rendering, hit testing,
 * focus, dragging, scrolling, and tooltips.</p>
 */
public class UiTransform extends UiNode {
    private final UiNode child;
    private final List<UiNode> childView;

    private int logicalWidth;
    private int logicalHeight;
    private double scale = 1.0;
    private boolean clip = true;
    private boolean interactive = true;

    public UiTransform(UiNode child, int logicalWidth, int logicalHeight, double scale) {
        this.child = Objects.requireNonNull(child, "child");
        this.childView = List.of(child);
        this.logicalWidth = Math.max(1, logicalWidth);
        this.logicalHeight = Math.max(1, logicalHeight);
        this.scale = sanitizeScale(scale);
        this.attachChild(child);
        this.syncSizing();
    }

    public UiNode child() {
        return this.child;
    }

    public int logicalWidth() {
        return this.logicalWidth;
    }

    public int logicalHeight() {
        return this.logicalHeight;
    }

    public double scale() {
        return this.scale;
    }

    public UiTransform clip(boolean clip) {
        this.clip = clip;
        return this;
    }

    public UiTransform interactive(boolean interactive) {
        this.interactive = interactive;
        return this;
    }

    public boolean interactive() {
        return this.interactive;
    }

    public void setTransform(int logicalWidth, int logicalHeight, double scale) {
        int safeW = Math.max(1, logicalWidth);
        int safeH = Math.max(1, logicalHeight);
        double safeScale = sanitizeScale(scale);
        if (this.logicalWidth != safeW || this.logicalHeight != safeH || this.scale != safeScale) {
            this.logicalWidth = safeW;
            this.logicalHeight = safeH;
            this.scale = safeScale;
            this.syncSizing();
        }
    }

    private void syncSizing() {
        int scaledW = Math.max(1, (int) Math.ceil(this.logicalWidth * this.scale));
        int scaledH = Math.max(1, (int) Math.ceil(this.logicalHeight * this.scale));
        this.sizing(UiSizing.fixed(scaledW), UiSizing.fixed(scaledH));
    }

    @Override
    public List<UiNode> children() {
        return this.childView;
    }

    @Override
    public double toChildX(double parentX) {
        return this.x + (parentX - this.x) / this.scale;
    }

    @Override
    public double toChildY(double parentY) {
        return this.y + (parentY - this.y) / this.scale;
    }

    @Override
    public double childScale() {
        return this.scale;
    }

    @Override
    protected void onLayout() {
        this.child.layout(this.x, this.y, this.logicalWidth, this.logicalHeight);
    }

    @Override
    public @Nullable UiNode childAt(double px, double py) {
        if (!this.isInBoundingBox(px, py)) {
            return null;
        }
        if (!this.interactive) {
            return this;
        }
        return super.childAt(px, py);
    }

    @Override
    public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
        if (!this.visible) {
            return;
        }

        int childMouseX = this.interactive ? (int) Math.floor(this.toChildX(mouseX)) : this.x - 1;
        int childMouseY = this.interactive ? (int) Math.floor(this.toChildY(mouseY)) : this.y - 1;

        boolean scaled = this.scale != 1.0;
        if (scaled) {
            graphics.pose().pushMatrix();
            graphics.pose().translate(this.x, this.y);
            graphics.pose().scale((float) this.scale, (float) this.scale);
            graphics.pose().translate(-this.x, -this.y);
        }
        try {
            this.drawBackdrop(graphics);

            if (this.clip) {
                GuiCompat.pushConservativeScissor(
                    graphics,
                    this.x,
                    this.y,
                    this.x + this.logicalWidth,
                    this.y + this.logicalHeight);
                try {
                    this.child.draw(graphics, childMouseX, childMouseY, partialTick, delta);
                } finally {
                    GuiCompat.popScissor(graphics);
                }
            } else {
                this.child.draw(graphics, childMouseX, childMouseY, partialTick, delta);
            }
        } finally {
            if (scaled) {
                graphics.pose().popMatrix();
            }
        }

        this.drawOverlay(graphics, mouseX, mouseY);
    }

    /** Hook for subclasses (such as WidgetSlotComponent) to draw scaled background chrome. */
    protected void drawBackdrop(GuiGraphicsExtractor graphics) {
        this.surface.draw(graphics, this);
    }

    /** Hook for subclasses to draw unscaled overlays such as selection handles. */
    protected void drawOverlay(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {}

    private static double sanitizeScale(double scale) {
        return Double.isFinite(scale) && scale > 0.01 ? scale : 1.0;
    }
}
