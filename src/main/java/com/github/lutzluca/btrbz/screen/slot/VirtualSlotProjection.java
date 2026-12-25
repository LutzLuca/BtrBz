package com.github.lutzluca.btrbz.screen.slot;

import java.util.function.Supplier;

import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import com.github.lutzluca.btrbz.compat.CatharsisSupport;
import com.github.lutzluca.btrbz.BtrBz;
import com.github.lutzluca.btrbz.screen.ScreenTracker;

public final class VirtualSlotProjection {

    // Thread-local reentrancy guard for slot projection (mutable int[1] avoids Integer boxing & ThreadLocal.set)
    private static final ThreadLocal<int[]> SUPPRESSION_DEPTH = ThreadLocal.withInitial(() -> new int[1]);

    private VirtualSlotProjection() {}

    public static <T> T withProjectionSuppressed(Supplier<T> supplier) {
        int[] depth = SUPPRESSION_DEPTH.get();
        depth[0]++;

        try {
            return supplier.get();
        } finally {
            depth[0]--;
        }
    }

    public static ItemStack project(Slot slot, ItemStack raw, SlotView view, SlotRenderContext ctx) {
        int[] depth = SUPPRESSION_DEPTH.get();
        if (depth[0] > 0) {
            return raw;
        }

        depth[0]++;

        try {
            var helper = ScreenTracker.get();
            view.update(helper.getCurrInfo(), helper.getPrevInfo(), slot, raw);
            var proj = SlotHookRegistry.getDisplayStack(ctx, BtrBz.isMarketActive());
            return proj == raw ? raw : CatharsisSupport.disableCatharsisModifications(proj);
        } finally {
            depth[0]--;
        }
    }
}
