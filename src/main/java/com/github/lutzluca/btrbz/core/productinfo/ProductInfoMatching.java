package com.github.lutzluca.btrbz.core.productinfo;

import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.IndexedProduct;
import com.github.lutzluca.btrbz.screen.ScreenTracker.BazaarMenuType;
import com.github.lutzluca.btrbz.utils.Utils;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import org.jetbrains.annotations.Nullable;

final class ProductInfoMatching {

    private ProductInfoMatching() {}

    static boolean matchesName(String name, IndexedProduct product) {
        return Utils.cleanDisplayName(name).equals(product.strippedName());
    }

    static boolean matchesDisplayedName(String name, IndexedProduct product, boolean singleEnchantmentBook) {
        return matchesDisplayedName(name, product, singleEnchantmentBook, false);
    }

    static boolean matchesDisplayedName(
        String name,
        IndexedProduct product,
        boolean singleEnchantmentBook,
        boolean allowBazaarSingleProductArabicTier
    ) {
        var cleaned = Utils.cleanDisplayName(name);
        if ((singleEnchantmentBook && "Enchanted Book".equals(cleaned))
            || cleaned.equals(product.strippedName())) {
            return true;
        }
        return allowBazaarSingleProductArabicTier
            && BazaarData.trailingArabicToRoman(cleaned)
                .map(product.strippedName()::equals)
                .orElse(false);
    }

    static boolean isOrderStack(ItemStack stack) {
        var name = Utils.cleanDisplayName(stack.getHoverName().getString());
        return name.startsWith("BUY ") || name.startsWith("SELL ");
    }

    static boolean isSackStack(ItemStack stack) {
        var lore = stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines();
        if (lore.isEmpty()) {
            return false;
        }
        var header = Utils.cleanDisplayName(lore.getFirst().getString());
        return header.endsWith("Sack") || header.equals("Gemstones");
    }

    static boolean isSuperpairsMenu(String title) {
        return title.startsWith("Superpairs (") && title.endsWith(")");
    }

    static boolean isRngMenu(String title) {
        return title.contains("Experimentation Table RNG");
    }

    static boolean isAttributeMenu(String title) {
        return title.endsWith("Attribute Menu");
    }

    static boolean isHuntingBoxMenu(String title) {
        return title.equals("Hunting Box") || (title.startsWith("(") && title.endsWith(") Hunting Box"));
    }

    static boolean isMuseumMenu(String title) {
        return title.equals("Museum") || title.startsWith("Museum ➜") || title.contains("Museum ➜");
    }

    static boolean isMuseumArmorSetsMenu(String title) {
        return isMuseumMenu(title) && title.toLowerCase(Locale.ROOT).contains("armor");
    }

    static boolean isGlassPane(ItemStack stack) {
        String path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        return path.equals("glass_pane") || path.endsWith("_stained_glass_pane");
    }

    static boolean isNavigationOrControlName(String rawName) {
        String name = Utils.cleanDisplayName(rawName);
        return name.isEmpty()
            || name.equals("Go Back")
            || name.equals("Close")
            || name.equals("Next Page")
            || name.equals("Previous Page")
            || name.equals("Search")
            || name.equals("Manage Orders")
            || name.equals("Settings")
            || name.equals("Sell Item")
            || name.equals("Buyback");
    }

    static boolean allowsNpcTooltip(
        @Nullable BazaarMenuType menuType,
        int slotIndex,
        boolean playerInventorySlot,
        boolean emptyStack,
        boolean glassPane,
        String displayName,
        List<Component> lore
    ) {
        if (emptyStack || glassPane || isNavigationOrControlName(displayName)) {
            return false;
        }
        if (playerInventorySlot) {
            return true;
        }
        if (menuType != null) {
            return switch (menuType) {
                case Main, ItemGroup -> menuEntry(lore, menuType) != MenuEntry.Skip;
                case Item -> slotIndex == 13;
                case Orders -> {
                    String name = Utils.cleanDisplayName(displayName);
                    yield name.startsWith("BUY ") || name.startsWith("SELL ");
                }
                default -> false;
            };
        }
        for (var line : lore) {
            if ("Click to view products!".equals(Utils.cleanDisplayName(line.getString()))) {
                return false;
            }
        }
        return true;
    }

    static Optional<String> essenceShopType(String displayedName) {
        var name = Utils.cleanDisplayName(displayedName);
        var suffix = " Essence Shop";
        return name.endsWith(suffix)
            ? Optional.of(name.substring(0, name.length() - suffix.length())) : Optional.empty();
    }

    static Optional<String> essenceType(String displayedName) {
        var name = Utils.cleanDisplayName(displayedName);
        var suffix = " Essence";
        return name.endsWith(suffix)
            ? Optional.of(name.substring(0, name.length() - suffix.length())) : Optional.empty();
    }

    enum MenuEntry {
        DirectProduct, Skip, Other
    }

    static MenuEntry menuEntry(List<Component> lore, @Nullable BazaarMenuType menuType) {
        var productEntry = false;
        for (var line : lore) {
            var text = Utils.cleanDisplayName(line.getString());
            if ("Click to view products!".equals(text)) {
                return MenuEntry.Skip;
            }
            if ("Click to view product!".equals(text) || "Click to view details!".equals(text)) {
                productEntry = true;
            }
        }
        if (productEntry && (menuType == BazaarMenuType.Main || menuType == BazaarMenuType.ItemGroup)) {
            return MenuEntry.DirectProduct;
        }
        return menuType == BazaarMenuType.Main ? MenuEntry.Skip : MenuEntry.Other;
    }

    static boolean isSingleProductMenuEntry(List<Component> lore, @Nullable BazaarMenuType menuType) {
        if (menuType != BazaarMenuType.Main && menuType != BazaarMenuType.ItemGroup) {
            return false;
        }
        var singleProduct = false;
        for (var line : lore) {
            var text = Utils.cleanDisplayName(line.getString());
            if ("Click to view products!".equals(text)) {
                return false;
            }
            if ("Click to view product!".equals(text)) {
                singleProduct = true;
            }
        }
        return singleProduct;
    }

}
