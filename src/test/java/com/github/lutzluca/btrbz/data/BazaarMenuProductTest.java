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
        ConversionIndex.SCHEMA_VERSION, "now", null, Map.of(
            "FACTION_RABBIT_HAYBALE", new ConversionProductEntry("§fHaybale", new ProductNameSource.Derived()),
            "FACTION_RABBIT_LAVENDER", new ConversionProductEntry("Lavender", new ProductNameSource.Derived()),
            "REDSTONE", new ConversionProductEntry("Redstone", new ProductNameSource.Derived()),
            "A", new ConversionProductEntry("Duplicate", new ProductNameSource.Derived()),
            "B", new ConversionProductEntry("Duplicate", new ProductNameSource.Derived())))));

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

    private static ItemStack head(String name, String... lore) {
        var stack = new ItemStack(Holder.direct(Items.PLAYER_HEAD));
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        stack.set(DataComponents.LORE,
            new ItemLore(Arrays.stream(lore).<Component>map(Component::literal).toList()));
        return stack;
    }
}
