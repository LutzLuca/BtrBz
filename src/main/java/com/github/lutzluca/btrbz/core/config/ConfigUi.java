package com.github.lutzluca.btrbz.core.config;

import com.github.lutzluca.btrbz.core.appearance.UiColor;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import dev.isxander.yacl3.api.Option;
import dev.isxander.yacl3.api.OptionDescription;
import dev.isxander.yacl3.gui.image.ImageRenderer;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import dev.isxander.yacl3.api.controller.BooleanControllerBuilder;
import net.minecraft.network.chat.Component;

/** Shared descriptions and controllers for feature settings. */
public final class ConfigUi {

    private ConfigUi() {}

    public static OptionDescription createDescription(String text) {
        return OptionDescription.of(Component.literal(text));
    }

    public static OptionDescription createDescription(Component text) {
        return OptionDescription.of(text);
    }

    /** Resolves themed text when YACL recreates its presentation, preserving the existing option state. */
    public static OptionDescription createDescription(Supplier<Component> text) {
        return new SuppliedDescription(text, OptionDescription.EMPTY.image());
    }

    public static OptionDescription createDescription(String text, ConfigImages image) {
        return createDescription(Component.literal(text), image);
    }

    public static OptionDescription createDescription(Component text, ConfigImages image) {
        return image.description(text);
    }

    public static OptionDescription createDescription(Supplier<Component> text, ConfigImages image) {
        return new SuppliedDescription(text, image.description(Component.empty()).image());
    }

    /** Updates the preview of a focused YACL description as its option changes, including keyboard edits. */
    public static <T> Function<T, OptionDescription> createPreviewDescription(
        Function<T, OptionDescription> descriptions
    ) {
        var preview = new PreviewDescription();
        return value -> {
            preview.selected = descriptions.apply(value);
            return preview;
        };
    }

    public static Component paragraphs(Component... paragraphs) {
        var result = Component.empty();
        for (int i = 0; i < paragraphs.length; i++) {
            if (i > 0) {
                result.append(Component.literal("\n\n"));
            }
            result.append(paragraphs[i]);
        }
        return result;
    }

    public static Component text(String text) {
        return Component.literal(text);
    }

    public static Component example(String text) {
        return example(Component.literal(text).withStyle(UiStyles.label()));
    }

    public static Component example(Component text) {
        return Component
            .literal("Example: ")
            .withStyle(UiStyles.action())
            .append(text);
    }

    public static Component note(String text) {
        return note(Component.literal(text).withStyle(UiStyles.label()));
    }

    public static Component note(Component text) {
        return Component
            .literal("Note: ")
            .withStyle(UiStyles.color(UiColor.Warning))
            .append(text);
    }

    public static Component requires(String text) {
        return requires(Component.literal(text).withStyle(UiStyles.muted()));
    }

    public static Component requires(Component text) {
        return Component
            .literal("Requires: ")
            .withStyle(UiStyles.muted())
            .append(text);
    }

    public static Component command(String command) {
        return Component
            .literal(command)
            .withStyle(UiStyles.muted().withItalic(true));
    }

    public static BooleanControllerBuilder createBooleanController(Option<Boolean> option) {
        return BooleanControllerBuilder.create(option).onOffFormatter().coloured(true);
    }

    public static Option.Builder<Boolean> booleanOption(
        String name,
        boolean defaultValue,
        Supplier<Boolean> getter,
        Consumer<Boolean> setter,
        OptionDescription description
    ) {
        return Option.<Boolean>createBuilder()
            .name(Component.literal(name))
            .binding(defaultValue, getter, setter)
            .description(description)
            .controller(ConfigUi::createBooleanController);
    }

    public static Option.Builder<Boolean> booleanOption(
        String name,
        boolean defaultValue,
        Supplier<Boolean> getter,
        Consumer<Boolean> setter,
        String description
    ) {
        return booleanOption(name, defaultValue, getter, setter, createDescription(description));
    }

    private static final class PreviewDescription implements OptionDescription {
        private OptionDescription selected = OptionDescription.EMPTY;

        @Override
        public Component text() {
            return this.selected.text();
        }

        @Override
        public CompletableFuture<Optional<ImageRenderer>> image() {
            return this.selected.image();
        }
    }

    private record SuppliedDescription(
        Supplier<Component> textSupplier,
        CompletableFuture<Optional<ImageRenderer>> image
    ) implements OptionDescription {
        @Override
        public Component text() {
            return this.textSupplier.get();
        }
    }

}
