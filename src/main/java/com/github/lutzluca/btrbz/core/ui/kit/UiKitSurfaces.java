package com.github.lutzluca.btrbz.core.ui.kit;

import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.ARGB;

/** Non-overlapping rounded fills and subtle hairline borders built strictly on vanilla fills. */
public final class UiKitSurfaces {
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
                colors.border(),
                density.panelRadius());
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

        // Draw non-overlapping outer border pixels + inner fill so translucent fills never double-blend.
        int[] insets = cornerInsets(r);
        int midTop = y + r;
        int midBottom = y + height - r;

        if (midBottom > midTop) {
            graphics.fill(x, midTop, x + 1, midBottom, borderColor);
            graphics.fill(x + width - 1, midTop, x + width, midBottom, borderColor);
            if (ARGB.alpha(fillColor) != 0) {
                graphics.fill(x + 1, midTop, x + width - 1, midBottom, fillColor);
            }
        }

        for (int dy = 0; dy < r; dy++) {
            int outerInset = insets[dy];
            int left = x + outerInset;
            int right = x + width - outerInset;
            if (right <= left) {
                continue;
            }
            int topY = y + dy;
            int bottomY = y + height - 1 - dy;

            if (dy == 0) {
                graphics.fill(left, topY, right, topY + 1, borderColor);
                graphics.fill(left, bottomY, right, bottomY + 1, borderColor);
                continue;
            }

            int prevInset = insets[dy - 1];
            int borderSpan = Math.max(1, prevInset - outerInset);
            int innerLeft = Math.min(right, left + borderSpan);
            int innerRight = Math.max(innerLeft, right - borderSpan);

            graphics.fill(left, topY, innerLeft, topY + 1, borderColor);
            graphics.fill(innerRight, topY, right, topY + 1, borderColor);
            graphics.fill(left, bottomY, innerLeft, bottomY + 1, borderColor);
            graphics.fill(innerRight, bottomY, right, bottomY + 1, borderColor);

            if (ARGB.alpha(fillColor) != 0 && innerRight > innerLeft) {
                graphics.fill(innerLeft, topY, innerRight, topY + 1, fillColor);
                graphics.fill(innerLeft, bottomY, innerRight, bottomY + 1, fillColor);
            }
        }
    }

    /** Draws a non-overlapping rounded rectangle using pure vanilla fills. */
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

        int midTop = y + r;
        int midBottom = y + height - r;
        if (midBottom > midTop) {
            graphics.fill(x, midTop, x + width, midBottom, color);
        }

        int[] insets = cornerInsets(r);
        for (int dy = 0; dy < r; dy++) {
            int inset = insets[dy];
            int left = x + inset;
            int right = x + width - inset;
            if (right > left) {
                graphics.fill(left, y + dy, right, y + dy + 1, color);
                graphics.fill(left, y + height - dy - 1, right, y + height - dy, color);
            }
        }
    }

    private static int[] cornerInsets(int radius) {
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
