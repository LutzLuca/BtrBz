package com.github.lutzluca.btrbz.core.ui.kit;

import com.github.lutzluca.btrbz.compat.mc.InputCompat;
import com.github.lutzluca.btrbz.compat.mc.TextCompat;
import com.github.lutzluca.btrbz.core.ui.TextRenderRevision;
import com.github.lutzluca.btrbz.core.ui.UiText;
import com.github.lutzluca.btrbz.core.ui.style.UiIcons;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import java.util.Objects;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;

/** Compact themed checkbox control with keyboard activation and focus ring. */
public final class UiCheckbox extends UiNode {
    private static final int BOX_SIZE = 12;
    private static final int GAP = 6;
    private static final int HEIGHT = 18;

    private final Component label;
    private final Consumer<Boolean> onChanged;
    private final TextCompat.RetainedLine retained = new TextCompat.RetainedLine();

    private boolean checked;
    private boolean active = true;
    private FormattedCharSequence cachedLabel = FormattedCharSequence.EMPTY;
    private int cachedMaxWidth = -1;
    private long cachedRevision = -1;

    public UiCheckbox(Component label, boolean checked, Consumer<Boolean> onChanged) {
        this.label = Objects.requireNonNull(label, "label");
        this.checked = checked;
        this.onChanged = Objects.requireNonNull(onChanged, "onChanged");
        this.sizing(UiSizing.fill(100), UiSizing.fixed(HEIGHT));
        this.cursor(CursorTypes.POINTING_HAND);
    }

    public boolean checked() {
        return this.checked;
    }

    public UiCheckbox checked(boolean checked) {
        this.checked = checked;
        return this;
    }

    public UiCheckbox active(boolean active) {
        this.active = active;
        return this;
    }

    @Override
    protected int determineContentWidth(int availableWidth) {
        return BOX_SIZE + GAP + Minecraft.getInstance().font.width(this.label);
    }

    @Override
    protected int determineContentHeight(int resolvedWidth, int availableHeight) {
        return HEIGHT;
    }

    @Override
    public boolean canFocus() {
        return this.active;
    }

    @Override
    public boolean onMouseDown(MouseButtonEvent event, boolean doubled) {
        if (this.active && InputCompat.isPrimaryClick(event)) {
            this.toggle();
            return true;
        }
        return false;
    }

    @Override
    public boolean onKeyPress(KeyEvent event) {
        if (this.active && InputCompat.isConfirmKey(event)) {
            this.toggle();
            return true;
        }
        return false;
    }

    private void toggle() {
        this.checked = !this.checked;
        var client = Minecraft.getInstance();
        if (client != null && client.getSoundManager() != null) {
            client.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0f));
        }
        this.onChanged.accept(this.checked);
    }

    @Override
    public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
        if (!this.visible) {
            return;
        }
        super.draw(graphics, mouseX, mouseY, partialTick, delta);
        var colors = UiTokens.colors();
        boolean hovered = this.active && this.isInBoundingBox(mouseX, mouseY);
        boolean focused = this.isKeyboardFocused();

        int boxY = this.y + (this.height - BOX_SIZE) / 2;
        int fill = !this.active
            ? colors.surfaceDisabled()
            : this.checked
                ? hovered ? colors.accentHover() : colors.accent()
                : hovered ? colors.surfaceHover() : colors.surfaceRaised();
        int border = focused
            ? colors.focusRing()
            : this.checked ? fill : hovered ? colors.borderHover() : colors.border();

        UiKitSurfaces.drawBorderedRoundedRect(graphics, this.x, boxY, BOX_SIZE, BOX_SIZE, fill, border, 2);

        if (this.checked) {
            UiIcons.CHECK.draw(
                graphics,
                this.x + 1,
                boxY + 1,
                BOX_SIZE - 2,
                this.active ? colors.onAccent() : colors.textDisabled());
        }

        int textX = this.x + BOX_SIZE + GAP;
        int maxTextW = Math.max(0, this.width - BOX_SIZE - GAP);
        long revision = TextRenderRevision.current();
        if (this.cachedMaxWidth != maxTextW || this.cachedRevision != revision) {
            this.cachedMaxWidth = maxTextW;
            this.cachedRevision = revision;
            this.cachedLabel = UiText.ellipsize(this.label, maxTextW);
        }

        var font = Minecraft.getInstance().font;
        int textColor = !this.active
            ? colors.textDisabled()
            : hovered || focused ? colors.textPrimary() : colors.textSecondary();
        this.retained.draw(graphics, font, this.cachedLabel,
            textX, this.y + (this.height - font.lineHeight) / 2, textColor, false);
    }
}
