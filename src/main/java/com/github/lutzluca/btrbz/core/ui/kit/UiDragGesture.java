package com.github.lutzluca.btrbz.core.ui.kit;

/** Shared click-versus-drag threshold tracker for buttons, launchers, and reorderable lists. */
public final class UiDragGesture {
    public static final double DEFAULT_THRESHOLD = 2.0;

    private final double threshold;
    private boolean active;
    private boolean dragged;
    private double startX;
    private double startY;

    public UiDragGesture() {
        this(DEFAULT_THRESHOLD);
    }

    public UiDragGesture(double threshold) {
        this.threshold = Math.max(0.0, threshold);
    }

    public void begin(double x, double y) {
        this.active = true;
        this.dragged = false;
        this.startX = x;
        this.startY = y;
    }

    public boolean update(double x, double y) {
        if (!this.active) {
            return false;
        }
        if (!this.dragged && (Math.abs(x - this.startX) > this.threshold
            || Math.abs(y - this.startY) > this.threshold)) {
            this.dragged = true;
        }
        return this.dragged;
    }

    public boolean end() {
        boolean wasDragged = this.dragged;
        this.active = false;
        this.dragged = false;
        return wasDragged;
    }

    public void cancel() {
        this.active = false;
        this.dragged = false;
    }

    public boolean isActive() {
        return this.active;
    }

    public boolean isDragged() {
        return this.dragged;
    }

    public double startX() {
        return this.startX;
    }

    public double startY() {
        return this.startY;
    }
}
