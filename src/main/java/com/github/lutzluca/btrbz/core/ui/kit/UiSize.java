package com.github.lutzluca.btrbz.core.ui.kit;

public record UiSize(int width, int height) {
    public static final UiSize ZERO = new UiSize(0, 0);

    public static UiSize of(int width, int height) {
        return new UiSize(Math.max(0, width), Math.max(0, height));
    }
}
