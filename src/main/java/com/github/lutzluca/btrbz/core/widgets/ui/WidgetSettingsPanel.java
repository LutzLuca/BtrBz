package com.github.lutzluca.btrbz.core.widgets.ui;

import com.github.lutzluca.btrbz.core.ui.kit.UiCheckbox;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitButton;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.kit.UiSlider;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetConfigBinding;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.ToIntFunction;
import net.minecraft.network.chat.Component;

public final class WidgetSettingsPanel {
    private WidgetSettingsPanel() {}

    public static UiFlow panel() {
        return UiFlow.vertical(UiSizing.fill(100), UiSizing.content()).gap(5);
    }

    public static <C> void integer(
        UiFlow panel,
        String label,
        WidgetConfigBinding<C> binding,
        ToIntFunction<C> getter,
        BiConsumer<C, Integer> setter,
        int minimum,
        int maximum,
        String description
    ) {
        var slider = new UiSlider(
            minimum,
            maximum,
            1.0,
            getter.applyAsInt(binding.current()),
            value -> Component.literal(label + " " + Math.round(value)),
            value -> binding.mutate(config -> setter.accept(config, (int) Math.round(value))));
        slider.tooltip(WidgetTooltips.wrapped(description));

        panel.child(slider);
    }

    public static <C> void bool(
        UiFlow panel,
        String label,
        WidgetConfigBinding<C> binding,
        Function<C, Boolean> getter,
        BiConsumer<C, Boolean> setter,
        String description
    ) {
        var checkbox = new UiCheckbox(
            Component.literal(label),
            Boolean.TRUE.equals(getter.apply(binding.current())),
            value -> binding.mutate(config -> setter.accept(config, value)));
        checkbox.tooltip(WidgetTooltips.wrapped(description));

        panel.child(checkbox);
    }

    public static <C, E extends Enum<E>> void enumeration(
        UiFlow panel,
        String label,
        WidgetConfigBinding<C> binding,
        Function<C, E> getter,
        BiConsumer<C, E> setter,
        String description
    ) {
        enumeration(panel, label, binding, getter, setter, description, () -> {});
    }

    public static <C, E extends Enum<E>> void enumeration(
        UiFlow panel,
        String label,
        WidgetConfigBinding<C> binding,
        Function<C, E> getter,
        BiConsumer<C, E> setter,
        String description,
        Runnable afterChange
    ) {
        var control = UiKitButton.text(enumMessage(label, getter.apply(binding.current())), button -> {
            var current = getter.apply(binding.current());
            var values = current.getDeclaringClass().getEnumConstants();
            var next = values[(current.ordinal() + 1) % values.length];

            binding.mutate(config -> setter.accept(config, next));
            button.message(enumMessage(label, next));
            afterChange.run();
        });

        control.sizing(UiSizing.fill(100), UiSizing.fixed(20));
        control.tooltip(WidgetTooltips.wrapped(description));

        panel.child(control);
    }

    private static Component enumMessage(String label, Enum<?> value) {
        return Component.literal(label + ": " + enumLabel(value));
    }

    static String enumLabel(Enum<?> value) {
        var name = value.name();
        var display = new StringBuilder();

        for (int index = 0; index < name.length(); index++) {
            char character = name.charAt(index);

            if (index > 0 && Character.isUpperCase(character)) {
                display.append(' ');
            }

            display.append(index == 0 ? Character.toUpperCase(character) : Character.toLowerCase(character));
        }

        return display.toString();
    }
}
