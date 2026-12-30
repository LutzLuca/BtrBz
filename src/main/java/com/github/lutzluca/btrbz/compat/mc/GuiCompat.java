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

    /** Precomputed monochrome pixel-mask rectangles that submit as a single {@link GuiElementRenderState}. */
    public static final class MaskBatch {
        public static final MaskBatch EMPTY = new MaskBatch(new int[0], 0, 0, 0, 0, 0);

        // 4 ints per rect: x0, y0, x1, y1
        final int[] coords;
        final int count;
        final int minX;
        final int minY;
        final int maxX;
        final int maxY;

        private MaskBatch(int[] coords, int count, int minX, int minY, int maxX, int maxY) {
            this.coords = coords;
            this.count = count;
            this.minX = minX;
            this.minY = minY;
            this.maxX = maxX;
            this.maxY = maxY;
        }

        public static MaskBatch fromMask(String[] rows) {
            if (rows == null || rows.length == 0) {
                return EMPTY;
            }
            var builder = new Builder(rows.length * 2);
            for (int row = 0; row < rows.length; row++) {
                String line = rows[row];
                int col = 0;
                while (col < line.length()) {
                    if (line.charAt(col) != '#') {
                        col++;
                        continue;
                    }
                    int start = col;
                    while (col < line.length() && line.charAt(col) == '#') {
                        col++;
                    }
                    builder.add(start, row, col, row + 1);
                }
            }
            return builder.build();
        }

        public boolean isEmpty() {
            return this.count == 0;
        }

        public int count() {
            return this.count;
        }

        public int minX() {
            return this.minX;
        }

        public int minY() {
            return this.minY;
        }

        public int maxX() {
            return this.maxX;
        }

        public int maxY() {
            return this.maxY;
        }

        public int[] copyCoords() {
            return Arrays.copyOf(this.coords, this.count * 4);
        }

        public static final class Builder {
            private int[] coords;
            private int count;
            private int minX = Integer.MAX_VALUE;
            private int minY = Integer.MAX_VALUE;
            private int maxX = Integer.MIN_VALUE;
            private int maxY = Integer.MIN_VALUE;

            public Builder(int initialCapacity) {
                int cap = Math.max(4, initialCapacity);
                this.coords = new int[cap * 4];
            }

            public Builder add(int x0, int y0, int x1, int y1) {
                if (x1 <= x0 || y1 <= y0) {
                    return this;
                }
                if (this.count * 4 == this.coords.length) {
                    this.coords = Arrays.copyOf(this.coords, this.coords.length * 2);
                }
                int base = this.count * 4;
                this.coords[base] = x0;
                this.coords[base + 1] = y0;
                this.coords[base + 2] = x1;
                this.coords[base + 3] = y1;
                this.count++;
                this.minX = Math.min(this.minX, x0);
                this.minY = Math.min(this.minY, y0);
                this.maxX = Math.max(this.maxX, x1);
                this.maxY = Math.max(this.maxY, y1);
                return this;
            }

            public MaskBatch build() {
                if (this.count == 0) {
                    return EMPTY;
                }
                int[] outCoords = this.count * 4 == this.coords.length
                    ? this.coords
                    : Arrays.copyOf(this.coords, this.count * 4);
                return new MaskBatch(outCoords, this.count, this.minX, this.minY, this.maxX, this.maxY);
            }
        }
    }

    /** Submits a precomputed monochrome {@link MaskBatch} tinted with {@code color} as a single render state. */
    public static void drawMaskBatch(
        GuiGraphicsExtractor graphics,
        MaskBatch batch,
        int offsetX,
        int offsetY,
        int color
    ) {
        if (batch.isEmpty() || ARGB.alpha(color) == 0) {
            return;
        }
        var pose = new Matrix3x2f(graphics.pose());
        if (offsetX != 0 || offsetY != 0) {
            pose.translate(offsetX, offsetY);
        }
        graphics.guiRenderState.addGuiElement(new MaskBatchRenderState(
            pose,
            graphics.scissorStack.peek(),
            batch,
            color));
    }

    /** Submits two layered {@link MaskBatch} layers as a single {@link GuiElementRenderState}. */
    public static void drawTwoToneMaskBatch(
        GuiGraphicsExtractor graphics,
        MaskBatch primary,
        int primaryColor,
        MaskBatch secondary,
        int secondaryColor,
        int offsetX,
        int offsetY
    ) {
        boolean hasPrimary = !primary.isEmpty() && ARGB.alpha(primaryColor) != 0;
        boolean hasSecondary = !secondary.isEmpty() && ARGB.alpha(secondaryColor) != 0;
        if (!hasPrimary && !hasSecondary) {
            return;
        }
        if (!hasSecondary) {
            drawMaskBatch(graphics, primary, offsetX, offsetY, primaryColor);
            return;
        }
        if (!hasPrimary) {
            drawMaskBatch(graphics, secondary, offsetX, offsetY, secondaryColor);
            return;
        }
        var pose = new Matrix3x2f(graphics.pose());
        if (offsetX != 0 || offsetY != 0) {
            pose.translate(offsetX, offsetY);
        }
        graphics.guiRenderState.addGuiElement(new TwoToneMaskBatchRenderState(
            pose,
            graphics.scissorStack.peek(),
            primary,
            primaryColor,
            secondary,
            secondaryColor));
    }

    private static @Nullable ScreenRectangle computeBounds(
        Matrix3x2f pose,
        @Nullable ScreenRectangle scissorArea,
        int x,
        int y,
        int width,
        int height
    ) {
        var rect = new ScreenRectangle(x, y, width, height).transformMaxBounds(pose);
        return scissorArea == null ? rect : scissorArea.intersection(rect);
    }

    private record MaskBatchRenderState(
        Matrix3x2f pose,
        @Nullable ScreenRectangle scissorArea,
        @Nullable ScreenRectangle bounds,
        MaskBatch batch,
        int color
    ) implements GuiElementRenderState {
        private MaskBatchRenderState(
            Matrix3x2f pose,
            @Nullable ScreenRectangle scissorArea,
            MaskBatch batch,
            int color
        ) {
            this(
                pose,
                scissorArea,
                computeBounds(
                    pose,
                    scissorArea,
                    batch.minX,
                    batch.minY,
                    Math.max(1, batch.maxX - batch.minX),
                    Math.max(1, batch.maxY - batch.minY)),
                batch,
                color);
        }

        @Override
        public void buildVertices(VertexConsumer vertices) {
            emitMaskQuads(vertices, this.pose, this.batch, this.color);
        }

        @Override
        public RenderPipeline pipeline() {
            return RenderPipelines.GUI;
        }

        @Override
        public TextureSetup textureSetup() {
            return TextureSetup.noTexture();
        }
    }

    private record TwoToneMaskBatchRenderState(
        Matrix3x2f pose,
        @Nullable ScreenRectangle scissorArea,
        @Nullable ScreenRectangle bounds,
        MaskBatch primary,
        int primaryColor,
        MaskBatch secondary,
        int secondaryColor
    ) implements GuiElementRenderState {
        private TwoToneMaskBatchRenderState(
            Matrix3x2f pose,
            @Nullable ScreenRectangle scissorArea,
            MaskBatch primary,
            int primaryColor,
            MaskBatch secondary,
            int secondaryColor
        ) {
            this(
                pose,
                scissorArea,
                computeBounds(
                    pose,
                    scissorArea,
                    Math.min(primary.minX, secondary.minX),
                    Math.min(primary.minY, secondary.minY),
                    Math.max(1, Math.max(primary.maxX, secondary.maxX) - Math.min(primary.minX, secondary.minX)),
                    Math.max(1, Math.max(primary.maxY, secondary.maxY) - Math.min(primary.minY, secondary.minY))),
                primary,
                primaryColor,
                secondary,
                secondaryColor);
        }

        @Override
        public void buildVertices(VertexConsumer vertices) {
            emitMaskQuads(vertices, this.pose, this.primary, this.primaryColor);
            emitMaskQuads(vertices, this.pose, this.secondary, this.secondaryColor);
        }

        @Override
        public RenderPipeline pipeline() {
            return RenderPipelines.GUI;
        }

        @Override
        public TextureSetup textureSetup() {
            return TextureSetup.noTexture();
        }
    }

    private static void emitMaskQuads(VertexConsumer vertices, Matrix3x2f pose, MaskBatch batch, int color) {
        int[] coords = batch.coords;
        int count = batch.count;
        for (int i = 0; i < count; i++) {
            int base = i * 4;
            emitQuad(vertices, pose, coords[base], coords[base + 1], coords[base + 2], coords[base + 3], color);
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
        @Nullable ScreenRectangle bounds,
        RectBatch batch
    ) implements GuiElementRenderState {
        private RectBatchRenderState(
            Matrix3x2f pose,
            @Nullable ScreenRectangle scissorArea,
            RectBatch batch
        ) {
            this(
                pose,
                scissorArea,
                computeBounds(
                    pose,
                    scissorArea,
                    batch.minX,
                    batch.minY,
                    Math.max(1, batch.maxX - batch.minX),
                    Math.max(1, batch.maxY - batch.minY)),
                batch);
        }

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
        @Nullable ScreenRectangle bounds,
        int x,
        int y,
        int width,
        int height,
        int fillColor,
        int borderColor,
        int radius,
        int[] insets
    ) implements GuiElementRenderState {
        private RoundedRectRenderState(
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
        ) {
            this(
                pose,
                scissorArea,
                computeBounds(pose, scissorArea, x, y, width, height),
                x,
                y,
                width,
                height,
                fillColor,
                borderColor,
                radius,
                insets);
        }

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
    }

    private record LineBatchRenderState(
        Matrix3x2f pose,
        @Nullable ScreenRectangle scissorArea,
        @Nullable ScreenRectangle bounds,
        LineSegmentBatch batch
    ) implements GuiElementRenderState {
        private LineBatchRenderState(
            Matrix3x2f pose,
            @Nullable ScreenRectangle scissorArea,
            LineSegmentBatch batch
        ) {
            this(
                pose,
                scissorArea,
                computeBounds(
                    pose,
                    scissorArea,
                    batch.minX,
                    batch.minY,
                    Math.max(1, batch.maxX - batch.minX),
                    Math.max(1, batch.maxY - batch.minY)),
                batch);
        }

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
    }
}
