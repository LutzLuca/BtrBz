package com.github.lutzluca.btrbz.core.ui.style;

import com.github.lutzluca.btrbz.BtrBz;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

/**
 * Unified dual-layer icon registry:
 * Layer A holds native 8x8 hard-pixel slot corner badges.
 * Layer B holds integer-grid monochrome pixel masks (5px to 11px) aligned to Minecraft's bitmap font.
 */
public final class UiIcons {
    // Layer A: native 8x8 slot corner overlays
    public static final UiDrawableIcon BOOKMARK = texture("textures/gui/slot/bookmark_off.png", 8);
    public static final UiDrawableIcon BOOKMARK_STAR = texture("textures/gui/slot/bookmark_on.png", 8);
    public static final UiDrawableIcon CLAIMABLE = texture("textures/gui/slot/claimable.png", 8);
    public static final UiDrawableIcon GREEN_CHECK = texture("textures/gui/slot/protection_ok.png", 8);
    public static final UiDrawableIcon RED_CROSS = texture("textures/gui/slot/protection_block.png", 8);
    public static final UiDrawableIcon PROTECTION_OVERRIDE = texture("textures/gui/slot/protection_override.png", 8);

    // Layer B: two-layer 9x9 semantic status badges
    public static final UiDrawableIcon STATUS_BEST = UiIcons::drawStatusBest;
    public static final UiDrawableIcon STATUS_MATCHED = UiIcons::drawStatusMatched;
    public static final UiDrawableIcon STATUS_UNDERCUT = UiIcons::drawStatusUndercut;
    public static final UiDrawableIcon STATUS_UNKNOWN = UiIcons::drawStatusUnknown;

    // Layer B: 5x5 / 7x7 micro chrome icons
    public static final UiDrawableIcon DOT_FILLED = mask(new String[]{
        ".###.",
        "#####",
        "#####",
        "#####",
        ".###.",
    });

    public static final UiDrawableIcon DOT_OUTLINE = mask(new String[]{
        ".###.",
        "#...#",
        "#...#",
        "#...#",
        ".###.",
    });

    public static final UiDrawableIcon MARKER_RIGHT = mask(new String[]{
        "#....",
        "##...",
        "###..",
        "####.",
        "###..",
        "##...",
        "#....",
    });

    public static final UiDrawableIcon CHEVRON_DOWN = mask(new String[]{
        ".......",
        ".......",
        "#.....#",
        "##...##",
        ".##.##.",
        "..###..",
        "...#...",
    });

    public static final UiDrawableIcon CHEVRON_RIGHT = mask(new String[]{
        "..#....",
        "..##...",
        "...##..",
        "....##.",
        "...##..",
        "..##...",
        "..#....",
    });

    public static final UiDrawableIcon TRIANGLE_DOWN = mask(new String[]{
        ".......",
        ".......",
        ".#####.",
        "..###..",
        "...#...",
        ".......",
        ".......",
    });

    public static final UiDrawableIcon TRIANGLE_UP = mask(new String[]{
        ".......",
        ".......",
        "...#...",
        "..###..",
        ".#####.",
        ".......",
        ".......",
    });

    public static final UiDrawableIcon CLOSE = mask(new String[]{
        "#.....#",
        ".#...#.",
        "..#.#..",
        "...#...",
        "..#.#..",
        ".#...#.",
        "#.....#",
    });

    public static final UiDrawableIcon CHECK = mask(new String[]{
        ".......",
        "......#",
        ".....#.",
        "#...#..",
        ".#.#...",
        "..#....",
        ".......",
    });

    public static final UiDrawableIcon PLUS = mask(new String[]{
        ".......",
        "...#...",
        "...#...",
        ".#####.",
        "...#...",
        "...#...",
        ".......",
    });

    public static final UiDrawableIcon MINUS = mask(new String[]{
        ".......",
        ".......",
        ".......",
        ".#####.",
        ".......",
        ".......",
        ".......",
    });

    public static final UiDrawableIcon ARROW_LEFT = mask(new String[]{
        "...#...",
        "..#....",
        ".#.....",
        "#######",
        ".#.....",
        "..#....",
        "...#...",
    });

    public static final UiDrawableIcon ARROW_RIGHT = mask(new String[]{
        "...#...",
        "....#..",
        ".....#.",
        "#######",
        ".....#.",
        "....#..",
        "...#...",
    });

    public static final UiDrawableIcon EXTERNAL_LINK = mask(new String[]{
        "...####",
        ".....##",
        "####.#.",
        "#..#..#",
        "#.#...#",
        "#.....#",
        "######.",
    });

    public static final UiDrawableIcon CLIPBOARD = mask(new String[]{
        "..###..",
        "##...##",
        "#.....#",
        "#.###.#",
        "#.....#",
        "#.###.#",
        "#######",
    });

    public static final UiDrawableIcon MAX_CAP = mask(new String[]{
        ".#####.",
        ".......",
        "...#...",
        "..###..",
        ".#####.",
        "...#...",
        "...#...",
    });

    public static final UiDrawableIcon DRAG_GRIP = mask(new String[]{
        ".#...#.",
        ".......",
        ".#...#.",
        ".......",
        ".#...#.",
        ".......",
        ".......",
    });

    public static final UiDrawableIcon INSTANT = mask(new String[]{
        "...##..",
        "..##...",
        ".##....",
        "#####..",
        "..##...",
        ".##....",
        "##.....",
    });

    // Layer B: 7x8 solid notification bell + 9x9 toolbar, status, and navigation icons
    public static final UiDrawableIcon BELL = mask(new String[]{
        "...#...",
        "..###..",
        ".#####.",
        ".#####.",
        ".#####.",
        "#######",
        ".......",
        "..###..",
    });

    public static final UiDrawableIcon SEARCH = mask(new String[]{
        "..####...",
        ".#....#..",
        "#......#.",
        "#......#.",
        ".#....#..",
        "..#####..",
        ".....#.#.",
        "......#.#",
        ".......#.",
    });

    public static final UiDrawableIcon REFRESH = mask(new String[]{
        "..####.#.",
        ".#....##.",
        "#....###.",
        "#........",
        "#........",
        "#.......#",
        ".#.....#.",
        "..#####..",
        ".........",
    });

    public static final UiDrawableIcon HELP = mask(new String[]{
        "..#####..",
        ".#.....#.",
        "#..###..#",
        "#....#..#",
        "#...#...#",
        "#.......#",
        "#...#...#",
        ".#.....#.",
        "..#####..",
    });

    public static final UiDrawableIcon EYE = mask(new String[]{
        ".........",
        ".........",
        "..#####..",
        ".#.###.#.",
        "#..###..#",
        ".#.###.#.",
        "..#####..",
        ".........",
        ".........",
    });

    public static final UiDrawableIcon EYE_OFF = mask(new String[]{
        "#........",
        ".#.......",
        "..#.###..",
        ".#.#...#.",
        "#...#...#",
        ".#...#.#.",
        "..###.#..",
        ".......#.",
        "........#",
    });

    public static final UiDrawableIcon EDIT = mask(new String[]{
        "..##.....",
        "#########",
        "..##.....",
        ".........",
        ".....##..",
        "#########",
        ".....##..",
        "...##....",
        "#########",
    });

    // Layer B: 11x11 launcher icon (layout grid + sliders emblem)
    public static final UiDrawableIcon WIDGET_LAYOUT = mask(new String[]{
        "#####.#####",
        "#...#.#...#",
        "#...#.#...#",
        "#...#.#...#",
        "#####.#####",
        "...........",
        "#####.#####",
        "#...#.....#",
        "#...#.#####",
        "#...#.#....",
        "#####.#####",
    });

    private UiIcons() {}

    private static UiDrawableIcon texture(String path, int sourceSize) {
        return UiDrawableIcon.texture(Identifier.fromNamespaceAndPath(BtrBz.MOD_ID, path), sourceSize);
    }

    private static UiDrawableIcon mask(String[] rows) {
        int maskHeight = rows.length;
        int maskWidth = rows.length == 0 ? 0 : rows[0].length();
        return (graphics, x, y, size, color) -> drawMask(
            graphics,
            x + (size - maskWidth) / 2,
            y + (size - maskHeight) / 2,
            rows,
            color);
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
        graphics.fill(ox + 2, oy + 3, ox + 7, oy + 4, ink);
        graphics.fill(ox + 2, oy + 5, ox + 7, oy + 6, ink);
    }

    private static void drawStatusUndercut(GuiGraphicsExtractor graphics, int x, int y, int size, int ignoredColor) {
        var colors = UiTokens.colors();
        drawStatusBadge(graphics, x, y, size, colors.warning());
        int ox = x + (size - 9) / 2;
        int oy = y + (size - 9) / 2;
        int ink = colors.onAccent();
        graphics.fill(ox + 4, oy + 2, ox + 5, oy + 5, ink);
        graphics.fill(ox + 4, oy + 6, ox + 5, oy + 7, ink);
    }

    private static void drawStatusUnknown(GuiGraphicsExtractor graphics, int x, int y, int size, int ignoredColor) {
        var colors = UiTokens.colors();
        drawStatusBadge(graphics, x, y, size, colors.unknown());
        int ox = x + (size - 9) / 2;
        int oy = y + (size - 9) / 2;
        int ink = colors.onAccent();
        graphics.fill(ox + 3, oy + 2, ox + 6, oy + 3, ink);
        graphics.fill(ox + 5, oy + 3, ox + 6, oy + 4, ink);
        graphics.fill(ox + 4, oy + 4, ox + 5, oy + 5, ink);
        graphics.fill(ox + 4, oy + 6, ox + 5, oy + 7, ink);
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
}
