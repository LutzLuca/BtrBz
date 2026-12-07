package com.github.lutzluca.btrbz.core.ui;

import com.github.lutzluca.btrbz.core.appearance.UiPalette;
import com.mojang.blaze3d.platform.InputConstants;
import io.wispforest.owo.ui.base.BaseUIComponent;
import io.wispforest.owo.ui.core.CursorStyle;
import io.wispforest.owo.ui.core.OwoUIGraphics;
import io.wispforest.owo.ui.core.Sizing;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/** Flat chart-legend toggle using a horizontal line swatch with no pill container. */
public final class UiLegendToggle extends BaseUIComponent {
    private static final int HEIGHT = 18;
    private static final int PAD_X = 5;
    private static final int SWATCH_WIDTH = 9;
    private static final int SWATCH_HEIGHT = 2;
    private static final int SWATCH_GAP = 5;

    private final String label;
    private final IntSupplier color;
    private final Consumer<Boolean> onToggle;
    private final RetainedText retainedText = new RetainedText();

    private boolean active;
    private FormattedCharSequence cachedText = FormattedCharSequence.EMPTY;
    private int cachedTextWidth = -1;
    private long cachedRevision = -1;

    public UiLegendToggle(
        String label,
        IntSupplier color,
        boolean active,
        Consumer<Boolean> onToggle
    ) {
        this.label = Objects.requireNonNull(label, "label");
        this.color = Objects.requireNonNull(color, "color");
        this.active = active;
        this.onToggle = Objects.requireNonNull(onToggle, "onToggle");
        this.sizing(Sizing.content(), Sizing.fixed(HEIGHT));
        this.cursorStyle(CursorStyle.HAND);
    }

    public boolean active() {
        return this.active;
    }

    public void active(boolean active) {
        this.active = active;
    }

    @Override
    protected int determineHorizontalContentSize(Sizing sizing) {
        return PAD_X * 2 + SWATCH_WIDTH + SWATCH_GAP + Minecraft.getInstance().font.width(this.label);
    }

    @Override
    protected int determineVerticalContentSize(Sizing sizing) {
        return HEIGHT;
    }

    @Override
    public void draw(OwoUIGraphics graphics, int mouseX, int mouseY, float partialTicks, float delta) {
        var palette = UiStyles.palette();
        int swatch = this.color.getAsInt();
        boolean hovered = this.isInBoundingBox(mouseX, mouseY);
        boolean focused = this.focusHandler() != null && this.focusHandler().focused() == this;

        if (hovered || focused) {
            UiSurfaces.drawRoundedPanel(graphics, this.x, this.y, this.width, this.height, palette.rowHover(), 2);
        }
        if (focused) {
            graphics.drawRectOutline(this.x, this.y, this.width, this.height, palette.accent());
        }

        int lineX = this.x + PAD_X;
        int lineY = this.y + (this.height - SWATCH_HEIGHT) / 2;
        int lineColor = this.active
            ? swatch
            : UiPalette.blend(palette.surface(), palette.outline(), hovered ? 0.90 : 0.65);
        graphics.fill(lineX, lineY, lineX + SWATCH_WIDTH, lineY + SWATCH_HEIGHT, lineColor);

        int maxTextWidth = Math.max(0, this.width - PAD_X * 2 - SWATCH_WIDTH - SWATCH_GAP);
        long revision = TextRenderRevision.current();
        if (this.cachedTextWidth != maxTextWidth || this.cachedRevision != revision) {
            this.cachedTextWidth = maxTextWidth;
            this.cachedRevision = revision;
            this.cachedText = UiText.ellipsize(Component.literal(this.label), maxTextWidth);
        }

        int textColor = this.active
            ? palette.textPrimary()
            : hovered ? palette.textSecondary() : palette.textMuted();
        this.retainedText.draw(graphics, Minecraft.getInstance().font, this.cachedText,
            lineX + SWATCH_WIDTH + SWATCH_GAP, this.y + (this.height - 8) / 2, textColor, false);
    }

    @Override
    public boolean canFocus(FocusSource source) {
        return true;
    }

    @Override
    public boolean onMouseDown(MouseButtonEvent event, boolean doubled) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            this.toggle();
            return true;
        }
        return super.onMouseDown(event, doubled);
    }

    @Override
    public boolean onKeyPress(KeyEvent event) {
        if (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_SPACE
            || event.key() == InputConstants.KEY_NUMPADENTER) {
            this.toggle();
            return true;
        }
        return super.onKeyPress(event);
    }

    private void toggle() {
        this.active = !this.active;
        this.onToggle.accept(this.active);
    }
}
