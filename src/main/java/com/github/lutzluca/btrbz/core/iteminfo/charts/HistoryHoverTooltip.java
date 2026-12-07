package com.github.lutzluca.btrbz.core.iteminfo.charts;

import com.github.lutzluca.btrbz.core.iteminfo.VolumeMetric;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.data.coflnet.HistoryPoint;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipPositioner;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2i;

/** Column-aligned inspection tooltip showing exact historical prices and selected volume metric. */
public final class HistoryHoverTooltip implements ClientTooltipComponent {
    public static final ClientTooltipPositioner POSITIONER = (screenW, screenH, mouseX, mouseY, width, height) -> {
        int x;
        int y = mouseY - 10;
        if (mouseX + 14 + width + 8 <= screenW) {
            x = mouseX + 14;
        } else if (mouseX - 14 - width >= 8) {
            x = mouseX - 14 - width;
        } else {
            x = mouseX - width / 2;
            y = mouseY - height - 14 >= 8 ? mouseY - height - 14 : mouseY + 14;
        }
        return new Vector2i(
            Math.clamp(x, 8, Math.max(8, screenW - width - 8)),
            Math.clamp(y, 8, Math.max(8, screenH - height - 8)));
    };

    private static final int COLUMN_GAP = 10;
    private static final int ROW_HEIGHT = 12;

    private final List<Row> rows;
    private final int labelWidth;
    private final int priceWidth;
    private final int volumeWidth;
    private final int width;

    public HistoryHoverTooltip(
        HistoryPoint point,
        VolumeMetric metric,
        boolean showBuyOrders,
        boolean showSellOffers,
        ZoneId zone
    ) {
        var font = Minecraft.getInstance().font;
        var palette = UiStyles.palette();
        var content = new ArrayList<Row>();
        content.add(new Row(text(ChartScale.formatDetailTime(point.timestamp(), zone), palette.textPrimary()),
            null, null));
        content.add(new Row(
            text("", palette.textMuted()),
            text("Price", palette.textMuted()),
            text(metric.label(), palette.textMuted())));
        if (showBuyOrders) {
            content.add(new Row(
                text("Buy orders", palette.buy()),
                text(ChartScale.formatExactPrice(point.buyOrderPrice()), palette.buy()),
                text(ChartScale.formatExactCount(metric.value(point, true)), palette.textSecondary())));
        }
        if (showSellOffers) {
            content.add(new Row(
                text("Sell offers", palette.sell()),
                text(ChartScale.formatExactPrice(point.sellOfferPrice()), palette.sell()),
                text(ChartScale.formatExactCount(metric.value(point, false)), palette.textSecondary())));
        }
        this.rows = List.copyOf(content);

        int heading = 0;
        int label = 0;
        int price = 0;
        int volume = 0;
        for (var row : this.rows) {
            if (row.price() == null) {
                heading = Math.max(heading, font.width(row.label()));
            } else {
                label = Math.max(label, font.width(row.label()));
                price = Math.max(price, font.width(row.price()));
                if (row.volume() != null) {
                    volume = Math.max(volume, font.width(row.volume()));
                }
            }
        }
        this.labelWidth = label;
        this.priceWidth = price;
        this.volumeWidth = volume;
        int tableWidth = label + COLUMN_GAP + price + (volume > 0 ? COLUMN_GAP + volume : 0);
        this.width = Math.max(heading, tableWidth);
    }

    @Override
    public int getHeight(Font font) {
        return this.rows.size() * ROW_HEIGHT;
    }

    @Override
    public int getWidth(Font font) {
        return this.width;
    }

    @Override
    public void extractText(GuiGraphicsExtractor graphics, Font font, int x, int y) {
        int rowY = y;
        for (var row : this.rows) {
            graphics.text(font, row.label(), x, rowY, 0xFFFFFFFF, false);
            if (row.price() != null) {
                int priceRight = x + this.labelWidth + COLUMN_GAP + this.priceWidth;
                graphics.text(font, row.price(), priceRight - font.width(row.price()), rowY, 0xFFFFFFFF, false);
                if (row.volume() != null) {
                    int volumeRight = priceRight + COLUMN_GAP + this.volumeWidth;
                    graphics.text(font, row.volume(), volumeRight - font.width(row.volume()), rowY, 0xFFFFFFFF, false);
                }
            }
            rowY += ROW_HEIGHT;
        }
    }

    private static FormattedCharSequence text(String value, int color) {
        return Component.literal(value).withStyle(UiStyles.color(color)).getVisualOrderText();
    }

    private record Row(
        FormattedCharSequence label,
        @Nullable FormattedCharSequence price,
        @Nullable FormattedCharSequence volume
    ) {}
}
