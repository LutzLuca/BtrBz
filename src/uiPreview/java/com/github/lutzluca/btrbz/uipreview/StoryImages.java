package com.github.lutzluca.btrbz.uipreview;

import com.github.lutzluca.btrbz.core.widgets.layout.WidgetBounds;
import java.awt.Color;
import java.awt.Font;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;

/** Cropping and labeled contact-sheet output for UI preview screenshots. */
final class StoryImages {
    private static final int CROP_PADDING = 8;
    private static final int MAX_THUMB_WIDTH = 760;
    private static final int MAX_THUMB_HEIGHT = 540;

    record Entry(String label, Path imagePath) {}

    private StoryImages() {}

    static Path crop(
        Path framePng,
        Path outputPng,
        WidgetBounds guiBounds,
        double guiScale,
        String storyId
    ) throws IOException {
        Files.createDirectories(outputPng.getParent());
        var frame = ImageIO.read(framePng.toFile());
        var crop = toPixelBounds(guiBounds, guiScale, frame.getWidth(), frame.getHeight(), storyId);
        var sub = frame.getSubimage(crop.x(), crop.y(), crop.width(), crop.height());
        ImageIO.write(sub, "png", outputPng.toFile());
        return outputPng;
    }

    static WidgetBounds toPixelBounds(
        WidgetBounds guiBounds,
        double guiScale,
        int pixelWidth,
        int pixelHeight,
        String storyId
    ) {
        if (guiScale <= 0 || pixelWidth <= 0 || pixelHeight <= 0) {
            throw new IllegalStateException("Invalid frame dimensions for " + storyId);
        }
        int x = Math.max(0, (int) Math.floor((guiBounds.x() - CROP_PADDING) * guiScale));
        int y = Math.max(0, (int) Math.floor((guiBounds.y() - CROP_PADDING) * guiScale));
        int endX = Math.min(pixelWidth,
            (int) Math.ceil((guiBounds.x() + guiBounds.width() + CROP_PADDING) * guiScale));
        int endY = Math.min(pixelHeight,
            (int) Math.ceil((guiBounds.y() + guiBounds.height() + CROP_PADDING) * guiScale));
        if (endX <= x || endY <= y) {
            throw new IllegalStateException(
                "Crop bounds are outside frame for " + storyId + ": " + guiBounds
                    + " at scale " + guiScale + " in " + pixelWidth + "x" + pixelHeight);
        }
        return new WidgetBounds(x, y, endX - x, endY - y);
    }

    static Path writeContactSheet(Path outputPng, List<Entry> entries) throws IOException {
        if (entries.isEmpty()) {
            throw new IllegalArgumentException("Cannot build an empty contact sheet");
        }
        Files.createDirectories(outputPng.getParent());

        var thumbnails = new ArrayList<BufferedImage>(entries.size());
        for (var entry : entries) {
            var original = ImageIO.read(entry.imagePath().toFile());
            double scale = Math.min(1.0, Math.min(
                (double) MAX_THUMB_WIDTH / original.getWidth(),
                (double) MAX_THUMB_HEIGHT / original.getHeight()));
            if (scale >= 1.0) {
                thumbnails.add(original);
                continue;
            }
            int thumbW = Math.max(1, (int) Math.round(original.getWidth() * scale));
            int thumbH = Math.max(1, (int) Math.round(original.getHeight() * scale));
            var thumb = new BufferedImage(thumbW, thumbH, BufferedImage.TYPE_INT_RGB);
            var graphics = thumb.createGraphics();
            try {
                graphics.setRenderingHint(
                    RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                graphics.drawImage(original, 0, 0, thumbW, thumbH, null);
            } finally {
                graphics.dispose();
            }
            thumbnails.add(thumb);
        }

        int columns = thumbnails.stream().anyMatch(image -> image.getWidth() > 600) ? 2 : 3;
        var font = new Font(Font.MONOSPACED, Font.PLAIN, 14);
        var measure = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB).createGraphics();
        int[] cellWidths = new int[thumbnails.size()];
        int totalWidth = 0;
        int totalHeight = 0;
        try {
            var metrics = measure.getFontMetrics(font);
            for (int start = 0; start < thumbnails.size(); start += columns) {
                int rowWidth = 0;
                int rowHeight = 0;
                for (int i = start; i < Math.min(start + columns, thumbnails.size()); i++) {
                    cellWidths[i] = Math.max(
                        thumbnails.get(i).getWidth(),
                        metrics.stringWidth(entries.get(i).label())) + 24;
                    rowWidth += cellWidths[i];
                    rowHeight = Math.max(rowHeight, thumbnails.get(i).getHeight() + 48);
                }
                totalWidth = Math.max(totalWidth, rowWidth);
                totalHeight += rowHeight;
            }
        } finally {
            measure.dispose();
        }

        var sheet = new BufferedImage(totalWidth, totalHeight, BufferedImage.TYPE_INT_RGB);
        var graphics = sheet.createGraphics();
        try {
            graphics.setColor(new Color(0x20252B));
            graphics.fillRect(0, 0, totalWidth, totalHeight);
            graphics.setFont(font);
            int x = 12;
            int y = 12;
            int rowHeight = 0;
            for (int i = 0; i < thumbnails.size(); i++) {
                if (i > 0 && i % columns == 0) {
                    x = 12;
                    y += rowHeight;
                    rowHeight = 0;
                }
                graphics.setColor(Color.WHITE);
                graphics.drawString(entries.get(i).label(), x, y + 14);
                graphics.drawImage(thumbnails.get(i), x, y + 24, null);
                x += cellWidths[i];
                rowHeight = Math.max(rowHeight, thumbnails.get(i).getHeight() + 48);
            }
        } finally {
            graphics.dispose();
        }
        ImageIO.write(sheet, "png", outputPng.toFile());
        return outputPng;
    }
}
