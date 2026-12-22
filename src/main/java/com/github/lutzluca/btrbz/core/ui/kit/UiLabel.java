package com.github.lutzluca.btrbz.core.ui.kit;

import com.github.lutzluca.btrbz.compat.mc.TextCompat;
import com.github.lutzluca.btrbz.core.ui.TextRenderRevision;
import com.github.lutzluca.btrbz.core.ui.UiText;
import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/** Retained single-line label backed by TextCompat. */
public final class UiLabel extends UiNode {
    private final TextCompat.RetainedLine retained = new TextCompat.RetainedLine();

    private Component text;
    private int color;
    private boolean shadow;
    private int maxWidth = Integer.MAX_VALUE;

    private FormattedCharSequence cachedText = FormattedCharSequence.EMPTY;
    private Component cachedSource;
    private int cachedLimit = -1;
    private long cachedRevision = -1;

    public UiLabel(Component text, int color) {
        this.text = Objects.requireNonNull(text, "text");
        this.color = color;
        this.sizing(UiSizing.content(), UiSizing.content());
    }

    public UiLabel text(Component text) {
        Objects.requireNonNull(text, "text");
        if (!this.text.equals(text)) {
            this.text = text;
            this.cachedSource = null;
            this.invalidateLayout();
        }
        return this;
    }

    public Component text() {
        return this.text;
    }

    public UiLabel color(int argb) {
        this.color = argb;
        return this;
    }

    public UiLabel shadow(boolean shadow) {
        this.shadow = shadow;
        return this;
    }

    public UiLabel maxWidth(int maxWidth) {
        int safe = Math.max(1, maxWidth);
        if (this.maxWidth != safe) {
            this.maxWidth = safe;
            this.cachedLimit = -1;
            this.invalidateLayout();
        }
        return this;
    }

    @Override
    protected int determineContentWidth(int availableWidth) {
        int limit = Math.min(this.maxWidth, Math.max(0, availableWidth));
        return Math.min(limit, Minecraft.getInstance().font.width(this.text));
    }

    @Override
    protected int determineContentHeight(int resolvedWidth, int availableHeight) {
        return Minecraft.getInstance().font.lineHeight;
    }

    @Override
    public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
        if (!this.visible) {
            return;
        }
        super.draw(graphics, mouseX, mouseY, partialTick, delta);
        var font = Minecraft.getInstance().font;
        int limit = Math.min(this.maxWidth, Math.max(0, this.width));
        long revision = TextRenderRevision.current();

        if (this.cachedSource != this.text || this.cachedLimit != limit || this.cachedRevision != revision) {
            this.cachedSource = this.text;
            this.cachedLimit = limit;
            this.cachedRevision = revision;
            this.cachedText = limit < font.width(this.text)
                ? UiText.ellipsize(this.text, limit)
                : this.text.getVisualOrderText();
        }

        int drawY = this.y + Math.max(0, (this.height - font.lineHeight) / 2);
        this.retained.draw(graphics, font, this.cachedText, this.x, drawY, this.color, this.shadow);
    }
}
