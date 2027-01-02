package com.github.lutzluca.btrbz.core.ui.kit;

import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import org.jetbrains.annotations.Nullable;

/** Validated themed UiNode wrapper around vanilla EditBox. */
public final class UiTextBox extends UiNode {
    private static final int PAD_X = 6;
    private static final int HEIGHT = 22;

    private final EditBox editBox;
    private boolean invalid;
    private boolean editable = true;
    private Predicate<String> insertionFilter = _ -> true;
    private Consumer<String> onChanged = _ -> {};
    private Runnable onBlur = () -> {};
    private @Nullable Runnable onSubmit;
    private boolean syncing;

    public UiTextBox(String hint) {
        this.editBox = new EditBox(Minecraft.getInstance().font, 0, 0, 100, 10, Component.empty()) {
            @Override
            public void insertText(String text) {
                if (UiTextBox.this.insertionFilter.test(text)) {
                    super.insertText(text);
                }
            }
        };
        this.editBox.setBordered(false);
        this.editBox.setTextColor(UiTokens.colors().textPrimary());
        this.editBox.setHint(Component.literal(hint).withStyle(
            Style.EMPTY.withColor(UiTokens.colors().textMuted() & 0xFFFFFF)));
        this.editBox.setResponder(this::handleTextChange);
        this.sizing(UiSizing.fill(100), UiSizing.fixed(HEIGHT));
        this.cursor(CursorTypes.IBEAM);
    }

    public UiTextBox maxLength(int length) {
        this.editBox.setMaxLength(length);
        return this;
    }

    public UiTextBox insertionFilter(Predicate<String> filter) {
        this.insertionFilter = filter;
        return this;
    }

    public UiTextBox value(String value) {
        String safe = value == null ? "" : value;
        this.syncing = true;
        try {
            this.editBox.setValue(safe);
        } finally {
            this.syncing = false;
        }
        return this;
    }

    public String value() {
        return this.editBox.getValue();
    }

    public UiTextBox invalid(boolean invalid) {
        this.invalid = invalid;
        this.editBox.setTextColor(invalid ? UiTokens.colors().error() : UiTokens.colors().textPrimary());
        return this;
    }

    public UiTextBox editable(boolean editable) {
        this.editable = editable;
        this.editBox.setEditable(editable);
        this.cursor(editable ? CursorTypes.IBEAM : null);
        if (!editable) {
            this.editBox.setFocused(false);
        }
        return this;
    }

    public UiTextBox onChanged(Consumer<String> responder) {
        this.onChanged = responder == null ? _ -> {} : responder;
        return this;
    }

    public UiTextBox onBlur(Runnable onBlur) {
        this.onBlur = onBlur == null ? () -> {} : onBlur;
        return this;
    }

    public UiTextBox onSubmit(Runnable onSubmit) {
        this.onSubmit = onSubmit;
        return this;
    }

    private void handleTextChange(String next) {
        if (this.syncing) {
            return;
        }
        this.onChanged.accept(next);
    }

    public UiTextBox hint(Component hint) {
        this.editBox.setHint(hint);
        return this;
    }

    @Override
    protected void onLayout() {
        var font = Minecraft.getInstance().font;
        int innerH = Math.min(font.lineHeight + 2, Math.max(8, this.height - 4));
        this.editBox.setX(this.x + PAD_X);
        this.editBox.setY(this.y + (this.height - innerH) / 2 + 1);
        this.editBox.setWidth(Math.max(1, this.width - PAD_X * 2));
        this.editBox.setHeight(innerH);
    }

    @Override
    public boolean canFocus() {
        return this.editable;
    }

    @Override
    public void onFocusGained() {
        if (this.editable) {
            this.editBox.setFocused(true);
        }
    }

    @Override
    public void onFocusLost() {
        this.editBox.setFocused(false);
        this.onBlur.run();
    }

    @Override
    public boolean onMouseDown(MouseButtonEvent event, boolean doubled) {
        return this.editable && this.editBox.mouseClicked(event, doubled);
    }

    @Override
    public boolean onMouseDrag(MouseButtonEvent event, double deltaX, double deltaY) {
        return this.editable && this.editBox.mouseDragged(event, deltaX, deltaY);
    }

    @Override
    public boolean onMouseUp(MouseButtonEvent event) {
        return this.editable && this.editBox.mouseReleased(event);
    }

    @Override
    public boolean onKeyPress(KeyEvent event) {
        if (!this.editable) {
            return false;
        }
        if (this.onSubmit != null
            && (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER)) {
            this.onSubmit.run();
            return true;
        }
        return this.editBox.keyPressed(event);
    }

    @Override
    public boolean onCharTyped(CharacterEvent event) {
        return this.editable && this.editBox.charTyped(event);
    }

    @Override
    public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
        if (!this.visible) {
            return;
        }
        super.draw(graphics, mouseX, mouseY, partialTick, delta);
        var colors = UiTokens.colors();
        int border = this.invalid
            ? colors.error()
            : this.isFocused() ? colors.focusRing() : colors.border();
        UiKitSurfaces.drawBorderedRoundedRect(
            graphics, this.x, this.y, this.width, this.height,
            colors.surface(), border, UiTokens.density().controlRadius());
        this.editBox.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }
}
