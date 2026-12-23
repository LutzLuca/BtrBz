package com.github.lutzluca.btrbz.screen.slot;

import com.github.lutzluca.btrbz.screen.ScreenTracker.BazaarMenuType;
import java.util.Set;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/** Slot hook that may project a custom display stack for matching slots. */
public interface DisplaySlotHook extends SlotHook {

    /** Bazaar menus where this hook may project a display stack, or empty if menu-agnostic. */
    default Set<BazaarMenuType> displayMenus() {
        return Set.of();
    }

    /** Fixed container slot index this hook projects for, or {@code -1} if dynamic. */
    default int displaySlotIndex() {
        return -1;
    }

    @Nullable
    ItemStack createDisplayStack(SlotRenderContext ctx);
}
