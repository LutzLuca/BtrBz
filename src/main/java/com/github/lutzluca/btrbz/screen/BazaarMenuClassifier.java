package com.github.lutzluca.btrbz.screen;

import com.github.lutzluca.btrbz.screen.ScreenTracker.BazaarMenuType;
import com.github.lutzluca.btrbz.utils.Utils;
import java.util.Optional;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import org.jetbrains.annotations.Nullable;

/** One opening, one result. Queries never consume evidence or cache a pending match as a failure. */
final class BazaarMenuClassifier {
    private final int size;
    private final boolean arrow;
    private final boolean provisional;
    private Optional<BazaarMenuType> menu;
    private boolean pending;
    private @Nullable Signal first;
    private boolean sell;
    private boolean volume;
    private boolean fill;
    private int entries;

    BazaarMenuClassifier(String title, int size, @Nullable BazaarMenuType previous) {
        this.size = size;
        this.arrow = title.contains("➜");
        this.menu = Optional.ofNullable(matchTitle(title, previous));
        // A long product can consume the whole title, including the arrow. Check the controls
        // regardless of title length for the two layouts where this happens.
        this.pending = this.menu.isEmpty() && (size == 36 || size == 45 || (size == 54 && this.arrow));
        this.provisional = previous != null && (this.arrow
            || ((previous == BazaarMenuType.Item || previous == BazaarMenuType.Graphs) && title.length() >= 31));
    }

    Optional<BazaarMenuType> menu() {
        return this.menu;
    }

    boolean pendingWidgets() {
        return this.pending && this.provisional;
    }

    private static @Nullable BazaarMenuType matchTitle(String title, @Nullable BazaarMenuType previous) {
        return switch (title) {
            case "Bazaar ➜ Farming", "Bazaar ➜ Mining", "Bazaar ➜ Combat", "Bazaar ➜ Woods & Fishes",
                "Bazaar ➜ Oddities" -> BazaarMenuType.Main;
            case "Bazaar ➜ Settings" -> BazaarMenuType.Settings;
            case "Your Bazaar Orders", "Co-op Bazaar Orders" -> BazaarMenuType.Orders;
            case "Confirm Instant Buy" -> BazaarMenuType.InstaBuyConfirmation;
            case "Confirm Instant Sell" -> BazaarMenuType.InstaSellConfirmation;
            case "How many do you want?" -> BazaarMenuType.BuyOrderSetupVolume;
            case "How much do you want to pay?" -> BazaarMenuType.BuyOrderSetupPrice;
            case "Confirm Buy Order" -> BazaarMenuType.BuyOrderConfirmation;
            case "How many are you selling?" -> BazaarMenuType.SellOfferSetupVolume;
            case "At what price are you selling?" -> BazaarMenuType.SellOfferSetup;
            case "Confirm Sell Offer" -> BazaarMenuType.SellOfferConfirmation;
            case "Instasell Ignore List" -> BazaarMenuType.InstaSellIgnoreList;
            case "Are you sure?" -> BazaarMenuType.InventorySellConfirmation;
            case "Order options" -> BazaarMenuType.OrderOptions;
            case "Confirm" -> previous != null ? BazaarMenuType.Confirm : null;
            default -> {
                if (title.startsWith("Bazaar ➜ \"")) {
                    yield BazaarMenuType.Main;
                }
                if (title.endsWith("➜ Graphs")) {
                    yield BazaarMenuType.Graphs;
                }
                if (title.endsWith("➜ Instant Buy") || title.stripTrailing().endsWith("➜ Instant")) {
                    yield BazaarMenuType.InstaBuy;
                }
                yield null;
            }
        };
    }

    enum Signal {
        Buy, Sell, Price, Volume, One, Fill, Entry, Other
    }

    boolean observe(int index, ItemStack stack) {
        if (!this.pending || index < 10 || index > 16) {
            return false;
        }
        return this.observe(index, signal(index, stack, this.arrow));
    }

    private static Signal signal(int index, ItemStack stack, boolean checkLore) {
        if (stack.isEmpty()) {
            return Signal.Other;
        }
        if (index == 10) {
            var name = stack.getHoverName().getString();
            if (stack.is(Items.GOLDEN_HORSE_ARMOR) && name.equals("Buy Instantly")) {
                return Signal.Buy;
            }
            if (stack.is(Items.PAPER) && name.startsWith("Buy Price ")) {
                return Signal.Price;
            }
            if (name.equals("Buy only one!")) {
                return Signal.One;
            }
        } else if (index == 11 && stack.is(Items.HOPPER) && stack.getHoverName().getString().equals("Sell Instantly")) {
            return Signal.Sell;
        } else if (index == 12 && stack.is(Items.PAPER)
            && stack.getHoverName().getString().startsWith("Buy Orders Volume ")) {
            return Signal.Volume;
        } else if (index == 14 && stack.is(Items.CHEST)
            && stack.getHoverName().getString().equals("Fill my inventory!")) {
            return Signal.Fill;
        }
        if (checkLore) {
            var lore = stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines();
            for (int i = lore.size() - 1; i >= 0; i--) {
                if (isEntryHint(lore.get(i).getString())) {
                    return Signal.Entry;
                }
            }
        }
        return Signal.Other;
    }

    static boolean isEntryHint(String raw) {
        var line = Utils.cleanDisplayName(raw);
        return line.equals("Click to view products!") || line.equals("Click to view product!")
            || line.equals("Click to view details!");
    }

    // Retain evidence by slot so reordered packets and replacements work the same as sequential updates.
    boolean observe(int index, Signal signal) {
        if (!this.pending || index < 10 || index > 16) {
            return false;
        }
        switch (index) {
            case 10 -> this.first = signal;
            case 11 -> this.sell = signal == Signal.Sell;
            case 12 -> this.volume = signal == Signal.Volume;
            case 14 -> this.fill = signal == Signal.Fill;
        }
        int bit = 1 << index;
        this.entries = signal == Signal.Entry ? this.entries | bit : this.entries & ~bit;
        var match = switch (this.first) {
            case null -> null;
            case Buy -> this.size == 36 && this.sell ? BazaarMenuType.Item : null;
            case Price -> this.size == 45 && this.volume ? BazaarMenuType.Graphs : null;
            case One -> this.size == 36 && this.fill ? BazaarMenuType.InstaBuy : null;
            default -> this.arrow && this.entries != 0 ? BazaarMenuType.ItemGroup : null;
        };
        if (match == null) {
            return false;
        }
        this.resolve(match);
        return true;
    }

    boolean finish(ScreenInventoryTracker.Inventory inventory) {
        if (!this.pending) {
            return false;
        }
        var graph = inventory.items.get(33);
        var orders = inventory.items.get(this.size - 4);
        return this.finish(
            graph != null && graph.is(Items.PAPER) && graph.getHoverName().getString().equals("View Graphs"),
            orders != null && orders.is(Items.BOOK) && orders.getHoverName().getString().equals("Manage Orders"));
    }

    boolean finish(boolean viewGraphs, boolean manageOrders) {
        if (!this.pending) {
            return false;
        }
        this.pending = false;
        // Item screens also contain Manage Orders. Only use that weaker marker after all slots arrive.
        if (this.arrow && this.size == 36 && viewGraphs) {
            this.resolve(BazaarMenuType.Item);
        } else if (this.arrow && (manageOrders || this.entries != 0) && this.first != Signal.Buy) {
            this.resolve(BazaarMenuType.ItemGroup);
        }
        return this.menu.isPresent();
    }

    private void resolve(BazaarMenuType type) {
        this.menu = Optional.of(type);
        this.pending = false;
    }
}
