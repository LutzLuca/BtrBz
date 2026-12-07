package com.github.lutzluca.btrbz.core.ui;

import io.wispforest.owo.ui.component.ItemComponent;
import io.wispforest.owo.ui.component.LabelComponent;
import io.wispforest.owo.ui.component.TextBoxComponent;
import io.wispforest.owo.ui.component.UIComponents;
import io.wispforest.owo.ui.container.FlowLayout;
import io.wispforest.owo.ui.container.UIContainers;
import io.wispforest.owo.ui.core.Color;
import io.wispforest.owo.ui.core.Insets;
import io.wispforest.owo.ui.core.Sizing;
import io.wispforest.owo.ui.core.UIComponent;
import io.wispforest.owo.ui.core.VerticalAlignment;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** Shared retained labels, rows, fields, and item presentation without feature-specific layout. */
public final class UiComponents {
    private UiComponents() {}

    public static LabelComponent label(String value, int color) {
        var label = new RetainedLabelComponent(Component.literal(value));
        label.color(Color.ofArgb(color));
        label.shadow(false);
        return label;
    }

    public static LabelComponent boldLabel(String value, int color) {
        var label = label(value, color);
        label.text(Component.literal(value).withStyle(ChatFormatting.BOLD));
        return label;
    }

    public static FlowLayout row(UIComponent... children) {
        return row(6, children);
    }

    public static FlowLayout row(int gap, UIComponent... children) {
        var row = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.content());
        row.gap(gap);
        row.verticalAlignment(VerticalAlignment.CENTER);
        for (var child : children) {
            row.child(child);
        }
        return row;
    }

    public static TextBoxComponent textBox(String hint) {
        var field = UIComponents.textBox(Sizing.fill(100));
        configureTextBox(field, hint);
        return field;
    }

    public static void configureTextBox(TextBoxComponent field, String hint) {
        field.setBordered(false);
        field.verticalSizing(Sizing.fixed(10));
        field.setTextColor(UiStyles.palette().textPrimary());
        field.setHint(Component.literal(hint).withStyle(UiStyles.label()));
    }

    public static FlowLayout field(TextBoxComponent field) {
        var frame = UIContainers.verticalFlow(Sizing.fill(100), Sizing.content());
        frame.padding(Insets.of(6));
        frame.surface((graphics, component) -> {
            int border = field.isFocused() ? UiStyles.palette().accent() : UiStyles.palette().outline();
            UiSurfaces.drawRoundedPanel(graphics, component.x(), component.y(), component.width(), component.height(),
                border, 3);
            UiSurfaces.drawRoundedPanel(graphics, component.x() + 1, component.y() + 1,
                component.width() - 2, component.height() - 2, UiStyles.palette().surface(), 2);
        });
        frame.child(field);
        return frame;
    }

    public static UIComponent spacer() {
        var spacer = UIComponents.spacer();
        spacer.horizontalSizing(Sizing.expand(100));
        spacer.verticalSizing(Sizing.fixed(0));
        return spacer;
    }

    public static ItemComponent icon(ItemStack stack) {
        return item(stack, 16);
    }

    public static ItemComponent item(ItemStack stack, int size) {
        var item = UIComponents.item(stack);
        item.sizing(Sizing.fixed(size), Sizing.fixed(size));
        item.showOverlay(false);
        item.setTooltipFromStack(false);
        return item;
    }
}
