package com.github.lutzluca.btrbz.core.ui.kit;

import com.github.lutzluca.btrbz.compat.mc.InputCompat;
import com.github.lutzluca.btrbz.compat.mc.TextCompat;
import com.github.lutzluca.btrbz.core.ui.TextRenderRevision;
import com.github.lutzluca.btrbz.core.ui.UiText;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/** Flat chart-legend toggle using a horizontal line swatch styled with UiTokens. */
public final class UiKitLegendToggle extends UiNode {
    private static final int HEIGHT = 18;
    private static final int PAD_X = 5;
    private static final int SWATCH_WIDTH = 9;
    private static final int SWATCH_HEIGHT = 2;
    private static final int SWATCH_GAP = 5;

    private final String label;
    private final IntSupplier color;
    private final Consumer<Boolean> onToggle;
    private final TextCompat.RetainedLine retained = new TextCompat.RetainedLine();

    private boolean active;
    private FormattedCharSequence cachedText = FormattedCharSequence.EMPTY;
    private int cachedTextWidth = -1;
    private long cachedRevision = -1;

    public UiKitLegendToggle(
        String label,
        IntSupplier color,
        boolean active,
        Consumer<Boolean> onToggle
    ) {
        this.label = Objects.requireNonNull(label, "label");
        this.color = Objects.requireNonNull(color, "color");
        this.active = active;
        this.onToggle = Objects.requireNonNull(onToggle, "onToggle");
        this.sizing(UiSizing.content(), UiSizing.fixed(HEIGHT));
        this.cursor(CursorTypes.POINTING_HAND);
    }

    public boolean active() {
        return this.active;
    }

    public void active(boolean active) {
        this.active = active;
    }

    @Override
    protected int determineContentWidth(int availableWidth) {
        return PAD_X * 2 + SWATCH_WIDTH + SWATCH_GAP + Minecraft.getInstance().font.width(this.label);
    }

    @Override
    protected int determineContentHeight(int resolvedWidth, int availableHeight) {
        return HEIGHT;
    }

    @Override
    public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
        if (!this.visible) {
            return;
        }
        super.draw(graphics, mouseX, mouseY, partialTick, delta);
        var colors = UiTokens.colors();
        int swatch = this.color.getAsInt();
        boolean hovered = this.isInBoundingBox(mouseX, mouseY);
        boolean focused = this.isKeyboardFocused();

        if (hovered || focused) {
            UiKitSurfaces.drawRoundedRect(graphics, this.x, this.y, this.width, this.height, colors.rowHover(), 2);
        }
        if (focused) {
            graphics.outline(this.x, this.y, this.width, this.height, colors.focusRing());
        }

        int lineX = this.x + PAD_X;
        int lineY = this.y + (this.height - SWATCH_HEIGHT) / 2;
        int lineColor = this.active ? swatch : hovered ? colors.textSecondary() : colors.textMuted();
        graphics.fill(lineX, lineY, lineX + SWATCH_WIDTH, lineY + SWATCH_HEIGHT, lineColor);

        int maxTextWidth = Math.max(0, this.width - PAD_X * 2 - SWATCH_WIDTH - SWATCH_GAP);
        long revision = TextRenderRevision.current();
        if (this.cachedTextWidth != maxTextWidth || this.cachedRevision != revision) {
            this.cachedTextWidth = maxTextWidth;
            this.cachedRevision = revision;
            this.cachedText = UiText.ellipsize(Component.literal(this.label), maxTextWidth);
        }

        var font = Minecraft.getInstance().font;
        int textColor = this.active
            ? colors.textPrimary()
            : hovered ? colors.textSecondary() : colors.textMuted();
        this.retained.draw(graphics, font, this.cachedText,
            lineX + SWATCH_WIDTH + SWATCH_GAP, this.y + (this.height - font.lineHeight) / 2, textColor, false);
    }

    @Override
    public boolean canFocus() {
        return true;
    }

    @Override
    public boolean onMouseDown(MouseButtonEvent event, boolean doubled) {
        if (InputCompat.isPrimaryClick(event)) {
            this.toggle();
            return true;
        }
        return false;
    }

    @Override
    public boolean onKeyPress(KeyEvent event) {
        if (InputCompat.isConfirmKey(event)) {
            this.toggle();
            return true;
        }
        return false;
    }

    private void toggle() {
        this.active = !this.active;
        this.onToggle.accept(this.active);
    }
}
