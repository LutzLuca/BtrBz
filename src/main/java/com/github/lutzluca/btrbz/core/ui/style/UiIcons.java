package com.github.lutzluca.btrbz.core.ui.style;

import com.github.lutzluca.btrbz.BtrBz;
import com.github.lutzluca.btrbz.compat.mc.GuiCompat;
import com.github.lutzluca.btrbz.compat.mc.GuiCompat.MaskBatch;
import java.util.function.IntSupplier;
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

    // Layer B: two-layer 9x9 semantic status badges (precomputed into single batched render states)
    private static final MaskBatch STATUS_BADGE_BACKGROUND = new MaskBatch.Builder(5)
        .add(2, 0, 7, 1)
        .add(1, 1, 8, 2)
        .add(0, 2, 9, 7)
        .add(1, 7, 8, 8)
        .add(2, 8, 7, 9)
        .build();

    public static final UiDrawableIcon STATUS_BEST = statusBadge(
        () -> UiTokens.colors().success(),
        new MaskBatch.Builder(4)
            .add(2, 4, 3, 5)
            .add(3, 5, 5, 6)
            .add(5, 4, 6, 5)
            .add(6, 3, 7, 4)
            .build());
    public static final UiDrawableIcon STATUS_MATCHED = statusBadge(
        () -> UiTokens.colors().matched(),
        new MaskBatch.Builder(2)
            .add(2, 3, 7, 4)
            .add(2, 5, 7, 6)
            .build());
    public static final UiDrawableIcon STATUS_UNDERCUT = statusBadge(
        () -> UiTokens.colors().warning(),
        new MaskBatch.Builder(2)
            .add(4, 2, 5, 5)
            .add(4, 6, 5, 7)
            .build());
    public static final UiDrawableIcon STATUS_UNKNOWN = statusBadge(
        () -> UiTokens.colors().unknown(),
        new MaskBatch.Builder(4)
            .add(3, 2, 6, 3)
            .add(5, 3, 6, 4)
            .add(4, 4, 5, 5)
            .add(4, 6, 5, 7)
            .build());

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
        "#.###.#",
        "#.....#",
        "#.###.#",
        "#.....#",
        "#.##..#",
        "#.....#",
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
        "#.#",
        "...",
        "#.#",
        "...",
        "#.#",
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

    public static final UiDrawableIcon BAZAAR = mask(new String[]{
        ".#######.",
        "#########",
        "#.#.#.#.#",
        ".#.....#.",
        ".#.....#.",
        ".#######.",
        ".#.....#.",
        ".#######.",
        ".........",
    });

    public static final UiDrawableIcon SEARCH = mask(new String[]{
        ".####....",
        "#....#...",
        "#....#...",
        "#....#...",
        "#....#...",
        ".#####...",
        "......#..",
        ".......#.",
        "........#",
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
        MaskBatch batch = MaskBatch.fromMask(rows);
        return (graphics, x, y, size, color) -> GuiCompat.drawMaskBatch(
            graphics,
            batch,
            x + (size - maskWidth) / 2,
            y + (size - maskHeight) / 2,
            color);
    }

    private static UiDrawableIcon statusBadge(IntSupplier badgeColor, MaskBatch glyph) {
        return (graphics, x, y, size, ignoredColor) -> GuiCompat.drawTwoToneMaskBatch(
            graphics,
            STATUS_BADGE_BACKGROUND,
            badgeColor.getAsInt(),
            glyph,
            UiTokens.colors().onAccent(),
            x + (size - 9) / 2,
            y + (size - 9) / 2);
    }
}
