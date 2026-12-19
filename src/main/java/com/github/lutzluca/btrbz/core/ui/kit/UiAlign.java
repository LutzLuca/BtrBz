package com.github.lutzluca.btrbz.core.ui.kit;

public final class UiAlign {
    private UiAlign() {}

    public enum Horizontal {
        LEFT,
        CENTER,
        RIGHT;

        public int align(int containerSize, int childSize) {
            return switch (this) {
                case LEFT -> 0;
                case CENTER -> (containerSize - childSize) / 2;
                case RIGHT -> containerSize - childSize;
            };
        }
    }

    public enum Vertical {
        TOP,
        CENTER,
        BOTTOM;

        public int align(int containerSize, int childSize) {
            return switch (this) {
                case TOP -> 0;
                case CENTER -> (containerSize - childSize) / 2;
                case BOTTOM -> containerSize - childSize;
            };
        }
    }
}
