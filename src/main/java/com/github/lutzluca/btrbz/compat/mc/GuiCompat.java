package com.github.lutzluca.btrbz.compat.mc;

//? if >= 26.3 {
/*import com.mojang.renderpearl.api.pipeline.RenderPipeline;
*///?} else {
import com.mojang.blaze3d.pipeline.RenderPipeline;
//?}
import com.mojang.blaze3d.platform.cursor.CursorType;
import com.mojang.blaze3d.vertex.VertexConsumer;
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
import org.joml.Vector2f;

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
        var topLeft = pose.transformPosition(left, top, new Vector2f());
        var bottomRight = pose.transformPosition(right, bottom, new Vector2f());

        int minX = Mth.floor(Math.min(topLeft.x, bottomRight.x));
        int minY = Mth.floor(Math.min(topLeft.y, bottomRight.y));
        int maxX = Mth.ceil(Math.max(topLeft.x, bottomRight.x));
        int maxY = Mth.ceil(Math.max(topLeft.y, bottomRight.y));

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
