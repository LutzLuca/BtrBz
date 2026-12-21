package com.github.lutzluca.btrbz.compat;

import java.util.Arrays;
import java.util.function.BiConsumer;
import lombok.extern.slf4j.Slf4j;
import net.minecraft.world.item.ItemStack;

@Slf4j
public final class CatharsisSupport {

// Stripped implementation based on Catharsis' mod compatibility documentation:
// https://github.com/meowdding/catharsis/blob/development/docs/mod_compatibility/imc.md
// only methods actually used here are implemented. if other IMC methods are needed, refer to the doc.

    private static final int CACHE_SIZE = 16;
    private static final ItemStack[] RECENTLY_DISABLED = new ItemStack[CACHE_SIZE];
    private static int nextSlot = 0;
    private static boolean connected = false;
    private static BiConsumer<ItemStack, Boolean> disabledConsumer = (stack, disabled) -> {};

    private CatharsisSupport() {}

    public static void disabled(BiConsumer<ItemStack, Boolean> consumer) {
        log.info("[BtrBz] Catharsis IMC connected");
        disabledConsumer = consumer;
        connected = true;
        Arrays.fill(RECENTLY_DISABLED, null);
        nextSlot = 0;
    }

    public static ItemStack disableCatharsisModifications(ItemStack stack) {
        if (!connected || stack == null || stack.isEmpty()) {
            return stack;
        }
        for (int i = 0; i < CACHE_SIZE; i++) {
            if (RECENTLY_DISABLED[i] == stack) {
                return stack;
            }
        }
        disabledConsumer.accept(stack, true);
        RECENTLY_DISABLED[nextSlot] = stack;
        nextSlot = (nextSlot + 1) % CACHE_SIZE;
        return stack;
    }
}
