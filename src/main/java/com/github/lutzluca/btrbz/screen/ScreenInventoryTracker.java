package com.github.lutzluca.btrbz.screen;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import lombok.Getter;
import lombok.ToString;
import lombok.extern.slf4j.Slf4j;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

@Slf4j
public class ScreenInventoryTracker {

    private static final class MenuSlots {
        private static final Map<MenuType<?>, Integer> SLOT_COUNT_MAP = new HashMap<>();

        static {
            SLOT_COUNT_MAP.put(MenuType.ANVIL, 3);
            SLOT_COUNT_MAP.put(MenuType.BEACON, 1);
            SLOT_COUNT_MAP.put(MenuType.BLAST_FURNACE, 3);
            SLOT_COUNT_MAP.put(MenuType.BREWING_STAND, 5);
            SLOT_COUNT_MAP.put(MenuType.CARTOGRAPHY_TABLE, 3);
            SLOT_COUNT_MAP.put(MenuType.CRAFTING, 10);
            SLOT_COUNT_MAP.put(MenuType.ENCHANTMENT, 2);
            SLOT_COUNT_MAP.put(MenuType.FURNACE, 3);
            SLOT_COUNT_MAP.put(MenuType.GENERIC_3x3, 9);
            SLOT_COUNT_MAP.put(MenuType.GENERIC_9x1, 9);
            SLOT_COUNT_MAP.put(MenuType.GENERIC_9x2, 18);
            SLOT_COUNT_MAP.put(MenuType.GENERIC_9x3, 27);
            SLOT_COUNT_MAP.put(MenuType.GENERIC_9x4, 36);
            SLOT_COUNT_MAP.put(MenuType.GENERIC_9x5, 45);
            SLOT_COUNT_MAP.put(MenuType.GENERIC_9x6, 54);
            SLOT_COUNT_MAP.put(MenuType.GRINDSTONE, 3);
            SLOT_COUNT_MAP.put(MenuType.HOPPER, 5);
            SLOT_COUNT_MAP.put(MenuType.LECTERN, 1);
            SLOT_COUNT_MAP.put(MenuType.LOOM, 4);
            SLOT_COUNT_MAP.put(MenuType.MERCHANT, 3);
            SLOT_COUNT_MAP.put(MenuType.SHULKER_BOX, 27);
            SLOT_COUNT_MAP.put(MenuType.SMITHING, 4);
            SLOT_COUNT_MAP.put(MenuType.SMOKER, 3);
            SLOT_COUNT_MAP.put(MenuType.STONECUTTER, 2);
        }

    }

    @Getter
    private @Nullable Inventory currInv = null;

    private Consumer<Inventory> onOpenCallback = null;
    private BiConsumer<Inventory, ClientboundContainerSetSlotPacket> onInitialSlot;
    private Consumer<Inventory> onFullyLoadedCallback = null;
    private Consumer<String> onCloseCallback = null;

    public void setOnOpen(Consumer<Inventory> callback) {
        this.onOpenCallback = callback;
    }

    public void setOnLoaded(Consumer<Inventory> callback) {
        this.onFullyLoadedCallback = callback;
    }

    void setOnInitialSlot(BiConsumer<Inventory, ClientboundContainerSetSlotPacket> callback) {
        this.onInitialSlot = callback;
    }

    public void setOnClose(Consumer<String> callback) {
        this.onCloseCallback = callback;
    }

    public void close() {
        if (this.currInv == null) {
            return;
        }

        String title = this.currInv.title;
        this.discard();

        if (this.onCloseCallback != null) {
            this.onCloseCallback.accept(title);
        }
    }

    public void discard() {
        this.currInv = null;
    }

    public boolean isTrackingContainer(int containerId) {
        return this.currInv != null && this.currInv.syncId == containerId;
    }

    public void onOpenScreen(ClientboundOpenScreenPacket packet) {
        var title = packet.getTitle().getString();
        int syncId = packet.getContainerId();
        var handlerType = packet.getType();

        var slotCount = MenuSlots.SLOT_COUNT_MAP.get(handlerType);
        if (slotCount == null) {
            log.error(
                "Unknown screen handler type for inventory '{}'. Ignoring this inventory.",
                title);
            return;
        }

        this.close();

        this.currInv = new Inventory(syncId, title, slotCount);

        if (this.onOpenCallback != null) {
            this.onOpenCallback.accept(this.currInv);
        }
    }

    /** Returns whether the packet updated a slot owned by the tracked container. */
    public boolean onSlotUpdate(ClientboundContainerSetSlotPacket packet) {
        if (this.currInv == null) {
            return false;
        }

        if (this.currInv.syncId != packet.getContainerId()) {
            return false;
        }

        int slot = packet.getSlot();
        if (slot < 0) {
            return false;
        }
        if (slot >= this.currInv.slotCount) {
            if (!this.currInv.fullyLoaded) {
                this.loaded();
            }
            return false;
        }

        boolean allSlotsReceived = this.currInv.updateSlot(slot, packet.getItem());
        if (!this.currInv.fullyLoaded) {
            if (this.onInitialSlot != null) {
                this.onInitialSlot.accept(this.currInv, packet);
            }
            if (allSlotsReceived) {
                this.loaded();
            }
        }
        return true;
    }

    private void loaded() {
        assert this.currInv != null;

        this.currInv.fullyLoaded = true;

        if (this.onFullyLoadedCallback != null) {
            this.onFullyLoadedCallback.accept(this.currInv);
        }
    }

    @ToString
    public static class Inventory {

        public final Map<Integer, ItemStack> items;
        public final String title;
        private final int syncId;
        private final int slotCount;
        private final BitSet receivedSlots = new BitSet();
        private final List<SlotListener> slotListeners = new ArrayList<>();
        public boolean fullyLoaded;

        public Inventory(int syncId, String title, int slotCount) {
            this.syncId = syncId;
            this.title = title;
            this.slotCount = slotCount;
            this.items = new HashMap<>();
            this.fullyLoaded = false;
        }

        public Optional<ItemStack> getItem(int idx) {
            return Optional.ofNullable(this.items.get(idx));
        }

        /** Observe the current stack and later changes for this opening only. */
        public void watchSlot(int slot, Consumer<ItemStack> listener) {
            this.slotListeners.add(new SlotListener(slot, listener));
            this.getItem(slot).ifPresent(listener);
        }

        boolean updateSlot(int slot, ItemStack itemStack) {
            if (itemStack.isEmpty()) {
                this.items.remove(slot);
            } else {
                this.items.put(slot, itemStack);
            }
            this.receivedSlots.set(slot);
            for (int i = 0, size = this.slotListeners.size(); i < size; i++) {
                var entry = this.slotListeners.get(i);
                if (entry.slot() != slot) {
                    continue;
                }
                try {
                    entry.listener().accept(itemStack);
                } catch (RuntimeException err) {
                    log.error("Slot listener failed for '{}' slot {}", this.title, slot, err);
                }
            }
            return this.receivedSlots.cardinality() == this.slotCount;
        }

        private record SlotListener(int slot, Consumer<ItemStack> listener) {}

        public boolean hasItem(int idx) {
            return this.items.containsKey(idx);
        }
    }
}
