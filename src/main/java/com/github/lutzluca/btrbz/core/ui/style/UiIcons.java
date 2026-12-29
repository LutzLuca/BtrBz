package com.github.lutzluca.btrbz.core.ui.style;

import com.github.lutzluca.btrbz.BtrBz;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

/** Centralized semantic UI icons combining crisp pixel artwork and procedural primitives. */
public final class UiIcons {
    public static final UiDrawableIcon MOD_ICON = texture("icon.png", 1024);
    public static final UiDrawableIcon BELL = texture("textures/gui/alerts/bell.png", 7);
    public static final UiDrawableIcon ARCHIVE = texture("textures/gui/alerts/archive.png", 7);
    public static final UiDrawableIcon BOOKMARK = texture("textures/bookmark.png", 16);
    public static final UiDrawableIcon BOOKMARK_STAR = texture("textures/bookmark-star.png", 16);
    public static final UiDrawableIcon CLAIMABLE = texture("textures/claimable.png", 8);
    public static final UiDrawableIcon GREEN_CHECK = texture("textures/green-check.png", 16);
    public static final UiDrawableIcon RED_CROSS = texture("textures/red-cross.png", 16);
    public static final UiDrawableIcon PROTECTION_OVERRIDE = UiIcons::drawProtectionOverride;
    public static final UiDrawableIcon TRASH = texture("textures/trashcan.png", 32);
    public static final UiDrawableIcon REFRESH = UiIcons::drawRefresh;
    public static final UiDrawableIcon HELP = UiIcons::drawHelp;

    public static final UiDrawableIcon STATUS_BEST = UiIcons::drawStatusBest;
    public static final UiDrawableIcon STATUS_MATCHED = UiIcons::drawStatusMatched;
    public static final UiDrawableIcon STATUS_UNDERCUT = UiIcons::drawStatusUndercut;
    public static final UiDrawableIcon STATUS_UNKNOWN = UiIcons::drawStatusUnknown;

    public static final UiDrawableIcon CLOSE = UiIcons::drawClose;
    public static final UiDrawableIcon CHECK = UiIcons::drawCheck;
    public static final UiDrawableIcon PLUS = UiIcons::drawPlus;
    public static final UiDrawableIcon MINUS = UiIcons::drawMinus;
    public static final UiDrawableIcon CHEVRON_DOWN = UiIcons::drawChevronDown;
    public static final UiDrawableIcon CHEVRON_RIGHT = UiIcons::drawChevronRight;
    public static final UiDrawableIcon TRIANGLE_DOWN = UiIcons::drawTriangleDown;
    public static final UiDrawableIcon TRIANGLE_UP = UiIcons::drawTriangleUp;
    public static final UiDrawableIcon DRAG_GRIP = UiIcons::drawDragGrip;
    public static final UiDrawableIcon INSTANT = UiIcons::drawBolt;
    public static final UiDrawableIcon EDIT = UiIcons::drawSliders;
    public static final UiDrawableIcon EYE = UiIcons::drawEye;
    public static final UiDrawableIcon EYE_OFF = UiIcons::drawEyeOff;
    public static final UiDrawableIcon CLIPBOARD = UiIcons::drawClipboard;

    private static final String[] EYE_MASK = {
        ".........",
        ".........",
        "..#####..",
        ".#.###.#.",
        "#..###..#",
        ".#.###.#.",
        "..#####..",
        ".........",
        ".........",
    };

    private static final String[] EYE_OFF_MASK = {
        "#........",
        ".#.......",
        "..#.###..",
        ".#.#...#.",
        "#...#...#",
        ".#...#.#.",
        "..###.#..",
        ".......#.",
        "........#",
    };

    private UiIcons() {}

    private static UiDrawableIcon texture(String path, int sourceSize) {
        return UiDrawableIcon.texture(Identifier.fromNamespaceAndPath(BtrBz.MOD_ID, path), sourceSize);
    }

    private static void drawClose(GuiGraphicsExtractor graphics, int x, int y, int size, int color) {
        int pad = Math.max(1, size / 5);
        int span = Math.max(3, size - pad * 2);
        int left = x + (size - span) / 2;
        int top = y + (size - span) / 2;
        for (int i = 0; i < span; i++) {
            graphics.fill(left + i, top + i, left + i + 1, top + i + 1, color);
            graphics.fill(left + span - 1 - i, top + i, left + span - i, top + i + 1, color);
        }
    }

    private static void drawCheck(GuiGraphicsExtractor graphics, int x, int y, int size, int color) {
        int w = Math.max(5, size - 2);
        int ox = x + (size - w) / 2;
        int oy = y + (size - w) / 2;
        int midX = ox + w / 3;
        int midY = oy + w - 2;
        for (int i = 0; i <= w / 3; i++) {
            graphics.fill(ox + i, midY - w / 3 + i, ox + i + 1, midY - w / 3 + i + 1, color);
        }
        int rise = w - 1 - w / 3;
        for (int i = 0; i <= rise; i++) {
            graphics.fill(midX + i, midY - i, midX + i + 1, midY - i + 1, color);
        }
    }

    private static void drawPlus(GuiGraphicsExtractor graphics, int x, int y, int size, int color) {
        int pad = Math.max(1, size / 5);
        int midX = x + size / 2;
        int midY = y + size / 2;
        graphics.fill(x + pad, midY, x + size - pad, midY + 1, color);
        graphics.fill(midX, y + pad, midX + 1, y + size - pad, color);
    }

    private static void drawMinus(GuiGraphicsExtractor graphics, int x, int y, int size, int color) {
        int pad = Math.max(1, size / 5);
        int midY = y + size / 2;
        graphics.fill(x + pad, midY, x + size - pad, midY + 1, color);
    }

    private static void drawChevronDown(GuiGraphicsExtractor graphics, int x, int y, int size, int color) {
        int cx = x + size / 2;
        int cy = y + size / 2;
        graphics.fill(cx - 3, cy - 1, cx - 1, cy, color);
        graphics.fill(cx + 2, cy - 1, cx + 4, cy, color);
        graphics.fill(cx - 2, cy, cx, cy + 1, color);
        graphics.fill(cx + 1, cy, cx + 3, cy + 1, color);
        graphics.fill(cx - 1, cy + 1, cx + 2, cy + 2, color);
        graphics.fill(cx, cy + 2, cx + 1, cy + 3, color);
    }

    private static void drawChevronRight(GuiGraphicsExtractor graphics, int x, int y, int size, int color) {
        int cx = x + size / 2;
        int cy = y + size / 2;
        graphics.fill(cx - 1, cy - 3, cx, cy - 1, color);
        graphics.fill(cx - 1, cy + 2, cx, cy + 4, color);
        graphics.fill(cx, cy - 2, cx + 1, cy, color);
        graphics.fill(cx, cy + 1, cx + 1, cy + 3, color);
        graphics.fill(cx + 1, cy - 1, cx + 2, cy + 2, color);
        graphics.fill(cx + 2, cy, cx + 3, cy + 1, color);
    }

    private static void drawTriangleDown(GuiGraphicsExtractor graphics, int x, int y, int size, int color) {
        int cx = x + size / 2;
        int cy = y + size / 2;
        graphics.fill(cx - 2, cy - 1, cx + 3, cy, color);
        graphics.fill(cx - 1, cy, cx + 2, cy + 1, color);
        graphics.fill(cx, cy + 1, cx + 1, cy + 2, color);
    }

    private static void drawTriangleUp(GuiGraphicsExtractor graphics, int x, int y, int size, int color) {
        int cx = x + size / 2;
        int cy = y + size / 2;
        graphics.fill(cx, cy - 1, cx + 1, cy, color);
        graphics.fill(cx - 1, cy, cx + 2, cy + 1, color);
        graphics.fill(cx - 2, cy + 1, cx + 3, cy + 2, color);
    }

    private static void drawDragGrip(GuiGraphicsExtractor graphics, int x, int y, int size, int color) {
        int cx = x + size / 2;
        int top = y + Math.max(1, (size - 7) / 2);
        for (int row = 0; row < 3; row++) {
            int py = top + row * 3;
            graphics.fill(cx - 2, py, cx - 1, py + 1, color);
            graphics.fill(cx + 1, py, cx + 2, py + 1, color);
        }
    }

    private static void drawBolt(GuiGraphicsExtractor graphics, int x, int y, int size, int color) {
        int ox = x + (size - 5) / 2;
        int oy = y + (size - 7) / 2;
        graphics.fill(ox + 3, oy, ox + 5, oy + 1, color);
        graphics.fill(ox + 2, oy + 1, ox + 4, oy + 2, color);
        graphics.fill(ox + 1, oy + 2, ox + 3, oy + 3, color);
        graphics.fill(ox, oy + 3, ox + 5, oy + 4, color);
        graphics.fill(ox + 2, oy + 4, ox + 4, oy + 5, color);
        graphics.fill(ox + 1, oy + 5, ox + 3, oy + 6, color);
        graphics.fill(ox, oy + 6, ox + 2, oy + 7, color);
    }

    private static void drawRefresh(GuiGraphicsExtractor graphics, int x, int y, int size, int color) {
        int ox = x + (size - 8) / 2;
        int oy = y + (size - 8) / 2;
        // Circular open arc with top-right arrowhead.
        graphics.fill(ox + 2, oy, ox + 6, oy + 1, color);
        graphics.fill(ox + 1, oy + 1, ox + 2, oy + 2, color);
        graphics.fill(ox, oy + 2, ox + 1, oy + 6, color);
        graphics.fill(ox + 1, oy + 6, ox + 2, oy + 7, color);
        graphics.fill(ox + 2, oy + 7, ox + 6, oy + 8, color);
        graphics.fill(ox + 6, oy + 6, ox + 7, oy + 7, color);
        graphics.fill(ox + 7, oy + 5, ox + 8, oy + 6, color);
        // Arrowhead at top-right.
        graphics.fill(ox + 6, oy + 1, ox + 7, oy + 2, color);
        graphics.fill(ox + 5, oy + 2, ox + 8, oy + 3, color);
        graphics.fill(ox + 7, oy, ox + 8, oy + 2, color);
    }

    private static void drawHelp(GuiGraphicsExtractor graphics, int x, int y, int size, int color) {
        int ox = x + (size - 9) / 2;
        int oy = y + (size - 9) / 2;
        // Thin rounded ring with centered question mark.
        graphics.fill(ox + 2, oy, ox + 7, oy + 1, color);
        graphics.fill(ox + 2, oy + 8, ox + 7, oy + 9, color);
        graphics.fill(ox, oy + 2, ox + 1, oy + 7, color);
        graphics.fill(ox + 8, oy + 2, ox + 9, oy + 7, color);
        graphics.fill(ox + 1, oy + 1, ox + 2, oy + 2, color);
        graphics.fill(ox + 7, oy + 1, ox + 8, oy + 2, color);
        graphics.fill(ox + 1, oy + 7, ox + 2, oy + 8, color);
        graphics.fill(ox + 7, oy + 7, ox + 8, oy + 8, color);
        // "?" glyph inside.
        graphics.fill(ox + 3, oy + 2, ox + 6, oy + 3, color);
        graphics.fill(ox + 5, oy + 3, ox + 6, oy + 4, color);
        graphics.fill(ox + 4, oy + 4, ox + 5, oy + 5, color);
        graphics.fill(ox + 4, oy + 6, ox + 5, oy + 7, color);
    }

    private static void drawStatusBadge(GuiGraphicsExtractor graphics, int x, int y, int size, int badgeColor) {
        int ox = x + (size - 9) / 2;
        int oy = y + (size - 9) / 2;
        graphics.fill(ox + 2, oy, ox + 7, oy + 9, badgeColor);
        graphics.fill(ox + 1, oy + 1, ox + 8, oy + 8, badgeColor);
        graphics.fill(ox, oy + 2, ox + 9, oy + 7, badgeColor);
    }

    private static void drawStatusBest(GuiGraphicsExtractor graphics, int x, int y, int size, int ignoredColor) {
        var colors = UiTokens.colors();
        drawStatusBadge(graphics, x, y, size, colors.success());
        int ox = x + (size - 9) / 2;
        int oy = y + (size - 9) / 2;
        int ink = colors.onAccent();
        // Crisp checkmark inside the 9x9 badge.
        graphics.fill(ox + 2, oy + 4, ox + 3, oy + 5, ink);
        graphics.fill(ox + 3, oy + 5, ox + 4, oy + 6, ink);
        graphics.fill(ox + 4, oy + 5, ox + 5, oy + 6, ink);
        graphics.fill(ox + 5, oy + 4, ox + 6, oy + 5, ink);
        graphics.fill(ox + 6, oy + 3, ox + 7, oy + 4, ink);
    }

    private static void drawStatusMatched(GuiGraphicsExtractor graphics, int x, int y, int size, int ignoredColor) {
        var colors = UiTokens.colors();
        drawStatusBadge(graphics, x, y, size, colors.matched());
        int ox = x + (size - 9) / 2;
        int oy = y + (size - 9) / 2;
        int ink = colors.onAccent();
        // Crisp "=" equals bars signifying matched price.
        graphics.fill(ox + 2, oy + 3, ox + 7, oy + 4, ink);
        graphics.fill(ox + 2, oy + 5, ox + 7, oy + 6, ink);
    }

    private static void drawStatusUndercut(GuiGraphicsExtractor graphics, int x, int y, int size, int ignoredColor) {
        var colors = UiTokens.colors();
        drawStatusBadge(graphics, x, y, size, colors.warning());
        int ox = x + (size - 9) / 2;
        int oy = y + (size - 9) / 2;
        int ink = colors.onAccent();
        // Crisp "!" warning mark.
        graphics.fill(ox + 4, oy + 2, ox + 5, oy + 5, ink);
        graphics.fill(ox + 4, oy + 6, ox + 5, oy + 7, ink);
    }

    private static void drawStatusUnknown(GuiGraphicsExtractor graphics, int x, int y, int size, int ignoredColor) {
        var colors = UiTokens.colors();
        drawStatusBadge(graphics, x, y, size, colors.unknown());
        int ox = x + (size - 9) / 2;
        int oy = y + (size - 9) / 2;
        int ink = colors.onAccent();
        // Crisp "?" glyph.
        graphics.fill(ox + 3, oy + 2, ox + 6, oy + 3, ink);
        graphics.fill(ox + 5, oy + 3, ox + 6, oy + 4, ink);
        graphics.fill(ox + 4, oy + 4, ox + 5, oy + 5, ink);
        graphics.fill(ox + 4, oy + 6, ox + 5, oy + 7, ink);
    }

    private static final String[] CLIPBOARD_MASK = {
        "..###..",
        ".#...#.",
        ".#.###.",
        ".#...#.",
        ".#.###.",
        ".#...#.",
        ".#####.",
    };

    private static void drawClipboard(GuiGraphicsExtractor graphics, int x, int y, int size, int color) {
        drawMask(graphics, x + (size - 7) / 2, y + (size - 7) / 2, CLIPBOARD_MASK, color);
    }

    private static void drawEye(GuiGraphicsExtractor graphics, int x, int y, int size, int color) {
        drawMask(graphics, x + (size - 9) / 2, y + (size - 9) / 2, EYE_MASK, color);
    }

    private static void drawEyeOff(GuiGraphicsExtractor graphics, int x, int y, int size, int color) {
        drawMask(graphics, x + (size - 9) / 2, y + (size - 9) / 2, EYE_OFF_MASK, color);
    }

    /** Draws a pixel mask where '#' marks a filled pixel, merging horizontal runs into single fills. */
    private static void drawMask(GuiGraphicsExtractor graphics, int ox, int oy, String[] mask, int color) {
        for (int row = 0; row < mask.length; row++) {
            String line = mask[row];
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
                graphics.fill(ox + start, oy + row, ox + col, oy + row + 1, color);
            }
        }
    }

    private static final String[] PROTECTION_OVERRIDE_OUTLINE = {
        "...##...",
        "..#..#..",
        "..#..#..",
        ".#....#.",
        ".#....#.",
        "#......#",
        "#......#",
        "########",
    };

    private static final String[] PROTECTION_OVERRIDE_FILL = {
        "........",
        "...##...",
        "...##...",
        "..####..",
        "..####..",
        ".######.",
        ".######.",
        "........",
    };

    private static final String[] PROTECTION_OVERRIDE_MARK = {
        "........",
        "........",
        "...##...",
        "...##...",
        "...##...",
        "........",
        "...##...",
        "........",
    };

    private static void drawProtectionOverride(GuiGraphicsExtractor graphics, int x, int y, int size, int ignored) {
        int ox = x + (size - 8) / 2;
        int oy = y + (size - 8) / 2;
        drawMask(graphics, ox, oy, PROTECTION_OVERRIDE_OUTLINE, 0xFF2B1B06);
        drawMask(graphics, ox, oy, PROTECTION_OVERRIDE_FILL, UiTokens.colors().accent());
        drawMask(graphics, ox, oy, PROTECTION_OVERRIDE_MARK, 0xFF1A1205);
    }

    private static void drawSliders(GuiGraphicsExtractor graphics, int x, int y, int size, int color) {
        int pad = Math.max(1, size / 6);
        int left = x + pad;
        int right = x + size - pad;
        int span = Math.max(4, right - left);
        int top = y + Math.max(2, size / 4);
        int mid = y + size / 2;
        int bot = y + size - Math.max(2, size / 4) - 1;
        graphics.fill(left, top, right, top + 1, color);
        graphics.fill(left + span / 3, top - 1, left + span / 3 + 2, top + 2, color);
        graphics.fill(left, mid, right, mid + 1, color);
        graphics.fill(right - span / 3 - 2, mid - 1, right - span / 3, mid + 2, color);
        graphics.fill(left, bot, right, bot + 1, color);
        graphics.fill(left + span / 2 - 1, bot - 1, left + span / 2 + 1, bot + 2, color);
    }
}
