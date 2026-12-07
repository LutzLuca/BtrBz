package com.github.lutzluca.btrbz.core.iteminfo;

import com.github.lutzluca.btrbz.data.coflnet.HistoryPoint;
import org.jetbrains.annotations.Nullable;

/** Volume series selectable in the optional secondary history plot. */
public enum VolumeMetric {
    MovingWeek(
        "7d traded (rolling)",
        "Rolling 7-day total of filled buy orders and sell offers at each sample."),
    OpenOrders(
        "Open orders",
        "Items listed in open buy orders and sell offers at each sample. "
            + "Reflects placements, fills, and cancellations.");

    private final String label;
    private final String description;

    VolumeMetric(String label, String description) {
        this.label = label;
        this.description = description;
    }

    public String label() {
        return this.label;
    }

    public String description() {
        return this.description;
    }

    public @Nullable Long value(HistoryPoint point, boolean buyOrders) {
        return switch (this) {
            case MovingWeek -> buyOrders ? point.buyOrderMovingWeek() : point.sellOfferMovingWeek();
            case OpenOrders -> buyOrders ? point.buyOrderVolume() : point.sellOfferVolume();
        };
    }
}
