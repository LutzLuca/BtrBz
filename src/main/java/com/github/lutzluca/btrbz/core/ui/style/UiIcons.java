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
    public static final UiDrawableIcon TRASH = texture("textures/trashcan.png", 32);
    public static final UiDrawableIcon REFRESH = texture("textures/redo.png", 64);
    public static final UiDrawableIcon HELP = texture("textures/info-icon.png", 64);

    public static final UiDrawableIcon STATUS_BEST = texture("textures/gui/status/best_order.png", 9);
    public static final UiDrawableIcon STATUS_MATCHED = texture("textures/gui/status/matched.png", 9);
    public static final UiDrawableIcon STATUS_UNDERCUT = texture("textures/gui/status/outdated.png", 9);
    public static final UiDrawableIcon STATUS_UNKNOWN = texture("textures/gui/status/unknown.png", 9);

    public static final UiDrawableIcon CLOSE = UiIcons::drawClose;
    public static final UiDrawableIcon CHECK = UiIcons::drawCheck;
    public static final UiDrawableIcon PLUS = UiIcons::drawPlus;
    public static final UiDrawableIcon MINUS = UiIcons::drawMinus;
    public static final UiDrawableIcon CHEVRON_DOWN = UiIcons::drawChevronDown;
    public static final UiDrawableIcon CHEVRON_RIGHT = UiIcons::drawChevronRight;
    public static final UiDrawableIcon DRAG_GRIP = UiIcons::drawDragGrip;
    public static final UiDrawableIcon INSTANT = UiIcons::drawBolt;
    public static final UiDrawableIcon EDIT = UiIcons::drawSliders;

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
        int half = Math.max(3, (size + 1) / 2);
        int midX = x + size / 2;
        int startY = y + (size - half) / 2;
        for (int row = 0; row < half; row++) {
            int offset = half - 1 - row;
            graphics.fill(midX - offset, startY + row, midX - offset + 1, startY + row + 1, color);
            graphics.fill(midX + offset, startY + row, midX + offset + 1, startY + row + 1, color);
        }
    }

    private static void drawChevronRight(GuiGraphicsExtractor graphics, int x, int y, int size, int color) {
        int half = Math.max(3, (size + 1) / 2);
        int startX = x + (size - half) / 2;
        int midY = y + size / 2;
        for (int col = 0; col < half; col++) {
            int offset = half - 1 - col;
            graphics.fill(startX + col, midY - offset, startX + col + 1, midY - offset + 1, color);
            graphics.fill(startX + col, midY + offset, startX + col + 1, midY + offset + 1, color);
        }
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
        int cx = x + size / 2;
        int top = y + Math.max(1, (size - 7) / 2);
        graphics.fill(cx, top, cx + 2, top + 1, color);
        graphics.fill(cx - 1, top + 1, cx + 1, top + 2, color);
        graphics.fill(cx - 2, top + 2, cx + 2, top + 3, color);
        graphics.fill(cx - 2, top + 3, cx + 2, top + 4, color);
        graphics.fill(cx, top + 4, cx + 2, top + 5, color);
        graphics.fill(cx - 1, top + 5, cx + 1, top + 6, color);
        graphics.fill(cx - 2, top + 6, cx, top + 7, color);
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
