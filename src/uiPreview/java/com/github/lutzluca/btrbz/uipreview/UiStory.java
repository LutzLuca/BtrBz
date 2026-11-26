package com.github.lutzluca.btrbz.uipreview;

import com.github.lutzluca.btrbz.core.widgets.layout.WidgetBounds;
import java.util.function.Function;
import net.minecraft.client.gui.screens.Screen;
import org.jetbrains.annotations.Nullable;

/** One previewable UI surface shared between the batch GameTest runner and interactive Storybook. */
public record UiStory(
    String id,
    Category category,
    String title,
    Function<@Nullable Screen, Surface> factory
) {
    public enum Category {
        Widgets("Widgets"),
        Scenes("Scenes"),
        Settings("Settings"),
        Screens("Screens");

        private final String label;

        Category(String label) {
            this.label = label;
        }

        public String label() {
            return this.label;
        }
    }

    public interface Surface extends AutoCloseable {
        Screen screen();

        default void afterTick() {}

        default boolean ready() {
            return true;
        }

        WidgetBounds bounds();

        @Override
        default void close() {}
    }

    public String fileSlug() {
        return this.id.replace('/', '-').replace(':', '-');
    }
}
