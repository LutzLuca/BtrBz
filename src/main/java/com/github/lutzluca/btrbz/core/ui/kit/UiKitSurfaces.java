package com.github.lutzluca.btrbz.core.ui.kit;

import com.github.lutzluca.btrbz.compat.mc.GuiCompat;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.ARGB;

/** Non-overlapping rounded fills and subtle hairline borders built strictly on vanilla fills. */
public final class UiKitSurfaces {
    private static final int MAX_CACHED_RADIUS = 16;
    private static final int[][] CORNER_INSETS_CACHE = new int[MAX_CACHED_RADIUS + 1][];

    static {
        for (int r = 0; r <= MAX_CACHED_RADIUS; r++) {
            CORNER_INSETS_CACHE[r] = computeCornerInsets(r);
        }
    }

    private UiKitSurfaces() {}

    public static UiSurface roundedPanel(int color, int radius) {
        return (graphics, node) -> drawRoundedRect(
            graphics, node.x(), node.y(), node.width(), node.height(), color, radius);
    }

    public static UiSurface borderedCard(int fillColor, int borderColor, int radius) {
        return (graphics, node) -> drawBorderedRoundedRect(
            graphics, node.x(), node.y(), node.width(), node.height(), fillColor, borderColor, radius);
    }

    public static UiSurface defaultPanel() {
        return (graphics, node) -> {
            var colors = UiTokens.colors();
            var density = UiTokens.density();
            drawBorderedRoundedRect(
                graphics,
                node.x(),
                node.y(),
                node.width(),
                node.height(),
                colors.panelBackground(),
                colors.border(),
                density.panelRadius());
        };
    }

    public static UiSurface subtleCard() {
        return (graphics, node) -> {
            var colors = UiTokens.colors();
            var density = UiTokens.density();
            drawBorderedRoundedRect(
                graphics,
                node.x(),
                node.y(),
                node.width(),
                node.height(),
                colors.surfaceSubtle(),
                colors.borderSubtle(),
                density.panelRadius());
        };
    }

    public static UiSurface raisedCard() {
        return (graphics, node) -> {
            var colors = UiTokens.colors();
            var density = UiTokens.density();
            drawBorderedRoundedRect(
                graphics,
                node.x(),
                node.y(),
                node.width(),
                node.height(),
                colors.surfaceRaised(),
                colors.borderSubtle(),
                density.panelRadius());
        };
    }

    public static UiSurface itemBadge() {
        return (graphics, node) -> {
            var colors = UiTokens.colors();
            drawBorderedRoundedRect(
                graphics,
                node.x(),
                node.y(),
                node.width(),
                node.height(),
                UiTokens.withAlpha(0xFFFFFFFF, 0.06),
                colors.borderSubtle(),
                UiTokens.density().controlRadius());
        };
    }

    public static void drawBorderedRoundedRect(
        GuiGraphicsExtractor graphics,
        int x,
        int y,
        int width,
        int height,
        int fillColor,
        int borderColor,
        int radius
    ) {
        if (width <= 0 || height <= 0) {
            return;
        }
        int r = Math.clamp(radius, 0, Math.min(width, height) / 2);
        if (ARGB.alpha(borderColor) == 0 || width < 3 || height < 3) {
            drawRoundedRect(graphics, x, y, width, height, fillColor, r);
            return;
        }

        if (r == 0) {
            if (ARGB.alpha(fillColor) != 0) {
                graphics.fill(x + 1, y + 1, x + width - 1, y + height - 1, fillColor);
            }
            graphics.outline(x, y, width, height, borderColor);
            return;
        }

        GuiCompat.drawRoundedRectBatch(
            graphics, x, y, width, height, fillColor, borderColor, r, cornerInsets(r));
    }

    /** Draws a non-overlapping rounded rectangle as a single batched GUI render state. */
    public static void drawRoundedRect(
        GuiGraphicsExtractor graphics,
        int x,
        int y,
        int width,
        int height,
        int color,
        int radius
    ) {
        if (width <= 0 || height <= 0 || ARGB.alpha(color) == 0) {
            return;
        }

        int r = Math.clamp(radius, 0, Math.min(width, height) / 2);
        if (r == 0) {
            graphics.fill(x, y, x + width, y + height, color);
            return;
        }

        GuiCompat.drawRoundedRectBatch(
            graphics, x, y, width, height, color, 0, r, cornerInsets(r));
    }

    private static int[] cornerInsets(int radius) {
        if (radius <= MAX_CACHED_RADIUS) {
            return CORNER_INSETS_CACHE[radius];
        }
        return computeCornerInsets(radius);
    }

    private static int[] computeCornerInsets(int radius) {
        int[] insets = new int[radius];
        double rSq = (double) radius * radius;
        for (int dy = 0; dy < radius; dy++) {
            double dist = radius - dy - 0.5;
            int chord = (int) Math.round(Math.sqrt(Math.max(0.0, rSq - dist * dist)));
            insets[dy] = Math.max(0, radius - chord);
        }
        return insets;
    }
}
