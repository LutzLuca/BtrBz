package com.github.lutzluca.btrbz.compat.mc;

//? if >= 26.3 {
/*import com.mojang.renderpearl.api.pipeline.RenderPipeline;
*///?} else {
import com.mojang.blaze3d.pipeline.RenderPipeline;
//?}
import com.mojang.blaze3d.platform.cursor.CursorType;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.Arrays;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipPositioner;
import net.minecraft.client.gui.screens.inventory.tooltip.DefaultTooltipPositioner;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fc;

/** Isolated Minecraft GUI adapter keeping version-sensitive rendering calls out of UI components. */
public final class GuiCompat {
    private GuiCompat() {}

    public static void drawTooltip(
        GuiGraphicsExtractor graphics,
        List<ClientTooltipComponent> components,
        int x,
        int y
    ) {
        drawTooltip(graphics, components, x, y, DefaultTooltipPositioner.INSTANCE);
    }

    public static void drawTooltip(
        GuiGraphicsExtractor graphics,
        List<ClientTooltipComponent> components,
        int x,
        int y,
        ClientTooltipPositioner positioner
    ) {
        if (components.isEmpty()) {
            return;
        }
        //? if >= 26.3 {
        /*graphics.tooltip(
            Minecraft.getInstance().font,
            components,
            x,
            y,
            positioner,
            null,
            true);
        *///?} else {
        graphics.tooltip(
            Minecraft.getInstance().font,
            components,
            x,
            y,
            positioner,
            null);
        //?}
    }

    public static void drawTexture(
        GuiGraphicsExtractor graphics,
        Identifier texture,
        int x,
        int y,
        int width,
        int height,
        int sourceWidth,
        int sourceHeight,
        int color
    ) {
        graphics.blit(
            RenderPipelines.GUI_TEXTURED,
            texture,
            x,
            y,
            0,
            0,
            width,
            height,
            sourceWidth,
            sourceHeight,
            sourceWidth,
            sourceHeight,
            color);
    }

    public static void requestCursor(GuiGraphicsExtractor graphics, CursorType cursor) {
        graphics.requestCursor(cursor);
    }

    public static ScreenRectangle conservativeScissor(
        Matrix3x2fc pose,
        int left,
        int top,
        int right,
        int bottom
    ) {
        float m00 = pose.m00();
        float m10 = pose.m10();
        float m20 = pose.m20();
        float m01 = pose.m01();
        float m11 = pose.m11();
        float m21 = pose.m21();

        float tlX = m00 * left + m10 * top + m20;
        float tlY = m01 * left + m11 * top + m21;
        float brX = m00 * right + m10 * bottom + m20;
        float brY = m01 * right + m11 * bottom + m21;

        int minX = Mth.floor(Math.min(tlX, brX));
        int minY = Mth.floor(Math.min(tlY, brY));
        int maxX = Mth.ceil(Math.max(tlX, brX));
        int maxY = Mth.ceil(Math.max(tlY, brY));

        return new ScreenRectangle(minX, minY, Math.max(0, maxX - minX), Math.max(0, maxY - minY));
    }

    public static void pushConservativeScissor(
        GuiGraphicsExtractor graphics,
        int left,
        int top,
        int right,
        int bottom
    ) {
        graphics.scissorStack.push(conservativeScissor(graphics.pose(), left, top, right, bottom));
    }

    public static void popScissor(GuiGraphicsExtractor graphics) {
        graphics.disableScissor();
    }

    /** Draws a thick quad line segment using vanilla RenderPipelines.GUI (no custom shader pipelines). */
    public static void drawLineSegment(
        GuiGraphicsExtractor graphics,
        float x1,
        float y1,
        float x2,
        float y2,
        float thickness,
        int color
    ) {
        if (ARGB.alpha(color) == 0 || thickness <= 0f) {
            return;
        }
        float dx = x2 - x1;
        float dy = y2 - y1;
        float length = (float) Math.hypot(dx, dy);
        if (length < 1e-4f) {
            int half = Math.max(1, Math.round(thickness / 2f));
            graphics.fill(
                Math.round(x1) - half,
                Math.round(y1) - half,
                Math.round(x1) + half,
                Math.round(y1) + half,
                color);
            return;
        }

        float nx = -dy / length * (thickness / 2f);
        float ny = dx / length * (thickness / 2f);

        // Front-facing winding in screen coordinates (+Y down): top-left -> bottom-left -> bottom-right -> top-right.
        graphics.guiRenderState.addGuiElement(new LineQuadRenderState(
            new Matrix3x2f(graphics.pose()),
            graphics.scissorStack.peek(),
            x1 - nx,
            y1 - ny,
            x1 + nx,
            y1 + ny,
            x2 + nx,
            y2 + ny,
            x2 - nx,
            y2 - ny,
            color));
    }

    /** Precomputed thick-line segment quads that submit as a single {@link GuiElementRenderState}. */
    public static final class LineSegmentBatch {
        public static final LineSegmentBatch EMPTY = new LineSegmentBatch(
            new float[0], new int[0], 0, 0, 0, 0, 0);

        // 8 floats per quad: ax, ay, bx, by, cx, cy, dx, dy
        final float[] quads;
        final int[] colors;
        final int count;
        final int minX;
        final int minY;
        final int maxX;
        final int maxY;

        private LineSegmentBatch(
            float[] quads,
            int[] colors,
            int count,
            int minX,
            int minY,
            int maxX,
            int maxY
        ) {
            this.quads = quads;
            this.colors = colors;
            this.count = count;
            this.minX = minX;
            this.minY = minY;
            this.maxX = maxX;
            this.maxY = maxY;
        }

        public static LineSegmentBatch build(
            int[] x1,
            int[] y1,
            int[] x2,
            int[] y2,
            int[] colors,
            int count,
            float thickness
        ) {
            if (count <= 0 || thickness <= 0f) {
                return EMPTY;
            }
            float[] quads = new float[count * 8];
            int[] outColors = new int[count];
            int written = 0;
            float minX = Float.POSITIVE_INFINITY;
            float minY = Float.POSITIVE_INFINITY;
            float maxX = Float.NEGATIVE_INFINITY;
            float maxY = Float.NEGATIVE_INFINITY;
            float halfThickness = thickness / 2f;
            float dotHalf = Math.max(1f, Math.round(halfThickness));

            for (int i = 0; i < count; i++) {
                int color = colors[i];
                if (ARGB.alpha(color) == 0) {
                    continue;
                }
                float sx1 = x1[i];
                float sy1 = y1[i];
                float sx2 = x2[i];
                float sy2 = y2[i];
                float dx = sx2 - sx1;
                float dy = sy2 - sy1;
                float length = (float) Math.hypot(dx, dy);

                float ax;
                float ay;
                float bx;
                float by;
                float cx;
                float cy;
                float qdx;
                float qdy;
                if (length < 1e-4f) {
                    float rx = Math.round(sx1);
                    float ry = Math.round(sy1);
                    ax = rx - dotHalf;
                    ay = ry - dotHalf;
                    bx = rx - dotHalf;
                    by = ry + dotHalf;
                    cx = rx + dotHalf;
                    cy = ry + dotHalf;
                    qdx = rx + dotHalf;
                    qdy = ry - dotHalf;
                } else {
                    float nx = -dy / length * halfThickness;
                    float ny = dx / length * halfThickness;
                    ax = sx1 - nx;
                    ay = sy1 - ny;
                    bx = sx1 + nx;
                    by = sy1 + ny;
                    cx = sx2 + nx;
                    cy = sy2 + ny;
                    qdx = sx2 - nx;
                    qdy = sy2 - ny;
                }

                int base = written * 8;
                quads[base] = ax;
                quads[base + 1] = ay;
                quads[base + 2] = bx;
                quads[base + 3] = by;
                quads[base + 4] = cx;
                quads[base + 5] = cy;
                quads[base + 6] = qdx;
                quads[base + 7] = qdy;
                outColors[written++] = color;

                minX = Math.min(minX, Math.min(Math.min(ax, bx), Math.min(cx, qdx)));
                minY = Math.min(minY, Math.min(Math.min(ay, by), Math.min(cy, qdy)));
                maxX = Math.max(maxX, Math.max(Math.max(ax, bx), Math.max(cx, qdx)));
                maxY = Math.max(maxY, Math.max(Math.max(ay, by), Math.max(cy, qdy)));
            }

            if (written == 0) {
                return EMPTY;
            }
            return new LineSegmentBatch(
                quads, outColors, written,
                Mth.floor(minX), Mth.floor(minY), Mth.ceil(maxX), Mth.ceil(maxY));
        }

        public boolean isEmpty() {
            return this.count == 0;
        }
    }

    /** Precomputed axis-aligned rectangles that submit as a single {@link GuiElementRenderState}. */
    public static final class RectBatch {
        public static final RectBatch EMPTY = new RectBatch(new int[0], new int[0], 0, 0, 0, 0, 0);

        // 4 ints per rect: x0, y0, x1, y1
        final int[] coords;
        final int[] colors;
        final int count;
        final int minX;
        final int minY;
        final int maxX;
        final int maxY;

        private RectBatch(int[] coords, int[] colors, int count, int minX, int minY, int maxX, int maxY) {
            this.coords = coords;
            this.colors = colors;
            this.count = count;
            this.minX = minX;
            this.minY = minY;
            this.maxX = maxX;
            this.maxY = maxY;
        }

        public boolean isEmpty() {
            return this.count == 0;
        }

        public static final class Builder {
            private int[] coords;
            private int[] colors;
            private int count;
            private int minX = Integer.MAX_VALUE;
            private int minY = Integer.MAX_VALUE;
            private int maxX = Integer.MIN_VALUE;
            private int maxY = Integer.MIN_VALUE;

            public Builder(int initialCapacity) {
                int cap = Math.max(4, initialCapacity);
                this.coords = new int[cap * 4];
                this.colors = new int[cap];
            }

            public void add(int x0, int y0, int x1, int y1, int color) {
                if (x1 <= x0 || y1 <= y0 || ARGB.alpha(color) == 0) {
                    return;
                }
                if (this.count == this.colors.length) {
                    int next = this.colors.length * 2;
                    this.coords = Arrays.copyOf(this.coords, next * 4);
                    this.colors = Arrays.copyOf(this.colors, next);
                }
                int base = this.count * 4;
                this.coords[base] = x0;
                this.coords[base + 1] = y0;
                this.coords[base + 2] = x1;
                this.coords[base + 3] = y1;
                this.colors[this.count++] = color;
                this.minX = Math.min(this.minX, x0);
                this.minY = Math.min(this.minY, y0);
                this.maxX = Math.max(this.maxX, x1);
                this.maxY = Math.max(this.maxY, y1);
            }

            public RectBatch build() {
                if (this.count == 0) {
                    return EMPTY;
                }
                int[] outCoords = this.count == this.colors.length
                    ? this.coords
                    : Arrays.copyOf(this.coords, this.count * 4);
                int[] outColors = this.count == this.colors.length
                    ? this.colors
                    : Arrays.copyOf(this.colors, this.count);
                return new RectBatch(
                    outCoords, outColors, this.count, this.minX, this.minY, this.maxX, this.maxY);
            }
        }
    }

    /** Submits an entire precomputed {@link RectBatch} as a single {@link GuiElementRenderState}. */
    public static void drawRectBatch(
        GuiGraphicsExtractor graphics,
        RectBatch batch,
        int offsetX,
        int offsetY
    ) {
        if (batch.isEmpty()) {
            return;
        }
        var pose = new Matrix3x2f(graphics.pose());
        if (offsetX != 0 || offsetY != 0) {
            pose.translate(offsetX, offsetY);
        }
        graphics.guiRenderState.addGuiElement(new RectBatchRenderState(
            pose,
            graphics.scissorStack.peek(),
            batch));
    }

    private record RectBatchRenderState(
        Matrix3x2f pose,
        @Nullable ScreenRectangle scissorArea,
        RectBatch batch
    ) implements GuiElementRenderState {
        @Override
        public void buildVertices(VertexConsumer vertices) {
            int[] coords = this.batch.coords;
            int[] colors = this.batch.colors;
            int count = this.batch.count;
            for (int i = 0; i < count; i++) {
                int base = i * 4;
                emitQuad(
                    vertices, this.pose,
                    coords[base], coords[base + 1], coords[base + 2], coords[base + 3],
                    colors[i]);
            }
        }

        @Override
        public RenderPipeline pipeline() {
            return RenderPipelines.GUI;
        }

        @Override
        public TextureSetup textureSetup() {
            return TextureSetup.noTexture();
        }

        @Override
        public @Nullable ScreenRectangle bounds() {
            var rect = new ScreenRectangle(
                this.batch.minX,
                this.batch.minY,
                Math.max(1, this.batch.maxX - this.batch.minX),
                Math.max(1, this.batch.maxY - this.batch.minY))
                    .transformMaxBounds(this.pose);
            return this.scissorArea == null ? rect : this.scissorArea.intersection(rect);
        }
    }

    /** Submits an entire precomputed {@link LineSegmentBatch} as a single {@link GuiElementRenderState}. */
    public static void drawLineSegments(
        GuiGraphicsExtractor graphics,
        LineSegmentBatch batch,
        int offsetX,
        int offsetY
    ) {
        if (batch.isEmpty()) {
            return;
        }
        var pose = new Matrix3x2f(graphics.pose());
        if (offsetX != 0 || offsetY != 0) {
            pose.translate(offsetX, offsetY);
        }
        graphics.guiRenderState.addGuiElement(new LineBatchRenderState(
            pose,
            graphics.scissorStack.peek(),
            batch));
    }

    /**
     * Submits a non-overlapping rounded rectangle (with optional 1px border) as a single
     * {@link GuiElementRenderState}. Caller must ensure {@code insets.length >= radius}.
     */
    public static void drawRoundedRectBatch(
        GuiGraphicsExtractor graphics,
        int x,
        int y,
        int width,
        int height,
        int fillColor,
        int borderColor,
        int radius,
        int[] insets
    ) {
        assert insets.length >= radius : "insets.length must be >= radius";
        graphics.guiRenderState.addGuiElement(new RoundedRectRenderState(
            new Matrix3x2f(graphics.pose()),
            graphics.scissorStack.peek(),
            x,
            y,
            width,
            height,
            fillColor,
            borderColor,
            radius,
            insets));
    }

    private static void emitQuad(
        VertexConsumer vertices,
        Matrix3x2f pose,
        int x0,
        int y0,
        int x1,
        int y1,
        int color
    ) {
        vertices.addVertexWith2DPose(pose, x0, y0).setColor(color);
        vertices.addVertexWith2DPose(pose, x0, y1).setColor(color);
        vertices.addVertexWith2DPose(pose, x1, y1).setColor(color);
        vertices.addVertexWith2DPose(pose, x1, y0).setColor(color);
    }

    private record RoundedRectRenderState(
        Matrix3x2f pose,
        @Nullable ScreenRectangle scissorArea,
        int x,
        int y,
        int width,
        int height,
        int fillColor,
        int borderColor,
        int radius,
        int[] insets
    ) implements GuiElementRenderState {
        @Override
        public void buildVertices(VertexConsumer vertices) {
            boolean hasFill = ARGB.alpha(this.fillColor) != 0;
            boolean hasBorder = ARGB.alpha(this.borderColor) != 0 && this.width >= 3 && this.height >= 3;
            int r = this.radius;
            int midTop = this.y + r;
            int midBottom = this.y + this.height - r;

            if (!hasBorder) {
                if (!hasFill) {
                    return;
                }
                if (midBottom > midTop) {
                    emitQuad(vertices, this.pose, this.x, midTop, this.x + this.width, midBottom, this.fillColor);
                }
                for (int dy = 0; dy < r; dy++) {
                    int inset = this.insets[dy];
                    int left = this.x + inset;
                    int right = this.x + this.width - inset;
                    if (right > left) {
                        emitQuad(vertices, this.pose, left, this.y + dy, right, this.y + dy + 1, this.fillColor);
                        emitQuad(vertices, this.pose,
                            left, this.y + this.height - dy - 1, right, this.y + this.height - dy, this.fillColor);
                    }
                }
                return;
            }

            if (midBottom > midTop) {
                emitQuad(vertices, this.pose, this.x, midTop, this.x + 1, midBottom, this.borderColor);
                emitQuad(
                    vertices, this.pose,
                    this.x + this.width - 1, midTop, this.x + this.width, midBottom, this.borderColor);
                if (hasFill) {
                    emitQuad(
                        vertices, this.pose,
                        this.x + 1, midTop, this.x + this.width - 1, midBottom, this.fillColor);
                }
            }

            for (int dy = 0; dy < r; dy++) {
                int outerInset = this.insets[dy];
                int left = this.x + outerInset;
                int right = this.x + this.width - outerInset;
                if (right <= left) {
                    continue;
                }
                int topY = this.y + dy;
                int bottomY = this.y + this.height - 1 - dy;

                if (dy == 0) {
                    emitQuad(vertices, this.pose, left, topY, right, topY + 1, this.borderColor);
                    emitQuad(vertices, this.pose, left, bottomY, right, bottomY + 1, this.borderColor);
                    continue;
                }

                int prevInset = this.insets[dy - 1];
                int borderSpan = Math.max(1, prevInset - outerInset);
                int innerLeft = Math.min(right, left + borderSpan);
                int innerRight = Math.max(innerLeft, right - borderSpan);

                emitQuad(vertices, this.pose, left, topY, innerLeft, topY + 1, this.borderColor);
                emitQuad(vertices, this.pose, innerRight, topY, right, topY + 1, this.borderColor);
                emitQuad(vertices, this.pose, left, bottomY, innerLeft, bottomY + 1, this.borderColor);
                emitQuad(vertices, this.pose, innerRight, bottomY, right, bottomY + 1, this.borderColor);

                if (hasFill && innerRight > innerLeft) {
                    emitQuad(vertices, this.pose, innerLeft, topY, innerRight, topY + 1, this.fillColor);
                    emitQuad(vertices, this.pose, innerLeft, bottomY, innerRight, bottomY + 1, this.fillColor);
                }
            }
        }

        @Override
        public RenderPipeline pipeline() {
            return RenderPipelines.GUI;
        }

        @Override
        public TextureSetup textureSetup() {
            return TextureSetup.noTexture();
        }

        @Override
        public @Nullable ScreenRectangle bounds() {
            var rect = new ScreenRectangle(this.x, this.y, this.width, this.height)
                .transformMaxBounds(this.pose);
            return this.scissorArea == null ? rect : this.scissorArea.intersection(rect);
        }
    }

    private record LineBatchRenderState(
        Matrix3x2f pose,
        @Nullable ScreenRectangle scissorArea,
        LineSegmentBatch batch
    ) implements GuiElementRenderState {
        @Override
        public void buildVertices(VertexConsumer vertices) {
            float[] quads = this.batch.quads;
            int[] colors = this.batch.colors;
            int count = this.batch.count;
            for (int i = 0; i < count; i++) {
                int base = i * 8;
                int color = colors[i];
                vertices.addVertexWith2DPose(this.pose, quads[base], quads[base + 1]).setColor(color);
                vertices.addVertexWith2DPose(this.pose, quads[base + 2], quads[base + 3]).setColor(color);
                vertices.addVertexWith2DPose(this.pose, quads[base + 4], quads[base + 5]).setColor(color);
                vertices.addVertexWith2DPose(this.pose, quads[base + 6], quads[base + 7]).setColor(color);
            }
        }

        @Override
        public RenderPipeline pipeline() {
            return RenderPipelines.GUI;
        }

        @Override
        public TextureSetup textureSetup() {
            return TextureSetup.noTexture();
        }

        @Override
        public @Nullable ScreenRectangle bounds() {
            var rect = new ScreenRectangle(
                this.batch.minX,
                this.batch.minY,
                Math.max(1, this.batch.maxX - this.batch.minX),
                Math.max(1, this.batch.maxY - this.batch.minY))
                    .transformMaxBounds(this.pose);
            return this.scissorArea == null ? rect : this.scissorArea.intersection(rect);
        }
    }

    private record LineQuadRenderState(
        Matrix3x2f pose,
        @Nullable ScreenRectangle scissorArea,
        float ax,
        float ay,
        float bx,
        float by,
        float cx,
        float cy,
        float dx,
        float dy,
        int color
    ) implements GuiElementRenderState {
        @Override
        public void buildVertices(VertexConsumer vertices) {
            vertices.addVertexWith2DPose(this.pose, this.ax, this.ay).setColor(this.color);
            vertices.addVertexWith2DPose(this.pose, this.bx, this.by).setColor(this.color);
            vertices.addVertexWith2DPose(this.pose, this.cx, this.cy).setColor(this.color);
            vertices.addVertexWith2DPose(this.pose, this.dx, this.dy).setColor(this.color);
        }

        @Override
        public RenderPipeline pipeline() {
            return RenderPipelines.GUI;
        }

        @Override
        public TextureSetup textureSetup() {
            return TextureSetup.noTexture();
        }

        @Override
        public @Nullable ScreenRectangle bounds() {
            int minX = Mth.floor(Math.min(Math.min(this.ax, this.bx), Math.min(this.cx, this.dx)));
            int minY = Mth.floor(Math.min(Math.min(this.ay, this.by), Math.min(this.cy, this.dy)));
            int maxX = Mth.ceil(Math.max(Math.max(this.ax, this.bx), Math.max(this.cx, this.dx)));
            int maxY = Mth.ceil(Math.max(Math.max(this.ay, this.by), Math.max(this.cy, this.dy)));
            var rect = new ScreenRectangle(minX, minY, Math.max(1, maxX - minX), Math.max(1, maxY - minY))
                .transformMaxBounds(this.pose);
            return this.scissorArea == null ? rect : this.scissorArea.intersection(rect);
        }
    }
}
