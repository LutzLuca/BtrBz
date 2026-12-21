package com.github.lutzluca.btrbz.compat.mc;

import com.github.lutzluca.btrbz.core.ui.TextRenderRevision;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.state.gui.GuiTextRenderState;
import net.minecraft.util.ARGB;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3x2f;

/** Isolated retained-text submission adapter for version-stable GuiTextRenderState caching. */
public final class TextCompat {
    private TextCompat() {}

    public static final class RetainedLine {
        private @Nullable Font font;
        private @Nullable FormattedCharSequence text;
        private float m00;
        private float m01;
        private float m10;
        private float m11;
        private float m20;
        private float m21;
        private int x;
        private int y;
        private int color;
        private boolean dropShadow;
        private @Nullable ScreenRectangle scissor;
        private long textRevision = Long.MIN_VALUE;
        private @Nullable GuiTextRenderState state;

        public void draw(
            GuiGraphicsExtractor graphics,
            Font font,
            FormattedCharSequence text,
            int x,
            int y,
            int color,
            boolean dropShadow
        ) {
            if (ARGB.alpha(color) == 0) {
                return;
            }

            var pose = graphics.pose();
            var scissor = graphics.scissorStack.peek();
            long revision = TextRenderRevision.current();

            if (this.state == null
                || this.font != font
                || this.text != text
                || this.x != x
                || this.y != y
                || this.color != color
                || this.dropShadow != dropShadow
                || this.textRevision != revision
                || this.m00 != pose.m00()
                || this.m01 != pose.m01()
                || this.m10 != pose.m10()
                || this.m11 != pose.m11()
                || this.m20 != pose.m20()
                || this.m21 != pose.m21()
                || (this.scissor != scissor && !Objects.equals(this.scissor, scissor))) {
                var poseSnapshot = new Matrix3x2f(pose);
                this.font = font;
                this.text = text;
                this.m00 = pose.m00();
                this.m01 = pose.m01();
                this.m10 = pose.m10();
                this.m11 = pose.m11();
                this.m20 = pose.m20();
                this.m21 = pose.m21();
                this.x = x;
                this.y = y;
                this.color = color;
                this.dropShadow = dropShadow;
                this.scissor = scissor;
                this.textRevision = revision;
                this.state = new GuiTextRenderState(
                    font, text, poseSnapshot, x, y, color, 0, dropShadow, false, scissor);
            }

            graphics.guiRenderState.addText(this.state);
        }
    }

    public static final class RetainedRow {
        private final List<RetainedLine> slots = new ArrayList<>();
        private int next;

        public void begin() {
            this.next = 0;
        }

        public void draw(
            GuiGraphicsExtractor graphics,
            Font font,
            FormattedCharSequence text,
            int x,
            int y,
            int color,
            boolean dropShadow
        ) {
            if (this.next >= this.slots.size()) {
                this.slots.add(new RetainedLine());
            }
            this.slots.get(this.next++).draw(graphics, font, text, x, y, color, dropShadow);
        }
    }
}
