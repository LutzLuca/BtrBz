package com.github.lutzluca.btrbz.core.productinfo;

import com.github.lutzluca.btrbz.data.npc.NpcItemCatalog;
import com.github.lutzluca.btrbz.data.npc.NpcItemMetadata;
import com.github.lutzluca.btrbz.screen.ScreenTracker.BazaarMenuType;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class NpcTooltipTest {

    @Test
    void enforcesLockedDownMenuScopeForNpcTooltips() {
        List<Component> groupLore = List.of(Component.literal("§73 products"),
            Component.literal("§eClick to view products!"));
        List<Component> productLore = List.of(Component.literal("§eClick to view product!"));

        Assertions.assertFalse(ProductInfoMatching.allowsNpcTooltip(
            BazaarMenuType.Main, 11, false, false, false, "Diamond", groupLore));
        Assertions.assertTrue(ProductInfoMatching.allowsNpcTooltip(
            BazaarMenuType.Main, 11, false, false, false, "Diamond", productLore));
        Assertions.assertTrue(ProductInfoMatching.allowsNpcTooltip(
            BazaarMenuType.ItemGroup, 11, false, false, false, "Enchanted Diamond", productLore));
        Assertions.assertTrue(ProductInfoMatching.allowsNpcTooltip(
            BazaarMenuType.Item, 13, false, false, false, "Enchanted Diamond", List.of()));
        Assertions.assertFalse(ProductInfoMatching.allowsNpcTooltip(
            BazaarMenuType.Item, 10, false, false, false, "Buy Instantly", List.of()));
        Assertions.assertFalse(ProductInfoMatching.allowsNpcTooltip(
            BazaarMenuType.InstaBuy, 12, false, false, false, "Buy a stack!", List.of()));
        Assertions.assertFalse(ProductInfoMatching.allowsNpcTooltip(
            null, 49, false, false, false, "Go Back", List.of()));
        Assertions.assertFalse(ProductInfoMatching.allowsNpcTooltip(
            null, 0, false, false, true, " ", List.of()));
        Assertions.assertTrue(ProductInfoMatching.allowsNpcTooltip(
            null, 0, true, false, false, "Aspect of the Dragons", List.of()));
    }

    @Test
    void rendersNpcSellThroughTheSameTooltipPipelineAsBazaarPricesWithShiftTotals() {
        var quantity = new ProductInfoQuantity(ProductInfoQuantity.Source.STACK, OptionalInt.of(64));

        // Combined Bazaar + NPC Sell uses one single separator and one Shift hint.
        var combined = new ProductInfoTooltip.Prices(34.4, 0.7).withDisplay(true, true, 2.0);
        var combinedUnit = new ArrayList<Component>();
        ProductInfoTooltip.append(combinedUnit, combined, quantity, false);
        Assertions.assertEquals(
            List.of(
                "",
                "Hold SHIFT for stack total (64 items)",
                "Buy Price: 34.4 coins",
                "Sell Price: 0.7 coins",
                "NPC Sell: 2.0 coins"),
            combinedUnit.stream().map(Component::getString).toList());

        var combinedShift = new ArrayList<Component>();
        ProductInfoTooltip.append(combinedShift, combined, quantity, true);
        Assertions.assertEquals(
            List.of(
                "",
                "Stack total (64 items)",
                "Buy Price: 2,201.6 coins (64x)",
                "Sell Price: 44.8 coins (64x)",
                "NPC Sell: 128.0 coins (64x)"),
            combinedShift.stream().map(Component::getString).toList());

        // Buy-only mode (Ironman Booster Cookie) hides Sell Price cleanly.
        var buyOnly = new ProductInfoTooltip.Prices(12_000_000.0, 11_800_000.0).withDisplay(true, false, null);
        var buyOnlyLines = new ArrayList<Component>();
        ProductInfoTooltip.append(buyOnlyLines, buyOnly,
            new ProductInfoQuantity(ProductInfoQuantity.Source.STACK, OptionalInt.of(1)), false);
        Assertions.assertEquals(
            List.of("", "Buy Price: 12,000,000.0 coins"),
            buyOnlyLines.stream().map(Component::getString).toList());

        // NPC-only path (non-Bazaar item, paused Bazaar, or restricted profile) uses the exact same pipeline.
        var npcOnly = ProductInfoTooltip.Prices.npcOnly(2.5);
        var npcShift = new ArrayList<Component>();
        ProductInfoTooltip.append(npcShift, npcOnly, quantity, true);
        Assertions.assertEquals(
            List.of(
                "",
                "Stack total (64 items)",
                "NPC Sell: 160.0 coins (64x)"),
            npcShift.stream().map(Component::getString).toList());

        var set = new NpcItemCatalog.MuseumArmorSetValuation("LAPIS_ARMOR", 4, 4, 2_000.0, List.of());
        var setLines = new ArrayList<Component>();
        ProductInfoTooltip.appendMuseumArmorSet(setLines, set, true);
        Assertions.assertEquals(
            List.of("", "NPC Sell (Set, 4 pcs): 2,000.0 coins"),
            setLines.stream().map(Component::getString).toList());
    }

    @Test
    void validatesNpcDisplayedNameWhileAllowingReforgedAndStarredSkyBlockGear() {
        var aotd = new NpcItemMetadata("ASPECT_OF_THE_DRAGON", "Aspect of the Dragons", 100_000.0,
            "SWORD", "LEGENDARY", null, "COMBAT", Set.of());
        var stone = new NpcItemMetadata("STONE", "Stone", 1.0, null, "COMMON", null, null, Set.of());
        var diamond = new NpcItemMetadata("DIAMOND", "Diamond", 8.0, null, "COMMON", null, null, Set.of());

        Assertions.assertTrue(ProductInfoContextResolver.matchesNpcDisplayedName("Aspect of the Dragons", aotd));
        Assertions.assertTrue(ProductInfoContextResolver.matchesNpcDisplayedName(
            "§6Spicy Aspect of the Dragons §6✪✪✪✪✪", aotd));
        Assertions.assertTrue(ProductInfoContextResolver.matchesNpcDisplayedName(
            "§6⚚ Aspect of the Dragons §6✪✪✪", aotd));
        Assertions.assertFalse(ProductInfoContextResolver.matchesNpcDisplayedName("Click to claim!", aotd));
        Assertions.assertFalse(ProductInfoContextResolver.matchesNpcDisplayedName(
            "Enchanted Aspect of the Dragons", aotd));
        Assertions.assertFalse(ProductInfoContextResolver.matchesNpcDisplayedName("Redstone", stone));
        Assertions.assertFalse(ProductInfoContextResolver.matchesNpcDisplayedName("Enchanted Diamond", diamond));
        Assertions.assertTrue(ProductInfoContextResolver.matchesNpcDisplayedName("Diamond", diamond));
        Assertions.assertFalse(ProductInfoContextResolver.matchesNpcDisplayedName(" ", aotd));
    }
}
