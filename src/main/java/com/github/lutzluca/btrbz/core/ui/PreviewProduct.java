package com.github.lutzluca.btrbz.core.ui;

import lombok.Getter;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Shared items for passive UI examples. Names, rarity colors, materials and glint were checked against
 * https://api.hypixel.net/v2/resources/skyblock/items on 2026-10-29. Market values remain illustrative.
 * Item stacks are created lazily so loading a preview definition does not initialize Minecraft items.
 */
@Getter
public enum PreviewProduct {
    BoosterCookie("BOOSTER_COOKIE", "Booster Cookie", ChatFormatting.GOLD),
    EnchantedDiamond("ENCHANTED_DIAMOND", "Enchanted Diamond", ChatFormatting.GREEN),
    EnchantedGoldBlock("ENCHANTED_GOLD_BLOCK", "Enchanted Gold Block", ChatFormatting.BLUE),
    EnchantedEnderPearl("ENCHANTED_ENDER_PEARL", "Enchanted Ender Pearl", ChatFormatting.GREEN),
    EnchantedBlazeRod("ENCHANTED_BLAZE_ROD", "Enchanted Blaze Rod", ChatFormatting.BLUE),
    EnchantedQuartz("ENCHANTED_QUARTZ", "Enchanted Nether Quartz", ChatFormatting.GREEN),
    EnchantedEmerald("ENCHANTED_EMERALD", "Enchanted Emerald", ChatFormatting.GREEN),
    EnchantedSugarCane("ENCHANTED_SUGAR_CANE", "Enchanted Sugar Cane", ChatFormatting.BLUE);

    private final String productId;
    private final String displayName;
    private final ChatFormatting rarity;

    PreviewProduct(String productId, String displayName, ChatFormatting rarity) {
        this.productId = productId;
        this.displayName = displayName;
        this.rarity = rarity;
    }

    public Component nativeName() {
        return Component.literal(this.displayName).withStyle(this.rarity);
    }

    public ItemStack stack() {
        var item = switch (this) {
            case BoosterCookie -> Items.COOKIE;
            case EnchantedDiamond -> Items.DIAMOND;
            case EnchantedGoldBlock -> Items.GOLD_BLOCK;
            case EnchantedEnderPearl -> Items.ENDER_PEARL;
            case EnchantedBlazeRod -> Items.BLAZE_ROD;
            case EnchantedQuartz -> Items.QUARTZ;
            case EnchantedEmerald -> Items.EMERALD;
            case EnchantedSugarCane -> Items.SUGAR_CANE;
        };
        var stack = new ItemStack(item);
        stack.set(DataComponents.CUSTOM_NAME, this.nativeName());
        stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        return stack;
    }
}
