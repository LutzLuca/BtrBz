package com.github.lutzluca.btrbz.core.ui.kit;

import com.github.lutzluca.btrbz.compat.mc.GuiCompat;
import com.github.lutzluca.btrbz.compat.mc.InputCompat;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.util.ARGB;
import org.jetbrains.annotations.Nullable;

/**
 * Smooth vertical scroll viewport with deferred offset restoration and render-only translation.
 *
 * <p>Scrolling translates the child during rendering and pointer hit-testing via {@link #toChildY(double)}
 * instead of re-laying out the child subtree on every animation tick.</p>
 */
public class UiScrollView extends UiNode {
    private static final double WHEEL_SCROLL_DISTANCE = 15.0;
    private static final double SMOOTH_SCROLL_DURATION_SECONDS = 0.25;
    private static final double TICKS_PER_SECOND = 20.0;
    private static final int MINIMUM_THUMB_HEIGHT = 8;

    private final UiNode child;
    private final List<UiNode> childView;

    private UiInsets padding = UiInsets.ZERO;
    private int scrollbarThickness = UiTokens.density().scrollbarThickness();
    private int scrollbarColor = UiTokens.colors().scrollbar();
    private boolean interactive = true;

    private boolean laidOut;
    private double pendingRestoreOffset = Double.NaN;
    private double scrollOffset;
    private double currentScrollPosition;
    private double maxScroll;
    private double smoothScrollTimeRemaining;
    private boolean thumbCaptured;
    private double thumbDragOffsetY;
    private long scrollbarVisibleUntil;
    private BiConsumer<Double, Boolean> scrollListener = (_, _) -> {};

    public UiScrollView(UiSizing horizontal, UiSizing vertical, UiNode child) {
        this.horizontalSizing = Objects.requireNonNull(horizontal, "horizontal");
        this.verticalSizing = Objects.requireNonNull(vertical, "vertical");
        this.child = Objects.requireNonNull(child, "child");
        this.childView = List.of(child);
        this.attachChild(child);
    }

    public UiNode child() {
        return this.child;
    }

    public UiScrollView padding(UiInsets padding) {
        Objects.requireNonNull(padding, "padding");
        if (!this.padding.equals(padding)) {
            this.padding = padding;
            this.invalidateLayout();
        }
        return this;
    }

    public UiScrollView scrollbarThickness(int thickness) {
        this.scrollbarThickness = Math.max(1, thickness);
        return this;
    }

    public UiScrollView scrollbarColor(int argb) {
        this.scrollbarColor = argb;
        return this;
    }

    public UiScrollView interactive(boolean interactive) {
        this.interactive = interactive;
        if (!interactive) {
            this.thumbCaptured = false;
        }
        return this;
    }

    public boolean thumbCaptured() {
        return this.interactive && this.thumbCaptured;
    }

    public double maxScroll() {
        return this.maxScroll;
    }

    public double scrollOffset() {
        return Double.isNaN(this.pendingRestoreOffset) ? this.scrollOffset : this.pendingRestoreOffset;
    }

    public double currentScrollPosition() {
        return this.currentScrollPosition;
    }

    /** Restores an absolute offset, deferring clamping until the first layout knows maxScroll. */
    public UiScrollView restoreScrollOffset(double offset) {
        double safe = Math.max(0.0, offset);
        if (!this.laidOut) {
            this.pendingRestoreOffset = safe;
            return this;
        }
        this.pendingRestoreOffset = Double.NaN;
        this.scrollOffset = UiMath.clamp(safe, 0.0, this.maxScroll);
        this.currentScrollPosition = this.scrollOffset;
        this.smoothScrollTimeRemaining = 0.0;
        return this;
    }

    public void scrollToOffset(double offset, boolean instant) {
        if (!this.laidOut) {
            this.restoreScrollOffset(offset);
            return;
        }
        double target = UiMath.clamp(offset, 0.0, this.maxScroll);
        this.scrollBy(target - this.scrollOffset, instant, false);
    }

    public void scrollByPixels(double distance) {
        this.scrollBy(distance, true, true);
    }

    void reveal(UiNode target) {
        int top = target.y() - this.child.y();
        int bottom = top + target.height();
        int viewport = this.height - this.padding.vertical();
        if (top < this.scrollOffset) {
            this.scrollToOffset(top, true);
        } else if (bottom > this.scrollOffset + viewport) {
            this.scrollToOffset(bottom - viewport, true);
        }
    }

    public void flashScrollbar() {
        if (this.interactive && this.maxScroll > 0) {
            this.scrollbarVisibleUntil = System.currentTimeMillis() + 1250L;
        }
    }

    public void onScroll(BiConsumer<Double, Boolean> listener) {
        this.scrollListener = Objects.requireNonNull(listener, "listener");
    }

    public boolean isPointerOverScrollbar(double mouseX, double mouseY) {
        if (!this.interactive || this.maxScroll <= 0 || !this.isInBoundingBox(mouseX, mouseY)) {
            return false;
        }
        int stripStart = this.x + this.width - this.padding.right() - this.scrollbarThickness;
        return mouseX >= stripStart;
    }

    public boolean isPointerInsideViewport(double mouseX, double mouseY) {
        return this.isInBoundingBox(mouseX, mouseY) && !this.isPointerOverScrollbar(mouseX, mouseY);
    }

    @Override
    public List<? extends UiNode> children() {
        return this.childView;
    }

    @Override
    public double toChildY(double parentY) {
        return parentY + this.renderedOffset();
    }

    int renderedOffset() {
        return (int) Math.round(this.currentScrollPosition);
    }

    @Override
    protected int determineContentWidth(int availableWidth) {
        int innerW = Math.max(0, availableWidth - this.padding.horizontal());
        return this.child.measure(UiSize.of(innerW, Integer.MAX_VALUE / 4)).width() + this.padding.horizontal();
    }

    @Override
    protected int determineContentHeight(int resolvedWidth, int availableHeight) {
        int innerW = Math.max(0, resolvedWidth - this.padding.horizontal());
        int measured = this.child.measure(UiSize.of(innerW, Integer.MAX_VALUE / 4)).height();
        return Math.min(availableHeight, measured + this.padding.vertical());
    }

    @Override
    protected void onLayout() {
        int innerW = Math.max(0, this.width - this.padding.horizontal());
        int innerH = Math.max(0, this.height - this.padding.vertical());
        var childSize = this.child.measure(UiSize.of(innerW, Integer.MAX_VALUE / 4));
        this.maxScroll = Math.max(0.0, childSize.height() - innerH);
        this.laidOut = true;

        if (!Double.isNaN(this.pendingRestoreOffset)) {
            this.scrollOffset = UiMath.clamp(this.pendingRestoreOffset, 0.0, this.maxScroll);
            this.currentScrollPosition = this.scrollOffset;
            this.smoothScrollTimeRemaining = 0.0;
            this.pendingRestoreOffset = Double.NaN;
        } else {
            this.scrollOffset = UiMath.clamp(this.scrollOffset, 0.0, this.maxScroll);
            this.currentScrollPosition = UiMath.clamp(this.currentScrollPosition, 0.0, this.maxScroll);
        }

        // Child always stays anchored at the viewport top; scroll offset is applied via translation.
        this.child.layout(
            this.x + this.padding.left(),
            this.y + this.padding.top(),
            childSize.width(),
            childSize.height());
    }

    @Override
    public void update(float delta, int mouseX, int mouseY) {
        if (!this.visible) {
            return;
        }
        double elapsedSeconds = Math.max(0.0, delta) / TICKS_PER_SECOND;
        if (this.smoothScrollTimeRemaining > 0.0) {
            if (elapsedSeconds >= this.smoothScrollTimeRemaining) {
                this.currentScrollPosition = this.scrollOffset;
                this.smoothScrollTimeRemaining = 0.0;
            } else {
                double progress = elapsedSeconds / this.smoothScrollTimeRemaining;
                this.currentScrollPosition += (this.scrollOffset - this.currentScrollPosition) * progress;
                this.smoothScrollTimeRemaining -= elapsedSeconds;
            }
        }
        super.update(delta, mouseX, mouseY);
    }

    @Override
    public @Nullable UiNode childAt(double px, double py) {
        if (!this.isInBoundingBox(px, py)) {
            return null;
        }
        if (this.isPointerOverScrollbar(px, py)) {
            return this;
        }
        if (!this.interactive) {
            return null;
        }
        var hit = this.child.childAt(this.toChildX(px), this.toChildY(py));
        return hit != null ? hit : this;
    }

    @Override
    public boolean onMouseScroll(double mouseX, double mouseY, double amount) {
        if (!this.interactive || this.maxScroll <= 0) {
            return false;
        }
        double delta = -amount * WHEEL_SCROLL_DISTANCE;
        double target = UiMath.clamp(this.scrollOffset + delta, 0.0, this.maxScroll);
        if (target == this.scrollOffset) {
            return false;
        }
        this.scrollBy(delta, false, true);
        return true;
    }

    @Override
    public boolean onMouseDown(MouseButtonEvent event, boolean doubled) {
        if (!this.interactive || !this.isPointerOverScrollbar(event.x(), event.y())) {
            return false;
        }
        if (InputCompat.isPrimaryClick(event)) {
            int trackTop = this.y + this.padding.top();
            int trackHeight = Math.max(1, this.height - this.padding.vertical());
            int thumbHeight = this.thumbHeight(trackHeight);
            int thumbY = this.thumbY(trackTop, trackHeight, thumbHeight);
            if (event.y() >= thumbY && event.y() <= thumbY + thumbHeight) {
                this.thumbCaptured = true;
                this.thumbDragOffsetY = event.y() - thumbY;
                this.scrollbarVisibleUntil = System.currentTimeMillis() + 1500L;
            } else {
                double ratio = UiMath.clamp(
                    (event.y() - trackTop - thumbHeight / 2.0) / Math.max(1, trackHeight - thumbHeight),
                    0.0,
                    1.0);
                this.scrollBy(ratio * this.maxScroll - this.scrollOffset, true, true);
                this.thumbCaptured = true;
                this.thumbDragOffsetY = thumbHeight / 2.0;
            }
        }
        return true;
    }

    @Override
    public boolean onMouseDrag(MouseButtonEvent event, double deltaX, double deltaY) {
        if (!this.interactive || !this.thumbCaptured) {
            return false;
        }
        int trackTop = this.y + this.padding.top();
        int trackHeight = Math.max(1, this.height - this.padding.vertical());
        int thumbHeight = this.thumbHeight(trackHeight);
        int travel = Math.max(1, trackHeight - thumbHeight);
        double ratio = UiMath.clamp((event.y() - trackTop - this.thumbDragOffsetY) / travel, 0.0, 1.0);
        this.scrollBy(ratio * this.maxScroll - this.scrollOffset, true, true);
        return true;
    }

    @Override
    public void detach() {
        this.thumbCaptured = false;
        super.detach();
    }

    @Override
    public boolean onMouseUp(MouseButtonEvent event) {
        if (!this.thumbCaptured) {
            return false;
        }
        this.thumbCaptured = false;
        this.scrollbarVisibleUntil = System.currentTimeMillis() + 1500L;
        return true;
    }

    @Override
    public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
        if (!this.visible) {
            return;
        }
        super.draw(graphics, mouseX, mouseY, partialTick, delta);

        int clipLeft = this.x + this.padding.left();
        int clipTop = this.y + this.padding.top();
        int clipRight = this.x + this.width - this.padding.right();
        int clipBottom = this.y + this.height - this.padding.bottom();

        boolean pointerInViewport = this.interactive && this.isPointerInsideViewport(mouseX, mouseY)
            && !this.thumbCaptured;
        int childMouseX = pointerInViewport ? mouseX : this.x - 10_000;
        int childMouseY = pointerInViewport ? (int) Math.floor(this.toChildY(mouseY)) : this.y - 10_000;

        GuiCompat.pushConservativeScissor(graphics, clipLeft, clipTop, clipRight, clipBottom);
        graphics.pose().pushMatrix();
        try {
            float offset = this.renderedOffset();
            graphics.pose().translate(0f, -offset);
            if (this.child instanceof UiFlow flow && flow.isVertical()) {
                int visibleTop = clipTop + (int) Math.floor(offset);
                int visibleBottom = clipBottom + (int) Math.ceil(offset);
                flow.drawVisibleVerticalRange(
                    graphics, childMouseX, childMouseY, partialTick, delta, visibleTop, visibleBottom);
            } else {
                this.child.draw(graphics, childMouseX, childMouseY, partialTick, delta);
            }
        } finally {
            graphics.pose().popMatrix();
            GuiCompat.popScissor(graphics);
        }

        if (this.interactive && this.maxScroll > 0) {
            boolean active = this.thumbCaptured
                || this.isInBoundingBox(mouseX, mouseY)
                || System.currentTimeMillis() < this.scrollbarVisibleUntil;
            int color = active ? this.scrollbarColor : ARGB.multiplyAlpha(this.scrollbarColor, 0.35F);
            int trackHeight = Math.max(1, clipBottom - clipTop);
            int thumbHeight = this.thumbHeight(trackHeight);
            int thumbY = this.thumbY(clipTop, trackHeight, thumbHeight);
            int barX = clipRight - this.scrollbarThickness;
            graphics.fill(barX, thumbY, barX + this.scrollbarThickness, thumbY + thumbHeight, color);
        }
    }

    private void scrollBy(double delta, boolean instant, boolean showScrollbar) {
        double target = UiMath.clamp(this.scrollOffset + delta, 0.0, this.maxScroll);
        boolean changed = target != this.scrollOffset;
        this.scrollOffset = target;

        if (instant) {
            this.currentScrollPosition = target;
            this.smoothScrollTimeRemaining = 0.0;
        } else if (changed) {
            this.smoothScrollTimeRemaining = SMOOTH_SCROLL_DURATION_SECONDS;
        }

        if (showScrollbar) {
            this.scrollbarVisibleUntil = System.currentTimeMillis() + 1250L;
        }
        if (changed) {
            this.scrollListener.accept(this.scrollOffset, instant);
        }
    }

    private int thumbHeight(int trackHeight) {
        double contentH = trackHeight + this.maxScroll;
        if (contentH <= 0.0) {
            return trackHeight;
        }
        int proportional = (int) Math.round(trackHeight * (trackHeight / contentH));
        return Math.clamp(proportional, MINIMUM_THUMB_HEIGHT, trackHeight);
    }

    private int thumbY(int trackTop, int trackHeight, int thumbHeight) {
        if (this.maxScroll <= 0.0) {
            return trackTop;
        }
        double ratio = UiMath.clamp(this.currentScrollPosition / this.maxScroll, 0.0, 1.0);
        return trackTop + (int) Math.round(ratio * Math.max(0, trackHeight - thumbHeight));
    }
}
