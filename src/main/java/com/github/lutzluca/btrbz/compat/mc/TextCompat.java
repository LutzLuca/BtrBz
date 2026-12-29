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
    private static int forcedDropShadowDepth;

    private TextCompat() {}

    /** Forces text drop shadows for the duration of {@code action} (e.g. over transparent widgets). */
    public static void withForcedDropShadow(boolean force, Runnable action) {
        if (!force) {
            action.run();
            return;
        }
        forcedDropShadowDepth++;
        try {
            action.run();
        } finally {
            forcedDropShadowDepth--;
        }
    }

    public static boolean isDropShadowForced() {
        return forcedDropShadowDepth > 0;
    }

    public static final class RetainedLine {
        private @Nullable Key key;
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

            boolean effectiveShadow = dropShadow || forcedDropShadowDepth > 0;
            var pose = graphics.pose();
            var scissor = graphics.scissorStack.peek();
            long revision = TextRenderRevision.current();

            if (this.key == null
                || !this.key.matches(font, text, pose, x, y, color, effectiveShadow, scissor, revision)) {
                var poseSnapshot = new Matrix3x2f(pose);
                this.key = new Key(font, text, poseSnapshot, x, y, color, effectiveShadow, scissor, revision);
                this.state = new GuiTextRenderState(
                    font, text, poseSnapshot, x, y, color, 0, effectiveShadow, false, scissor);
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

    private record Key(
        Font font,
        FormattedCharSequence text,
        Matrix3x2f pose,
        int x,
        int y,
        int color,
        boolean dropShadow,
        @Nullable ScreenRectangle scissor,
        long textRevision
    ) {
        boolean matches(
            Font otherFont,
            FormattedCharSequence otherText,
            Matrix3x2f otherPose,
            int otherX,
            int otherY,
            int otherColor,
            boolean otherDropShadow,
            @Nullable ScreenRectangle otherScissor,
            long otherRevision
        ) {
            return this.font == otherFont
                && this.text == otherText
                && this.x == otherX
                && this.y == otherY
                && this.color == otherColor
                && this.dropShadow == otherDropShadow
                && this.textRevision == otherRevision
                && this.pose.equals(otherPose)
                && Objects.equals(this.scissor, otherScissor);
        }
    }
}
