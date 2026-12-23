package com.github.lutzluca.btrbz.screen.slot;

import com.github.lutzluca.btrbz.screen.ScreenTracker.BazaarMenuType;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

public final class SlotHookRegistry {

    private static final SlotHookDispatcher INSTANCE = new SlotHookDispatcher();

    private SlotHookRegistry() {}

    public static void register(SlotHook hook) {
        INSTANCE.register(hook);
    }

    /** Fast O(1) pre-check before allocating or updating projection context. */
    public static boolean mayProject(@Nullable BazaarMenuType menu, int containerSlot) {
        return INSTANCE.mayProject(menu, containerSlot);
    }

    public static ItemStack getDisplayStack(SlotRenderContext ctx, boolean marketActive) {
        return INSTANCE.getDisplayStack(ctx, marketActive);
    }

    public static boolean handleClick(SlotClickContext ctx, boolean marketActive) {
        return INSTANCE.handleClick(ctx, marketActive);
    }

    public static boolean handleClick(
        SlotClickContext ctx,
        boolean marketActive,
        Consumer<SlotClickContext> onAccepted
    ) {
        return INSTANCE.handleClick(ctx, marketActive, onAccepted);
    }

    static final class SlotHookDispatcher {

        private static final int MENU_COUNT = BazaarMenuType.values().length;
        private final List<SlotHook> hooks = new ArrayList<>();
        private final List<List<DisplaySlotHook>> menuDisplayHooks = new ArrayList<>(MENU_COUNT);
        private final long[] menuSlotMasks = new long[MENU_COUNT];
        private final List<DisplaySlotHook> globalDisplayHooks = new ArrayList<>();

        SlotHookDispatcher() {
            for (int i = 0; i < MENU_COUNT; i++) {
                this.menuDisplayHooks.add(new ArrayList<>());
            }
        }

        void register(SlotHook hook) {
            this.hooks.add(hook);
            if (!(hook instanceof DisplaySlotHook displayHook)) {
                return;
            }

            int slotIndex = displayHook.displaySlotIndex();
            long slotBit = (slotIndex >= 0 && slotIndex < 64) ? (1L << slotIndex) : ~0L;
            var menus = displayHook.displayMenus();
            if (menus.isEmpty()) {
                this.globalDisplayHooks.add(displayHook);
                for (int i = 0; i < MENU_COUNT; i++) {
                    this.menuDisplayHooks.get(i).add(displayHook);
                    this.menuSlotMasks[i] |= slotBit;
                }
                return;
            }

            for (var menu : menus) {
                int ordinal = menu.ordinal();
                this.menuDisplayHooks.get(ordinal).add(displayHook);
                this.menuSlotMasks[ordinal] |= slotBit;
            }
        }

        boolean mayProject(@Nullable BazaarMenuType menu, int containerSlot) {
            if (menu == null) {
                return !this.globalDisplayHooks.isEmpty();
            }
            long mask = this.menuSlotMasks[menu.ordinal()];
            if (mask == 0L) {
                return false;
            }
            return containerSlot < 0 || containerSlot >= 64 || (mask & (1L << containerSlot)) != 0L;
        }

        ItemStack getDisplayStack(SlotRenderContext ctx, boolean marketActive) {
            var view = ctx.view();
            var menu = view.getCurrInfo().getMenuType().orElse(null);
            List<DisplaySlotHook> candidates = menu != null
                ? this.menuDisplayHooks.get(menu.ordinal())
                : this.globalDisplayHooks;
            int slotIdx = view.slotIdx();

            for (int i = 0, size = candidates.size(); i < size; i++) {
                DisplaySlotHook hook = candidates.get(i);
                int targetSlot = hook.displaySlotIndex();
                if (targetSlot >= 0 && targetSlot != slotIdx) {
                    continue;
                }
                if ((!marketActive && hook.requiresMarketData()) || !hook.matches(view)) {
                    continue;
                }

                var display = hook.createDisplayStack(ctx);
                if (display != null) {
                    return display;
                }
            }

            return view.getRawStack();
        }

        boolean handleClick(SlotClickContext ctx, boolean marketActive) {
            return this.handleClick(ctx, marketActive, _ -> {});
        }

        boolean handleClick(
            SlotClickContext ctx,
            boolean marketActive,
            Consumer<SlotClickContext> onAccepted
        ) {
            var view = ctx.view();

            for (SlotHook hook : this.hooks) {
                if ((!marketActive && hook.requiresMarketData()) || !hook.matches(view)) {
                    continue;
                }

                if (hook.onClick(ctx) == SlotClickResult.Consume) {
                    return true;
                }
            }

            onAccepted.accept(ctx);
            return false;
        }
    }
}
