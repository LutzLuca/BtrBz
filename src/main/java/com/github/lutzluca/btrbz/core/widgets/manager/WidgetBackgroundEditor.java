package com.github.lutzluca.btrbz.core.widgets.manager;

import com.github.lutzluca.btrbz.compat.mc.InputCompat;
import com.github.lutzluca.btrbz.core.ui.kit.UiAlign;
import com.github.lutzluca.btrbz.core.ui.kit.UiCheckbox;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.kit.UiSlider;
import com.github.lutzluca.btrbz.core.ui.kit.UiTextBox;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ARGB;
import org.jetbrains.annotations.Nullable;

/** Reusable background override section with hex input, opacity slider, and color presets. */
final class WidgetBackgroundEditor {
    private static final int[] PRESETS = {
        0x00000000,
        0xF018181A,
        0xE60C0C0E,
        0xE61A1E28,
        0xE6121622,
        0xE61F1B18
    };
    private static final String[] PRESET_LABELS = {
        "Transparent",
        "Charcoal",
        "Black",
        "Slate",
        "Midnight",
        "Warm dark"
    };

    private WidgetBackgroundEditor() {}

    static void append(
        UiFlow body,
        String focusKeyPrefix,
        String label,
        boolean customEnabled,
        IntSupplier currentArgb,
        Consumer<Boolean> onToggle,
        IntConsumer onColorChanged,
        BiConsumer<String, UiNode> registerFocus
    ) {
        var toggle = new UiCheckbox(Component.literal(label), customEnabled, onToggle);
        registerFocus.accept(focusKeyPrefix + ".toggle", toggle);
        body.child(toggle);
        if (!customEnabled) {
            return;
        }

        int initial = currentArgb.getAsInt();
        int initialOpacity = (int) Math.round(ARGB.alpha(initial) / 255.0 * 100.0);

        var hexRow = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
            .verticalAlignment(UiAlign.Vertical.CENTER)
            .gap(4);
        var swatch = new ColorSwatch(currentArgb, 16, null);
        var hexBox = new UiTextBox("#18181A")
            .maxLength(7)
            .value(formatHexRgb(initial));
        hexBox.horizontalSizing(UiSizing.expand(100));
        hexBox.onChanged(text -> {
            int parsed = parseHexRgb(text);
            if (parsed >= 0) {
                int alpha = ARGB.alpha(currentArgb.getAsInt());
                onColorChanged.accept((alpha << 24) | parsed);
            }
        });
        registerFocus.accept(focusKeyPrefix + ".hex", hexBox);
        hexRow.child(swatch);
        hexRow.child(hexBox);
        body.child(hexRow);

        var opacitySlider = new UiSlider(
            0.0,
            100.0,
            5.0,
            initialOpacity,
            value -> Component.literal("Opacity " + Math.round(value) + "%"),
            value -> {
                int rgb = currentArgb.getAsInt() & 0x00FFFFFF;
                int alpha = (int) Math.round(Math.clamp(value, 0.0, 100.0) / 100.0 * 255.0);
                onColorChanged.accept((alpha << 24) | rgb);
            });
        registerFocus.accept(focusKeyPrefix + ".opacity", opacitySlider);
        body.child(opacitySlider);

        var presetsRow = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
            .verticalAlignment(UiAlign.Vertical.CENTER)
            .gap(4);
        for (int index = 0; index < PRESETS.length; index++) {
            int preset = PRESETS[index];
            var chip = new ColorSwatch(() -> preset, 14, () -> {
                onColorChanged.accept(preset);
                hexBox.value(formatHexRgb(preset));
                opacitySlider.value((double) Math.round(ARGB.alpha(preset) / 255.0 * 100.0));
            });
            chip.tooltip(Component.literal(PRESET_LABELS[index]));
            presetsRow.child(chip);
        }
        body.child(presetsRow);
    }

    static String formatHexRgb(int argb) {
        return String.format(Locale.ROOT, "#%06X", argb & 0x00FFFFFF);
    }

    static int parseHexRgb(@Nullable String raw) {
        if (raw == null) {
            return -1;
        }
        String trimmed = raw.trim();
        if (trimmed.startsWith("#")) {
            trimmed = trimmed.substring(1);
        }
        if (trimmed.length() != 6) {
            return -1;
        }
        int value = 0;
        for (int index = 0; index < 6; index++) {
            int digit = Character.digit(trimmed.charAt(index), 16);
            if (digit < 0) {
                return -1;
            }
            value = (value << 4) | digit;
        }
        return value;
    }

    private static final class ColorSwatch extends UiNode {
        private final IntSupplier color;
        private final @Nullable Runnable onClick;

        private ColorSwatch(IntSupplier color, int size, @Nullable Runnable onClick) {
            this.color = color;
            this.onClick = onClick;
            this.sizing(UiSizing.fixed(size), UiSizing.fixed(size));
            if (onClick != null) {
                this.cursor(CursorTypes.POINTING_HAND);
            }
        }

        @Override
        public boolean onMouseDown(MouseButtonEvent event, boolean doubled) {
            if (this.onClick != null && InputCompat.isPrimaryClick(event)) {
                this.onClick.run();
                return true;
            }
            return false;
        }

        @Override
        public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
            if (!this.visible) {
                return;
            }
            super.draw(graphics, mouseX, mouseY, partialTick, delta);
            var colors = UiTokens.colors();
            boolean hovered = this.onClick != null && this.isInBoundingBox(mouseX, mouseY);
            int argb = this.color.getAsInt();
            // Checkerboard backdrop for transparent/translucent previews.
            int half = Math.max(1, this.width / 2);
            graphics.fill(this.x + 1, this.y + 1, this.x + this.width - 1, this.y + this.height - 1, 0xFF2B2B30);
            graphics.fill(this.x + 1, this.y + 1, this.x + half, this.y + half, 0xFF42424A);
            graphics.fill(this.x + half, this.y + half, this.x + this.width - 1, this.y + this.height - 1, 0xFF42424A);
            if (ARGB.alpha(argb) > 0) {
                graphics.fill(this.x + 1, this.y + 1, this.x + this.width - 1, this.y + this.height - 1, argb);
            }
            graphics.outline(this.x, this.y, this.width, this.height,
                hovered ? colors.borderHover() : colors.border());
        }
    }
}
