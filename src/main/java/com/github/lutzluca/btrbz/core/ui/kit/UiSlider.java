package com.github.lutzluca.btrbz.core.ui.kit;

import com.github.lutzluca.btrbz.compat.mc.InputCompat;
import com.github.lutzluca.btrbz.compat.mc.TextCompat;
import com.github.lutzluca.btrbz.core.ui.TextRenderRevision;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.DoubleFunction;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/**
 * Stepped themed slider that intentionally leaves mouse-wheel events to enclosing scroll containers.
 */
public final class UiSlider extends UiNode {
    private static final int HEIGHT = 24;
    private static final int TRACK_INSET = 6;
    private static final int THUMB_WIDTH = 6;

    private final double min;
    private final double max;
    private final double step;
    private final DoubleFunction<Component> formatter;
    private final Consumer<Double> onChanged;
    private final TextCompat.RetainedLine retained = new TextCompat.RetainedLine();

    private double value;
    private boolean active = true;
    private boolean dragging;
    private double cachedLabelValue = Double.NaN;
    private long cachedLabelRevision = -1;
    private FormattedCharSequence cachedLabelText = FormattedCharSequence.EMPTY;
    private int cachedLabelWidth;

    public UiSlider(
        double min,
        double max,
        double step,
        double initial,
        DoubleFunction<Component> formatter,
        Consumer<Double> onChanged
    ) {
        if (!Double.isFinite(step) || step <= 0.0) {
            throw new IllegalArgumentException("step must be positive");
        }
        this.min = min;
        this.max = Math.max(min, max);
        this.step = step;
        this.formatter = Objects.requireNonNull(formatter, "formatter");
        this.onChanged = Objects.requireNonNull(onChanged, "onChanged");
        this.value = UiMath.snap(initial, this.min, this.max, this.step);
        this.sizing(UiSizing.fill(100), UiSizing.fixed(HEIGHT));
        this.cursor(CursorTypes.POINTING_HAND);
    }

    public double value() {
        return this.value;
    }

    public UiSlider value(double next) {
        this.value = UiMath.snap(next, this.min, this.max, this.step);
        return this;
    }

    public UiSlider active(boolean active) {
        this.active = active;
        if (!active) {
            this.dragging = false;
        }
        return this;
    }

    @Override
    public boolean canFocus() {
        return this.active;
    }

    @Override
    public boolean onMouseDown(MouseButtonEvent event, boolean doubled) {
        if (!this.active || !InputCompat.isPrimaryClick(event)) {
            return false;
        }
        this.dragging = true;
        this.updateFromMouse(event.x());
        return true;
    }

    @Override
    public boolean onMouseDrag(MouseButtonEvent event, double deltaX, double deltaY) {
        if (!this.active || !this.dragging) {
            return false;
        }
        this.updateFromMouse(event.x());
        return true;
    }

    @Override
    public boolean onMouseUp(MouseButtonEvent event) {
        if (!this.dragging) {
            return false;
        }
        this.dragging = false;
        return true;
    }

    @Override
    public boolean onKeyPress(KeyEvent event) {
        if (!this.active) {
            return false;
        }
        if (event.key() == InputConstants.KEY_LEFT) {
            this.applySnapped(this.value - this.step);
            return true;
        }
        if (event.key() == InputConstants.KEY_RIGHT) {
            this.applySnapped(this.value + this.step);
            return true;
        }
        return false;
    }

    private void updateFromMouse(double mouseX) {
        int trackLeft = this.x + TRACK_INSET;
        int trackWidth = Math.max(1, this.width - TRACK_INSET * 2);
        double ratio = UiMath.clamp((mouseX - trackLeft) / trackWidth, 0.0, 1.0);
        this.applySnapped(this.min + ratio * (this.max - this.min));
    }

    private void applySnapped(double raw) {
        double snapped = UiMath.snap(raw, this.min, this.max, this.step);
        if (Double.compare(snapped, this.value) != 0) {
            this.value = snapped;
            this.onChanged.accept(this.value);
        }
    }

    @Override
    public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
        if (!this.visible) {
            return;
        }
        super.draw(graphics, mouseX, mouseY, partialTick, delta);
        var colors = UiTokens.colors();
        boolean hovered = this.active && (this.dragging || this.isInBoundingBox(mouseX, mouseY));
        boolean focused = this.isKeyboardFocused();

        int bg = !this.active
            ? colors.surfaceDisabled()
            : hovered ? colors.surfaceHover() : colors.surfaceRaised();
        int border = focused ? colors.focusRing() : hovered ? colors.borderHover() : colors.border();
        UiKitSurfaces.drawBorderedRoundedRect(
            graphics, this.x, this.y, this.width, this.height, bg, border, UiTokens.density().controlRadius());

        double ratio = this.max > this.min
            ? UiMath.clamp((this.value - this.min) / (this.max - this.min), 0.0, 1.0)
            : 0.0;
        int trackLeft = this.x + TRACK_INSET;
        int trackWidth = Math.max(1, this.width - TRACK_INSET * 2);
        int trackTop = this.y + this.height - 6;
        int fillW = (int) Math.round(trackWidth * ratio);

        graphics.fill(trackLeft, trackTop, trackLeft + trackWidth, trackTop + 2, colors.progressTrack());
        if (fillW > 0) {
            int barColor = !this.active
                ? colors.textDisabled()
                : hovered || focused ? colors.accentHover() : colors.accent();
            graphics.fill(trackLeft, trackTop, trackLeft + fillW, trackTop + 2, barColor);
        }

        int thumbWidth = 3;
        int thumbX = trackLeft + (int) Math.round(Math.max(0, trackWidth - thumbWidth) * ratio);
        int thumbTop = trackTop - 2;
        int thumbBottom = trackTop + 4;
        int thumbColor = !this.active
            ? colors.textDisabled()
            : hovered || focused ? colors.textPrimary() : colors.accentHover();
        graphics.fill(thumbX - 1, thumbTop, thumbX + thumbWidth + 1, thumbBottom, colors.surface());
        graphics.fill(thumbX, thumbTop, thumbX + thumbWidth, thumbBottom, thumbColor);

        var font = Minecraft.getInstance().font;
        long revision = TextRenderRevision.current();
        if (Double.compare(this.cachedLabelValue, this.value) != 0 || this.cachedLabelRevision != revision) {
            this.cachedLabelValue = this.value;
            this.cachedLabelRevision = revision;
            var label = this.formatter.apply(this.value);
            this.cachedLabelText = label.getVisualOrderText();
            this.cachedLabelWidth = font.width(this.cachedLabelText);
        }
        int textX = this.x + (this.width - this.cachedLabelWidth) / 2;
        int textY = this.y + 4;
        int textColor = this.active ? colors.textPrimary() : colors.textDisabled();
        this.retained.draw(graphics, font, this.cachedLabelText, textX, textY, textColor, false);
    }
}
