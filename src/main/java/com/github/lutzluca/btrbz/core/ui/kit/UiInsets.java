package com.github.lutzluca.btrbz.core.ui.kit;

public record UiInsets(int top, int bottom, int left, int right) {
    public static final UiInsets ZERO = new UiInsets(0, 0, 0, 0);

    public static UiInsets of(int all) {
        return new UiInsets(all, all, all, all);
    }

    public static UiInsets of(int top, int bottom, int left, int right) {
        return new UiInsets(top, bottom, left, right);
    }

    public static UiInsets both(int horizontal, int vertical) {
        return new UiInsets(vertical, vertical, horizontal, horizontal);
    }

    public static UiInsets right(int right) {
        return new UiInsets(0, 0, 0, right);
    }

    public int horizontal() {
        return this.left + this.right;
    }

    public int vertical() {
        return this.top + this.bottom;
    }
}
