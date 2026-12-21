package com.github.lutzluca.btrbz.screen.slot;

import com.github.lutzluca.btrbz.screen.ScreenTracker.BazaarMenuType;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

public final class SlotHookRegistry {

    private static final int MENU_COUNT = BazaarMenuType.values().length;
    private static final List<SlotHook> HOOKS = new ArrayList<>();
    @SuppressWarnings("unchecked")
    private static final List<SlotHook>[] MENU_DISPLAY_HOOKS = new List[MENU_COUNT];
    private static final long[] MENU_SLOT_MASKS = new long[MENU_COUNT];
    private static final List<SlotHook> GLOBAL_DISPLAY_HOOKS = new ArrayList<>();

    static {
        for (int i = 0; i < MENU_COUNT; i++) {
            MENU_DISPLAY_HOOKS[i] = new ArrayList<>();
        }
    }

    private SlotHookRegistry() {}

    public static void register(SlotHook hook) {
        HOOKS.add(hook);
        if (!overridesDisplayStack(hook)) {
            return;
        }

        int slotIndex = hook.displaySlotIndex();
        long slotBit = (slotIndex >= 0 && slotIndex < 64) ? (1L << slotIndex) : ~0L;
        var menus = hook.displayMenus();
        if (menus.isEmpty()) {
            GLOBAL_DISPLAY_HOOKS.add(hook);
            for (int i = 0; i < MENU_COUNT; i++) {
                MENU_DISPLAY_HOOKS[i].add(hook);
                MENU_SLOT_MASKS[i] |= slotBit;
            }
            return;
        }

        for (var menu : menus) {
            int ordinal = menu.ordinal();
            MENU_DISPLAY_HOOKS[ordinal].add(hook);
            MENU_SLOT_MASKS[ordinal] |= slotBit;
        }
    }

    private static boolean overridesDisplayStack(SlotHook hook) {
        try {
            return hook.getClass()
                .getMethod("createDisplayStack", SlotRenderContext.class)
                .getDeclaringClass() != SlotHook.class;
        } catch (NoSuchMethodException _) {
            return true;
        }
    }

    /** Fast O(1) pre-check before allocating or updating projection context. */
    public static boolean mayProject(@Nullable BazaarMenuType menu, int containerSlot) {
        if (menu == null) {
            return !GLOBAL_DISPLAY_HOOKS.isEmpty();
        }
        long mask = MENU_SLOT_MASKS[menu.ordinal()];
        if (mask == 0L) {
            return false;
        }
        return containerSlot < 0 || containerSlot >= 64 || (mask & (1L << containerSlot)) != 0L;
    }

    public static ItemStack getDisplayStack(SlotRenderContext ctx, boolean marketActive) {
        var view = ctx.view();
        var menu = view.getCurrInfo().getMenuType().orElse(null);
        List<SlotHook> candidates = menu != null ? MENU_DISPLAY_HOOKS[menu.ordinal()] : GLOBAL_DISPLAY_HOOKS;
        int slotIdx = view.slotIdx();

        for (int i = 0, size = candidates.size(); i < size; i++) {
            SlotHook hook = candidates.get(i);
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

    public static boolean handleClick(SlotClickContext ctx, boolean marketActive) {
        var view = ctx.view();

        for (SlotHook hook : HOOKS) {
            if ((!marketActive && hook.requiresMarketData()) || !hook.matches(view)) {
                continue;
            }

            if (hook.onClick(ctx) == SlotClickResult.Consume) {
                return true;
            }
        }

        return false;
    }
}
