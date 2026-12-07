package com.github.lutzluca.btrbz.core.ui;

import io.wispforest.owo.ui.component.ButtonComponent;
import io.wispforest.owo.ui.core.OwoUIGraphics;
import io.wispforest.owo.ui.core.Sizing;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;

/** Shared rounded button with text, an icon, or an icon followed by text. */
public final class UiButton extends ButtonComponent {
    private static final int ICON_SIZE = 16;
    private static final int ICON_GAP = 4;
    private static final int CONTENT_INSET = 3;

    private final @Nullable UiIcon icon;
    private final @Nullable Component description;
    private final boolean compact;
    private final RetainedText retainedText = new RetainedText();

    private boolean primary;
    private boolean selected;
    private boolean subtle;
    private boolean bottomAccent = true;
    private IntSupplier accent = () -> UiStyles.palette().accent();

    private @Nullable Component cachedMessage;
    private FormattedCharSequence cachedText = FormattedCharSequence.EMPTY;
    private int cachedTextWidth = -1;
    private long cachedTextRevision = -1;

    private UiButton(
        Component message,
        Consumer<ButtonComponent> action,
        @Nullable UiIcon icon,
        @Nullable Component description,
        boolean compact
    ) {
        super(message, action);
        this.icon = icon;
        this.description = description;
        this.compact = compact;
        this.textShadow(false);
        this.renderer((graphics, _, _) -> this.drawBackground(graphics));

        if (description != null) {
            this.bottomAccent = false;
            int width = compact && !message.getString().isEmpty()
                ? 7 + ICON_GAP + Minecraft.getInstance().font.width(message) + CONTENT_INSET * 2
                : compact ? 12 : 22;
            this.sizing(Sizing.fixed(width), Sizing.fixed(compact ? 12 : 22));
            this.tooltip(description);
        } else {
            // owo's content width already includes text and eight pixels of padding.
            // Reserve the icon and its gap through the remaining content padding.
            int padding = 8 + (icon == null ? 0 : (ICON_SIZE + ICON_GAP) / 2);
            this.sizing(Sizing.content(padding), Sizing.fixed(22));
        }
    }

    public static UiButton text(String text, Runnable action) {
        return text(Component.literal(text), _ -> action.run());
    }

    public static UiButton text(Component text, Consumer<ButtonComponent> action) {
        return new UiButton(text, action, null, null, false);
    }

    public static UiButton icon(UiIcon icon, Component description, Runnable action) {
        return new UiButton(Component.empty(), _ -> action.run(), icon, description, false);
    }

    public static UiButton iconText(UiIcon icon, Component text, Runnable action) {
        return new UiButton(text, _ -> action.run(), icon, null, false);
    }

    public static UiButton compactIcon(UiIcon icon, Component description, Runnable action) {
        return compactIcon(icon, Component.empty(), description, action);
    }

    public static UiButton compactIcon(UiIcon icon, Component text, Component description, Runnable action) {
        return new UiButton(text, _ -> action.run(), icon, description, true);
    }

    public static UiButton subtle(String text, Runnable action) {
        return subtle(Component.literal(text), action);
    }

    public static UiButton subtle(Component text, Runnable action) {
        var button = new UiButton(text, _ -> action.run(), null, null, false);
        button.subtle = true;
        button.bottomAccent = false;
        button.sizing(Sizing.content(6), Sizing.fixed(20));
        return button;
    }

    public static UiButton subtleIcon(UiIcon icon, Component description, Runnable action) {
        var button = new UiButton(Component.empty(), _ -> action.run(), icon, description, false);
        button.subtle = true;
        button.bottomAccent = false;
        button.sizing(Sizing.fixed(20), Sizing.fixed(20));
        return button;
    }

    @Override
    public void drawFocusHighlight(OwoUIGraphics graphics, int mouseX, int mouseY, float partialTicks, float delta) {
        super.drawFocusHighlight(graphics, mouseX, mouseY, partialTicks, delta);
        if (this.description != null && !this.isInBoundingBox(mouseX, mouseY)) {
            graphics.drawTooltip(Minecraft.getInstance().font,
                this.getRight(), this.getBottom(), this.tooltip());
        }
    }

    public UiButton primary(boolean primary) {
        this.primary = primary;
        return this;
    }

    public UiButton selected(boolean selected) {
        this.selected = selected;
        return this;
    }

    public UiButton accent(IntSupplier accent) {
        this.accent = accent;
        return this;
    }

    public UiButton bottomAccent(boolean visible) {
        this.bottomAccent = visible;
        return this;
    }

    private void drawBackground(OwoUIGraphics graphics) {
        if (this.compact) {
            if (this.active() && (this.isHovered() || this.isFocused())) {
                graphics.fill(this.getX(), this.getY(), this.getRight(), this.getBottom(),
                    UiStyles.palette().rowHover());
            }
            if (this.isFocused()) {
                graphics.drawRectOutline(this.getX(), this.getY(), this.getWidth(), this.getHeight(),
                    UiStyles.palette().accent());
            }
            return;
        }
        if (this.subtle) {
            boolean interactive = this.active() && (this.isHovered() || this.isFocused());
            if (this.isFocused()) {
                UiSurfaces.drawRoundedPanel(graphics, this.getX(), this.getY(), this.getWidth(), this.getHeight(),
                    UiStyles.palette().accent(), 3);
                UiSurfaces.drawRoundedPanel(graphics, this.getX() + 1, this.getY() + 1,
                    Math.max(0, this.getWidth() - 2), Math.max(0, this.getHeight() - 2),
                    UiStyles.palette().rowHover(), 2);
            } else if (interactive) {
                UiSurfaces.drawRoundedPanel(graphics, this.getX(), this.getY(), this.getWidth(), this.getHeight(),
                    UiStyles.palette().rowHover(), 3);
            }
            return;
        }
        var colors = UiStyles.buttons();
        boolean hover = this.isHovered();
        int color;

        if (!this.active()) {
            color = colors.disabled();
        } else if (this.primary) {
            color = hover ? colors.primaryHovered() : colors.primary();
        } else {
            color = this.selected
                ? hover ? colors.selectedHovered() : colors.selected()
                : hover ? colors.hovered() : colors.background();
        }

        int outline = this.isFocused() || this.selected && this.active()
            ? this.accent.getAsInt() : UiStyles.palette().outline();
        UiSurfaces.drawRoundedPanel(graphics, this.getX(), this.getY(), this.getWidth(), this.getHeight(),
            this.active() ? outline : colors.disabled(), 3);
        UiSurfaces.drawRoundedPanel(graphics, this.getX() + 1, this.getY() + 1,
            Math.max(0, this.getWidth() - 2), Math.max(0, this.getHeight() - 2), color, 2);

        if (this.bottomAccent) {
            int border = (this.primary || this.selected) && this.active()
                ? this.accent.getAsInt()
                : hover ? colors.borderHovered() : UiStyles.palette().outline();
            graphics.fill(this.getX() + 3, this.getBottom() - 1, this.getRight() - 3, this.getBottom(), border);
        }
        if (this.isFocused()) {
            graphics.drawRectOutline(this.getX(), this.getY(), this.getWidth(), this.getHeight(),
                UiStyles.palette().accent());
        }
    }

    @Override
    protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        var context = (OwoUIGraphics) graphics;
        this.renderer.draw(context, this, delta);

        var font = Minecraft.getInstance().font;
        var message = this.getMessage();
        int iconWidth = this.icon == null ? 0 : this.compact ? 7 : this.subtle ? 12 : ICON_SIZE;
        int gap = this.icon == null || message.getString().isEmpty() ? 0 : ICON_GAP;
        int textWidth = Math.max(0, this.getWidth() - CONTENT_INSET * 2 - iconWidth - gap);
        long revision = TextRenderRevision.current();

        if (this.cachedMessage != message || this.cachedTextWidth != textWidth || this.cachedTextRevision != revision) {
            this.cachedMessage = message;
            this.cachedTextWidth = textWidth;
            this.cachedTextRevision = revision;
            this.cachedText = UiText.ellipsize(message, textWidth);
        }

        int contentWidth = iconWidth + gap + font.width(this.cachedText);
        int contentX = this.getX() + (this.getWidth() - contentWidth) / 2;
        var colors = UiStyles.buttons();
        int color = this.compact || this.subtle
            ? !this.active()
                ? UiStyles.palette().textMuted()
                : this.isHovered() || this.isFocused()
                    ? UiStyles.palette().textPrimary()
                    : UiStyles.palette().textSecondary()
            : !this.active() ? colors.disabledText() : this.primary ? colors.primaryText() : colors.text();

        if (this.icon != null) {
            this.icon.draw(context, contentX, this.getY() + (this.getHeight() - iconWidth) / 2, iconWidth, color);
        }

        this.retainedText.draw(context, font, this.cachedText,
            contentX + iconWidth + gap, this.getY() + (this.getHeight() - 8) / 2, color, this.textShadow());
    }

    @Override
    protected MutableComponent createNarrationMessage() {
        return this.description == null
            ? super.createNarrationMessage()
            : Component.translatable("gui.narrate.button", this.description);
    }

}
