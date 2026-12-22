package com.github.lutzluca.btrbz.core.ui.kit;

import com.github.lutzluca.btrbz.compat.mc.TextCompat;
import com.github.lutzluca.btrbz.core.ui.TextRenderRevision;
import java.util.List;
import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/** Multi-line wrapped label backed by TextCompat.RetainedRow. */
public final class UiWrappedLabel extends UiNode {
    private static final int LINE_GAP = 2;

    private final TextCompat.RetainedRow retained = new TextCompat.RetainedRow();

    private Component text;
    private int color;
    private boolean shadow;

    private List<FormattedCharSequence> cachedLines = List.of();
    private Component cachedSource;
    private int cachedWidth = -1;
    private long cachedRevision = -1;

    public UiWrappedLabel(Component text, int color) {
        this.text = Objects.requireNonNull(text, "text");
        this.color = color;
        this.sizing(UiSizing.fill(100), UiSizing.content());
    }

    public UiWrappedLabel text(Component text) {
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

    public UiWrappedLabel color(int argb) {
        this.color = argb;
        return this;
    }

    public UiWrappedLabel shadow(boolean shadow) {
        this.shadow = shadow;
        return this;
    }

    @Override
    protected int determineContentWidth(int availableWidth) {
        return Math.min(Math.max(0, availableWidth), Minecraft.getInstance().font.width(this.text));
    }

    @Override
    protected int determineContentHeight(int resolvedWidth, int availableHeight) {
        var font = Minecraft.getInstance().font;
        var lines = this.resolveLines(Math.max(1, resolvedWidth));
        if (lines.isEmpty()) {
            return font.lineHeight;
        }
        return lines.size() * font.lineHeight + Math.max(0, lines.size() - 1) * LINE_GAP;
    }

    @Override
    public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
        if (!this.visible) {
            return;
        }
        super.draw(graphics, mouseX, mouseY, partialTick, delta);
        var font = Minecraft.getInstance().font;
        var lines = this.resolveLines(Math.max(1, this.width));
        this.retained.begin();
        int cursorY = this.y;
        for (var line : lines) {
            this.retained.draw(graphics, font, line, this.x, cursorY, this.color, this.shadow);
            cursorY += font.lineHeight + LINE_GAP;
        }
    }

    private List<FormattedCharSequence> resolveLines(int wrapWidth) {
        long revision = TextRenderRevision.current();
        if (this.cachedSource != this.text || this.cachedWidth != wrapWidth || this.cachedRevision != revision) {
            this.cachedSource = this.text;
            this.cachedWidth = wrapWidth;
            this.cachedRevision = revision;
            this.cachedLines = Minecraft.getInstance().font.split(this.text, wrapWidth);
        }
        return this.cachedLines;
    }
}
