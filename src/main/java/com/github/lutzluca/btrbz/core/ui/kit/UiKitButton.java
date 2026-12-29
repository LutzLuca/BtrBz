package com.github.lutzluca.btrbz.core.ui.kit;

import com.github.lutzluca.btrbz.compat.mc.InputCompat;
import com.github.lutzluca.btrbz.compat.mc.TextCompat;
import com.github.lutzluca.btrbz.core.ui.TextRenderRevision;
import com.github.lutzluca.btrbz.core.ui.UiText;
import com.github.lutzluca.btrbz.core.ui.style.UiDrawableIcon;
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
import org.jetbrains.annotations.Nullable;

/** Themed button with primary, standard, selected, subtle, and compact icon variants. */
public final class UiKitButton extends UiNode {
    public enum Variant {
        STANDARD,
        PRIMARY,
        SUBTLE,
        COMPACT,
        TAB,
        TOGGLE,
        CLOSE
    }

    private static final int ICON_GAP = 4;
    private static final int CONTENT_INSET = 4;

    private final Consumer<UiKitButton> action;
    private final @Nullable UiDrawableIcon icon;
    private final int iconSize;
    private final Variant variant;
    private final TextCompat.RetainedLine retained = new TextCompat.RetainedLine();

    private Component message;
    private boolean active = true;
    private boolean selected;
    private boolean leftAligned;

    private @Nullable Component cachedMessage;
    private FormattedCharSequence cachedText = FormattedCharSequence.EMPTY;
    private boolean cachedHasText;
    private int cachedRenderedWidth;
    private int cachedTextWidth = -1;
    private long cachedRevision = -1;

    private UiKitButton(
        Component message,
        Consumer<UiKitButton> action,
        @Nullable UiDrawableIcon icon,
        int iconSize,
        Variant variant
    ) {
        this.message = Objects.requireNonNull(message, "message");
        this.action = Objects.requireNonNull(action, "action");
        this.icon = icon;
        this.iconSize = Math.max(0, iconSize);
        this.variant = Objects.requireNonNull(variant, "variant");
        this.cursor(CursorTypes.POINTING_HAND);

        int height = switch (variant) {
            case COMPACT -> UiTokens.density().compactControlHeight();
            case SUBTLE, TAB, TOGGLE, CLOSE -> UiTokens.density().controlHeight();
            case STANDARD, PRIMARY -> UiTokens.density().controlHeight();
        };

        boolean iconOnly = icon != null && message.getString().isEmpty();
        if (iconOnly) {
            int size = variant == Variant.COMPACT ? 14 : height;
            this.sizing(UiSizing.fixed(size), UiSizing.fixed(size));
        } else {
            int pad = variant == Variant.COMPACT ? 4 : variant == Variant.SUBTLE ? 6 : 8;
            this.sizing(UiSizing.content(pad), UiSizing.fixed(height));
        }
    }

    public static UiKitButton text(String text, Runnable action) {
        return text(Component.literal(text), _ -> action.run());
    }

    public static UiKitButton text(Component text, Consumer<UiKitButton> action) {
        return new UiKitButton(text, action, null, 0, Variant.STANDARD);
    }

    public static UiKitButton primary(String text, Runnable action) {
        return new UiKitButton(Component.literal(text), _ -> action.run(), null, 0, Variant.PRIMARY);
    }

    public static UiKitButton subtle(String text, Runnable action) {
        return new UiKitButton(Component.literal(text), _ -> action.run(), null, 0, Variant.SUBTLE);
    }

    public static UiKitButton subtleWithIcon(UiDrawableIcon icon, int iconSize, String text, Runnable action) {
        return new UiKitButton(Component.literal(text), _ -> action.run(), icon, iconSize, Variant.SUBTLE);
    }

    public static UiKitButton textWithIcon(UiDrawableIcon icon, int iconSize, String text, Runnable action) {
        return new UiKitButton(Component.literal(text), _ -> action.run(), icon, iconSize, Variant.STANDARD);
    }

    public static UiKitButton toggle(String text, boolean selected, Runnable action) {
        return new UiKitButton(Component.literal(text), _ -> action.run(), null, 0, Variant.TOGGLE)
            .selected(selected);
    }

    public static UiKitButton close(Component description, Runnable action) {
        var button = new UiKitButton(Component.empty(), _ -> action.run(), UiIcons.CLOSE, 7, Variant.CLOSE);
        button.tooltip(description);
        return button;
    }

    public static UiKitButton tab(String text, Runnable action) {
        return new UiKitButton(Component.literal(text), _ -> action.run(), null, 0, Variant.TAB);
    }

    public static UiKitButton icon(UiDrawableIcon icon, int iconSize, Component description, Runnable action) {
        var button = new UiKitButton(Component.empty(), _ -> action.run(), icon, iconSize, Variant.STANDARD);
        button.tooltip(description);
        return button;
    }

    public static UiKitButton subtleIcon(UiDrawableIcon icon, int iconSize, Component description, Runnable action) {
        var button = new UiKitButton(Component.empty(), _ -> action.run(), icon, iconSize, Variant.SUBTLE);
        button.tooltip(description);
        return button;
    }

    public static UiKitButton compactIcon(UiDrawableIcon icon, int iconSize, Component description, Runnable action) {
        return compactIcon(icon, iconSize, Component.empty(), description, action);
    }

    public static UiKitButton compactIcon(
        UiDrawableIcon icon,
        int iconSize,
        Component text,
        Component description,
        Runnable action
    ) {
        var button = new UiKitButton(text, _ -> action.run(), icon, iconSize, Variant.COMPACT);
        button.tooltip(description);
        return button;
    }

    public Component message() {
        return this.message;
    }

    public UiKitButton message(Component message) {
        this.message = Objects.requireNonNull(message, "message");
        this.cachedMessage = null;
        this.invalidateLayout();
        return this;
    }

    public boolean active() {
        return this.active;
    }

    public UiKitButton active(boolean active) {
        this.active = active;
        this.cursor(active ? CursorTypes.POINTING_HAND : null);
        return this;
    }

    public UiKitButton selected(boolean selected) {
        this.selected = selected;
        return this;
    }

    public UiKitButton leftAligned(boolean leftAligned) {
        this.leftAligned = leftAligned;
        return this;
    }

    public void press() {
        if (!this.active) {
            return;
        }
        var client = Minecraft.getInstance();
        if (client != null && client.getSoundManager() != null) {
            client.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0f));
        }
        this.action.accept(this);
    }

    @Override
    protected int determineContentWidth(int availableWidth) {
        int textW = this.message.getString().isEmpty() ? 0 : Minecraft.getInstance().font.width(this.message);
        int iconW = this.icon == null ? 0 : this.iconSize;
        int gap = iconW > 0 && textW > 0 ? ICON_GAP : 0;
        return iconW + gap + textW;
    }

    @Override
    protected int determineContentHeight(int resolvedWidth, int availableHeight) {
        return this.variant == Variant.COMPACT
            ? UiTokens.density().compactControlHeight()
            : UiTokens.density().controlHeight();
    }

    @Override
    public boolean canFocus() {
        return this.active;
    }

    @Override
    public boolean onMouseDown(MouseButtonEvent event, boolean doubled) {
        if (this.active && InputCompat.isPrimaryClick(event)) {
            this.press();
            return true;
        }
        return false;
    }

    @Override
    public boolean onKeyPress(KeyEvent event) {
        if (this.active && InputCompat.isConfirmKey(event)) {
            this.press();
            return true;
        }
        return false;
    }

    @Override
    public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
        if (!this.visible) {
            return;
        }
        super.draw(graphics, mouseX, mouseY, partialTick, delta);
        var colors = UiTokens.colors();
        int radius = UiTokens.density().controlRadius();
        boolean hovered = this.active && this.isInBoundingBox(mouseX, mouseY);
        boolean focused = this.isKeyboardFocused();

        switch (this.variant) {
            case COMPACT -> {
                if (hovered || focused) {
                    UiKitSurfaces.drawRoundedRect(graphics, this.x, this.y, this.width, this.height,
                        colors.rowHover(), 2);
                }
                if (focused) {
                    graphics.outline(this.x, this.y, this.width, this.height, colors.focusRing());
                }
            }
            case SUBTLE -> {
                if (focused) {
                    UiKitSurfaces.drawBorderedRoundedRect(graphics, this.x, this.y, this.width, this.height,
                        colors.rowHover(), colors.focusRing(), radius);
                } else if (hovered || this.selected) {
                    UiKitSurfaces.drawRoundedRect(graphics, this.x, this.y, this.width, this.height,
                        this.selected ? colors.surfaceSelected() : colors.rowHover(), radius);
                }
            }
            case TAB -> {
                graphics.fill(this.x, this.y + this.height - 1, this.x + this.width, this.y + this.height,
                    colors.divider());
                if (hovered && !this.selected) {
                    graphics.fill(this.x, this.y + 1, this.x + this.width, this.y + this.height - 1,
                        colors.rowHover());
                }
                if (this.selected) {
                    graphics.fill(this.x + 2, this.y + this.height - 2, this.x + this.width - 2,
                        this.y + this.height, colors.accent());
                }
                if (focused) {
                    graphics.outline(this.x, this.y, this.width, this.height, colors.focusRing());
                }
            }
            case PRIMARY -> {
                int fill = !this.active
                    ? colors.surfaceDisabled()
                    : hovered ? colors.accentHover() : colors.accent();
                int border = !this.active
                    ? colors.borderSubtle()
                    : focused ? colors.textPrimary() : fill;
                UiKitSurfaces.drawBorderedRoundedRect(
                    graphics, this.x, this.y, this.width, this.height, fill, border, radius);
            }
            case TOGGLE -> {
                int fill = !this.active
                    ? colors.surfaceDisabled()
                    : this.selected
                        ? colors.surfaceSelected()
                        : hovered ? colors.surfaceHover() : colors.surfaceSubtle();
                int border = !this.active
                    ? colors.borderSubtle()
                    : focused
                        ? colors.focusRing()
                        : this.selected
                            ? UiTokens.withAlpha(colors.accent(), 0.72)
                            : hovered ? colors.borderHover() : colors.borderSubtle();
                UiKitSurfaces.drawBorderedRoundedRect(
                    graphics, this.x, this.y, this.width, this.height, fill, border, radius);
            }
            case CLOSE -> {
                if (hovered || focused) {
                    int fill = hovered ? UiTokens.withAlpha(colors.error(), 0.22) : colors.rowHover();
                    int border = focused ? colors.focusRing() : UiTokens.withAlpha(colors.error(), 0.55);
                    UiKitSurfaces.drawBorderedRoundedRect(
                        graphics, this.x, this.y, this.width, this.height, fill, border, radius);
                }
            }
            case STANDARD -> {
                int fill = !this.active
                    ? colors.surfaceDisabled()
                    : this.selected
                        ? colors.surfaceSelected()
                        : hovered ? colors.surfaceHover() : colors.surfaceRaised();
                int border = !this.active
                    ? colors.borderSubtle()
                    : focused
                        ? colors.focusRing()
                        : this.selected
                            ? UiTokens.withAlpha(colors.accent(), 0.65)
                            : hovered ? colors.borderHover() : colors.border();
                UiKitSurfaces.drawBorderedRoundedRect(
                    graphics, this.x, this.y, this.width, this.height, fill, border, radius);
            }
        }

        var font = Minecraft.getInstance().font;
        int iconW = this.icon == null ? 0 : this.iconSize;
        long revision = TextRenderRevision.current();

        if (this.cachedMessage != this.message
            || this.cachedTextWidth != this.width
            || this.cachedRevision != revision) {
            this.cachedMessage = this.message;
            this.cachedTextWidth = this.width;
            this.cachedRevision = revision;
            this.cachedHasText = !this.message.getString().isEmpty();
            int gap = this.icon != null && this.cachedHasText ? ICON_GAP : 0;
            int maxTextW = Math.max(0, this.width - CONTENT_INSET * 2 - iconW - gap);
            this.cachedText = this.cachedHasText
                ? UiText.ellipsize(this.message, maxTextW)
                : FormattedCharSequence.EMPTY;
            this.cachedRenderedWidth = this.cachedHasText ? font.width(this.cachedText) : 0;
        }

        boolean hasText = this.cachedHasText;
        int gap = this.icon != null && hasText ? ICON_GAP : 0;
        int contentW = iconW + gap + this.cachedRenderedWidth;
        int contentX = this.leftAligned
            ? this.x + CONTENT_INSET + 2
            : this.x + (this.width - contentW) / 2;

        int fg = !this.active
            ? colors.textDisabled()
            : this.variant == Variant.PRIMARY
                ? colors.onAccent()
                : this.variant == Variant.CLOSE
                    ? hovered ? colors.error() : colors.textSecondary()
                    : this.variant == Variant.TOGGLE
                        ? this.selected ? colors.textPrimary() : hovered ? colors.textSecondary() : colors.textMuted()
                        : hovered || focused || this.selected ? colors.textPrimary() : colors.textSecondary();

        if (this.icon != null) {
            this.icon.draw(graphics, contentX, this.y + (this.height - this.iconSize) / 2, this.iconSize, fg);
        }

        if (hasText) {
            this.retained.draw(graphics, font, this.cachedText,
                contentX + iconW + gap, this.y + (this.height - font.lineHeight) / 2, fg, false);
        }
    }
}
