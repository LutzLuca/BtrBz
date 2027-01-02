package com.github.lutzluca.btrbz.data;

import com.github.lutzluca.btrbz.data.conversions.ConversionIndex;
import com.github.lutzluca.btrbz.data.conversions.ConversionIndexService;
import com.github.lutzluca.btrbz.data.conversions.ConversionProductEntry;
import com.github.lutzluca.btrbz.data.conversions.ProductNameSource;
import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class BazaarMenuProductTest {
    private final BazaarData market = new BazaarData(new ConversionIndexService(new ConversionIndex(
        ConversionIndex.SCHEMA_VERSION, "now", null, Map.ofEntries(
            Map.entry("FACTION_RABBIT_HAYBALE",
                new ConversionProductEntry("§fHaybale", new ProductNameSource.Derived())),
            Map.entry("FACTION_RABBIT_LAVENDER",
                new ConversionProductEntry("Lavender", new ProductNameSource.Derived())),
            Map.entry("REDSTONE", new ConversionProductEntry("Redstone", new ProductNameSource.Derived())),
            Map.entry("A", new ConversionProductEntry("Duplicate", new ProductNameSource.Derived())),
            Map.entry("B", new ConversionProductEntry("Duplicate", new ProductNameSource.Derived())),
            Map.entry("ENCHANTMENT_CHAMPION_1",
                new ConversionProductEntry("§fChampion I", new ProductNameSource.Neu("CHAMPION;1"))),
            Map.entry("ENCHANTMENT_EXECUTE_6",
                new ConversionProductEntry("§9Execute VI", new ProductNameSource.Neu("EXECUTE;6"))),
            Map.entry("ENCHANTMENT_FEATHER_FALLING_10",
                new ConversionProductEntry("§dFeather Falling X", new ProductNameSource.Neu("FEATHER_FALLING;10"))),
            Map.entry("ENCHANTMENT_SCUBA_2",
                new ConversionProductEntry("§fScuba 2", new ProductNameSource.Neu("SCUBA;2"))),
            Map.entry("FTX_3070",
                new ConversionProductEntry("§9FTX 3070", new ProductNameSource.Neu("FTX_3070")))))));

    @BeforeAll
    static void bootstrapItems() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void resolvesParsedOrdersFromProductTextWithoutCustomData() {
        var buy = head("Buy Order", "Price per unit: 11,000.1 coins", "Order: 4x Haybale", "Total price: 44,000 coins");
        var sell = head("Sell Offer", "Price per unit: 11,000 coins", "Selling: 4x Haybale", "You earn: 44,000 coins");
        var existing = head("BUY Haybale", "Order amount: 4x", "Price per unit: 11,000.1 coins");

        var expected = Optional.of("FACTION_RABBIT_HAYBALE");
        Assertions.assertEquals(expected,
            OrderInfoParser.parseSetOrderItem(buy, this.market).product().bazaarProductId());
        Assertions.assertEquals(expected,
            OrderInfoParser.parseSetOrderItem(sell, this.market).product().bazaarProductId());
        Assertions.assertEquals(expected,
            OrderInfoParser.parseOrderInfo(existing, 12, this.market).orElseThrow().product().bazaarProductId());
    }

    @Test
    void keepsListingEvidenceOutOfOrdinaryStackResolution() {
        var listing = head("Haybale", "Click to view details!");
        Assertions.assertTrue(this.market.resolveProduct(listing).bazaarProductId().isEmpty());
        Assertions.assertEquals(Optional.of("FACTION_RABBIT_HAYBALE"),
            this.market.resolveMenuProduct(listing).bazaarProductId());
        Assertions.assertTrue(this.market.resolveProduct(listing).bazaarProductId().isEmpty());
    }

    @Test
    void preservesExplicitIdsAndRefusesAmbiguousOrUnknownNames() {
        var stack = head("Haybale");
        var tag = new CompoundTag();
        tag.putString("id", "UNINDEXED_ID");
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        Assertions.assertEquals(Optional.of("UNINDEXED_ID"), this.market.resolveMenuProduct(stack).bazaarProductId());

        tag.putString("id", "FACTION_RABBIT");
        var mismatched = head("Redstone");
        mismatched.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        Assertions.assertTrue(this.market.resolveMenuProduct(mismatched).bazaarProductId().isEmpty());

        var rabbit = head("Haybale");
        tag.putString("faction_rabbit_id", "lavender");
        rabbit.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        Assertions.assertEquals(Optional.of("FACTION_RABBIT_LAVENDER"),
            this.market.resolveMenuProduct(rabbit).bazaarProductId());

        Assertions.assertTrue(this.market.resolveMenuProduct(head("Duplicate")).bazaarProductId().isEmpty());
        Assertions.assertTrue(this.market.resolveMenuProduct(head("Unknown Rabbit")).bazaarProductId().isEmpty());
    }

    @Test
    void resolvesTrailingArabicNumeralsOnlyForSingleProductMenuEntries() {
        var singleBook = book("§dExecute 6", "1 product", "§eClick to view product!");
        var singleHead = head("§dExecute 6", "1 product", "§eClick to view product!");
        var tierOne = head("Champion 1", "1 product", "Click to view product!");
        var tierTen = head("Feather Falling 10", "1 product", "Click to view product!");
        var exactArabic = head("Scuba 2", "1 product", "Click to view product!");
        var highNumber = head("FTX 3070", "1 product", "Click to view product!");

        Assertions.assertEquals(Optional.of("ENCHANTMENT_EXECUTE_6"),
            this.market.resolveMenuProduct(singleBook).bazaarProductId());
        Assertions.assertEquals(Optional.of("ENCHANTMENT_EXECUTE_6"),
            this.market.resolveMenuProduct(singleHead).bazaarProductId());
        Assertions.assertEquals(Optional.of("ENCHANTMENT_CHAMPION_1"),
            this.market.resolveMenuProduct(tierOne).bazaarProductId());
        Assertions.assertEquals(Optional.of("ENCHANTMENT_FEATHER_FALLING_10"),
            this.market.resolveMenuProduct(tierTen).bazaarProductId());
        Assertions.assertEquals(Optional.of("ENCHANTMENT_SCUBA_2"),
            this.market.resolveMenuProduct(exactArabic).bazaarProductId());
        Assertions.assertEquals(Optional.of("FTX_3070"),
            this.market.resolveMenuProduct(highNumber).bazaarProductId());

        // Ordinary non-book stack resolution never uses menu lore fallback.
        Assertions.assertTrue(this.market.resolveProduct(singleHead).bazaarProductId().isEmpty());

        // Negative guards: multi-product group, missing single-product lore, or non-matching suffix.
        var multiGroup = head("Execute 6", "2 products", "§eClick to view products!");
        var conflictingLore = head("Execute 6", "Click to view product!", "Click to view products!");
        var detailsOnly = head("Execute 6", "Click to view details!");
        var noLore = head("Execute 6");
        var outOfRange = head("Execute 11", "Click to view product!");
        var rangeSuffix = head("Execute 6-7", "Click to view product!");

        Assertions.assertTrue(this.market.resolveMenuProduct(multiGroup).bazaarProductId().isEmpty());
        Assertions.assertTrue(this.market.resolveMenuProduct(conflictingLore).bazaarProductId().isEmpty());
        Assertions.assertTrue(this.market.resolveMenuProduct(detailsOnly).bazaarProductId().isEmpty());
        Assertions.assertTrue(this.market.resolveMenuProduct(noLore).bazaarProductId().isEmpty());
        Assertions.assertTrue(this.market.resolveMenuProduct(outOfRange).bazaarProductId().isEmpty());
        Assertions.assertTrue(this.market.resolveMenuProduct(rangeSuffix).bazaarProductId().isEmpty());
    }

    @Test
    void convertsOnlyValidTrailingArabicTiersUpToTen() {
        Assertions.assertEquals(Optional.of("Execute I"), BazaarData.trailingArabicToRoman("Execute 1"));
        Assertions.assertEquals(Optional.of("Execute II"), BazaarData.trailingArabicToRoman("Execute 2"));
        Assertions.assertEquals(Optional.of("Execute III"), BazaarData.trailingArabicToRoman("Execute 3"));
        Assertions.assertEquals(Optional.of("Execute IV"), BazaarData.trailingArabicToRoman("Execute 4"));
        Assertions.assertEquals(Optional.of("Execute V"), BazaarData.trailingArabicToRoman("Execute 5"));
        Assertions.assertEquals(Optional.of("Execute VI"), BazaarData.trailingArabicToRoman("§dExecute 6"));
        Assertions.assertEquals(Optional.of("Execute VII"), BazaarData.trailingArabicToRoman("Execute 7"));
        Assertions.assertEquals(Optional.of("Execute VIII"), BazaarData.trailingArabicToRoman("Execute 8"));
        Assertions.assertEquals(Optional.of("Execute IX"), BazaarData.trailingArabicToRoman("Execute 9"));
        Assertions.assertEquals(Optional.of("Feather Falling X"),
            BazaarData.trailingArabicToRoman("Feather Falling 10"));

        Assertions.assertTrue(BazaarData.trailingArabicToRoman("Execute 0").isEmpty());
        Assertions.assertTrue(BazaarData.trailingArabicToRoman("Execute 06").isEmpty());
        Assertions.assertTrue(BazaarData.trailingArabicToRoman("Execute 11").isEmpty());
        Assertions.assertTrue(BazaarData.trailingArabicToRoman("FTX 3070").isEmpty());
        Assertions.assertTrue(BazaarData.trailingArabicToRoman("Growth 6-7").isEmpty());
        Assertions.assertTrue(BazaarData.trailingArabicToRoman("Execute VI").isEmpty());
        Assertions.assertTrue(BazaarData.trailingArabicToRoman("Execute").isEmpty());
        Assertions.assertTrue(BazaarData.trailingArabicToRoman("6").isEmpty());
    }

    private static ItemStack book(String name, String... lore) {
        var stack = new ItemStack(Holder.direct(Items.ENCHANTED_BOOK));
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        stack.set(DataComponents.LORE,
            new ItemLore(Arrays.stream(lore).<Component>map(Component::literal).toList()));
        return stack;
    }

    private static ItemStack head(String name, String... lore) {
        var stack = new ItemStack(Holder.direct(Items.PLAYER_HEAD));
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        stack.set(DataComponents.LORE,
            new ItemLore(Arrays.stream(lore).<Component>map(Component::literal).toList()));
        return stack;
    }
}
