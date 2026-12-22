package com.github.lutzluca.btrbz.core.ui.kit;

public record UiSizing(Mode mode, int value) {
    public enum Mode {
        FIXED,
        CONTENT,
        FILL,
        EXPAND
    }

    public static UiSizing fixed(int px) {
        return new UiSizing(Mode.FIXED, Math.max(0, px));
    }

    public static UiSizing content() {
        return new UiSizing(Mode.CONTENT, 0);
    }

    public static UiSizing content(int padding) {
        return new UiSizing(Mode.CONTENT, Math.max(0, padding));
    }

    public static UiSizing fill() {
        return fill(100);
    }

    public static UiSizing fill(int percent) {
        return new UiSizing(Mode.FILL, Math.clamp(percent, 0, 100));
    }

    public static UiSizing expand() {
        return expand(100);
    }

    public static UiSizing expand(int weight) {
        return new UiSizing(Mode.EXPAND, Math.max(1, weight));
    }

    public boolean isExpand() {
        return this.mode == Mode.EXPAND;
    }

    public boolean isContent() {
        return this.mode == Mode.CONTENT;
    }
}
