package com.github.lutzluca.btrbz.core.productinfo;

import com.github.lutzluca.btrbz.core.productinfo.ProductInfoContextResolver.MenuContext;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.conversions.ConversionIndex;
import com.github.lutzluca.btrbz.data.conversions.ConversionIndexService;
import com.github.lutzluca.btrbz.data.conversions.ConversionProductEntry;
import com.github.lutzluca.btrbz.data.conversions.ProductNameSource;
import com.github.lutzluca.btrbz.screen.ScreenTracker.BazaarMenuType;
import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class ProductInfoContextResolverTest {

    private final ProductInfoContextResolver resolver = new ProductInfoContextResolver(new BazaarData(
        new ConversionIndexService(new ConversionIndex(
            ConversionIndex.SCHEMA_VERSION, "now", null, Map.ofEntries(
                Map.entry("ENCHANTMENT_CHAMPION_1",
                    new ConversionProductEntry("§fChampion I", new ProductNameSource.Neu("CHAMPION;1"))),
                Map.entry("ENCHANTMENT_COUNTER_STRIKE_5",
                    new ConversionProductEntry("§aCounter-Strike V", new ProductNameSource.Neu("COUNTER_STRIKE;5"))),
                Map.entry("ENCHANTMENT_EXECUTE_6",
                    new ConversionProductEntry("§9Execute VI", new ProductNameSource.Neu("EXECUTE;6"))),
                Map.entry("ENCHANTMENT_ARCANE_6",
                    new ConversionProductEntry("§9Woodsplitter VI", new ProductNameSource.Neu("ARCANE;6"))),
                Map.entry("ENCHANTMENT_FEATHER_FALLING_10",
                    new ConversionProductEntry("§dFeather Falling X",
                        new ProductNameSource.Neu("FEATHER_FALLING;10"))),
                Map.entry("ENCHANTMENT_SCUBA_2",
                    new ConversionProductEntry("§fScuba 2", new ProductNameSource.Neu("SCUBA;2"))))))));

    @BeforeAll
    static void bootstrapItems() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void resolvesBazaarSingleProductCategoryItemsWithTrailingArabicNumerals() {
        var groupMenu = new MenuContext("(1/4) Enchantments ➜ Normal Ench...", BazaarMenuType.ItemGroup, 39);
        var mainMenu = new MenuContext("Bazaar ➜ Oddities", BazaarMenuType.Main, 11);

        var executeBook = stack(Items.ENCHANTED_BOOK, "§dExecute 6",
            "1 product", "", "Buy price: 35,788,966 coins", "", "§eClick to view product!");
        var executeHead = stack(Items.PLAYER_HEAD, "§dExecute 6", "1 product", "§eClick to view product!");
        var champion = stack(Items.ENCHANTED_BOOK, "Champion 1", "1 product", "Click to view product!");
        var counterStrike = stack(Items.ENCHANTED_BOOK, "Counter-Strike 5", "1 product", "Click to view product!");
        var woodsplitter = stack(Items.ENCHANTED_BOOK, "Woodsplitter 6", "1 product", "Click to view product!");
        var featherFalling = stack(Items.ENCHANTED_BOOK, "Feather Falling 10", "1 product", "Click to view product!");
        var scuba = stack(Items.ENCHANTED_BOOK, "Scuba 2", "1 product", "Click to view product!");

        var resolvedExecute = this.resolver.resolve(executeBook, groupMenu, true);
        Assertions.assertNotNull(resolvedExecute);
        Assertions.assertEquals(Optional.of("ENCHANTMENT_EXECUTE_6"), resolvedExecute.product().bazaarProductId());
        Assertions.assertEquals("Execute VI", resolvedExecute.product().strippedName());
        Assertions.assertEquals(1, resolvedExecute.quantity().count().orElseThrow());

        var resolvedMain = this.resolver.resolve(executeHead, mainMenu, true);
        Assertions.assertNotNull(resolvedMain);
        Assertions.assertEquals(Optional.of("ENCHANTMENT_EXECUTE_6"), resolvedMain.product().bazaarProductId());

        Assertions.assertEquals(Optional.of("ENCHANTMENT_CHAMPION_1"),
            this.resolver.resolve(champion, groupMenu, true).product().bazaarProductId());
        Assertions.assertEquals(Optional.of("ENCHANTMENT_COUNTER_STRIKE_5"),
            this.resolver.resolve(counterStrike, groupMenu, true).product().bazaarProductId());
        Assertions.assertEquals(Optional.of("ENCHANTMENT_ARCANE_6"),
            this.resolver.resolve(woodsplitter, groupMenu, true).product().bazaarProductId());
        Assertions.assertEquals(Optional.of("ENCHANTMENT_FEATHER_FALLING_10"),
            this.resolver.resolve(featherFalling, groupMenu, true).product().bazaarProductId());
        Assertions.assertEquals(Optional.of("ENCHANTMENT_SCUBA_2"),
            this.resolver.resolve(scuba, groupMenu, true).product().bazaarProductId());
    }

    @Test
    void rejectsArabicTierFallbackOutsideBazaarSingleProductEntries() {
        var groupMenu = new MenuContext("(1/4) Enchantments ➜ Normal Ench...", BazaarMenuType.ItemGroup, 39);
        var chestMenu = new MenuContext("Chest", null, 0);
        var itemMenu = new MenuContext("Enchantments ➜ Execute VI", BazaarMenuType.Item, 13);

        var multiProductGroup = stack(Items.ENCHANTED_BOOK, "Execute 6", "2 products", "§eClick to view products!");
        var detailsEntry = stack(Items.ENCHANTED_BOOK, "Execute 6", "§eClick to view details!");
        var missingLore = stack(Items.ENCHANTED_BOOK, "Execute 6");
        var singleProductBook = stack(Items.ENCHANTED_BOOK, "Execute 6", "1 product", "§eClick to view product!");
        var outOfRange = stack(Items.ENCHANTED_BOOK, "Execute 11", "1 product", "§eClick to view product!");
        var rangeGroup = stack(Items.ENCHANTED_BOOK, "Execute 6-7", "1 product", "§eClick to view product!");

        Assertions.assertNull(this.resolver.resolve(multiProductGroup, groupMenu, true));
        Assertions.assertNull(this.resolver.resolve(multiProductGroup, groupMenu, false));
        Assertions.assertNull(this.resolver.resolve(detailsEntry, groupMenu, true));
        Assertions.assertNull(this.resolver.resolve(missingLore, groupMenu, true));
        Assertions.assertNull(this.resolver.resolve(singleProductBook, null, true));
        Assertions.assertNull(this.resolver.resolve(singleProductBook, chestMenu, true));
        Assertions.assertNull(this.resolver.resolve(singleProductBook, itemMenu, true));
        Assertions.assertNull(this.resolver.resolve(outOfRange, groupMenu, true));
        Assertions.assertNull(this.resolver.resolve(rangeGroup, groupMenu, true));
    }

    private static ItemStack stack(Item item, String name, String... lore) {
        var stack = new ItemStack(Holder.direct(item));
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        stack.set(DataComponents.LORE,
            new ItemLore(Arrays.stream(lore).<Component>map(Component::literal).toList()));
        return stack;
    }
}
