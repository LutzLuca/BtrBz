package com.github.lutzluca.btrbz.core.widgets.ui;

import com.github.lutzluca.btrbz.core.ui.kit.UiAlign;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiItem;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import java.util.Optional;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

public final class BazaarUi {
    private BazaarUi() {}

    public static UiFlow panel(int width) {
        return UiFlow.vertical(UiSizing.fixed(width), UiSizing.content())
            .gap(WidgetLayoutTokens.LINE_GAP);
    }

    public static UiFlow line(UiNode... components) {
        var line = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
            .verticalAlignment(UiAlign.Vertical.CENTER)
            .gap(3);

        for (var component : components) {
            if (component != null) {
                line.child(component);
            }
        }

        return line;
    }

    public static UiNode spacer() {
        return UiFlow.horizontal(UiSizing.expand(100), UiSizing.fixed(1));
    }

    public static @Nullable UiItem reconcileItem(
        @Nullable UiItem current,
        Optional<ItemStack> next,
        int size
    ) {
        if (next.isEmpty()) {
            if (current != null && current.hasParent()) {
                current.detach();
            }

            return null;
        }

        if (current == null) {
            return new UiItem(next.orElseThrow(), size);
        }

        current.stack(next.orElseThrow());
        current.sizing(UiSizing.fixed(size), UiSizing.fixed(size));

        return current;
    }
}
