package com.github.lutzluca.btrbz.screen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.lutzluca.btrbz.screen.BazaarMenuClassifier.Signal;
import com.github.lutzluca.btrbz.screen.ScreenTracker.BazaarMenuType;
import org.junit.jupiter.api.Test;

class BazaarMenuClassifierTest {

    @Test
    void mainTitleWinsOverIdenticalGroupLore() {
        for (var title : new String[]{"Bazaar ➜ Mining", "Bazaar ➜ \"Sand\""}) {
            var menu = new BazaarMenuClassifier(title, 54, null);
            assertEquals(BazaarMenuType.Main, menu.menu().orElseThrow());
            assertFalse(menu.observe(10, Signal.Entry));
            assertFalse(menu.finish(false, true));
            assertEquals(BazaarMenuType.Main, menu.menu().orElseThrow());
        }
    }

    @Test
    void identicalSandTitlesStayPendingUntilControlsOrLoreArrive() {
        var group = new BazaarMenuClassifier("Mining ➜ Sand", 36, BazaarMenuType.Main);
        assertTrue(group.pendingWidgets());
        assertTrue(group.menu().isEmpty());
        assertFalse(group.observe(10, Signal.Other));
        assertTrue(group.observe(11, Signal.Entry));
        assertEquals(BazaarMenuType.ItemGroup, group.menu().orElseThrow());

        var item = new BazaarMenuClassifier("Mining ➜ Sand", 36, BazaarMenuType.ItemGroup);
        assertTrue(item.pendingWidgets());
        assertFalse(item.observe(10, Signal.Buy));
        assertTrue(item.menu().isEmpty());
        assertTrue(item.observe(11, Signal.Sell));
        assertFalse(item.pendingWidgets());
        assertFalse(item.finish(true, true));
        assertEquals(BazaarMenuType.Item, item.menu().orElseThrow());
    }

    @Test
    void missingArrowAndIdenticalTruncatedTitlesDoNotRequirePreviousScreen() {
        var title = "Uncommon Hunting Wisdom Booster";
        var graphs = new BazaarMenuClassifier(title, 45, null);
        assertFalse(graphs.pendingWidgets());
        assertFalse(graphs.observe(12, Signal.Volume));
        assertTrue(graphs.observe(10, Signal.Price));
        assertEquals(BazaarMenuType.Graphs, graphs.menu().orElseThrow());

        var buy = new BazaarMenuClassifier(title, 36, BazaarMenuType.Item);
        assertTrue(buy.pendingWidgets());
        assertFalse(buy.observe(10, Signal.One));
        assertTrue(buy.observe(14, Signal.Fill));
        assertEquals(BazaarMenuType.InstaBuy, buy.menu().orElseThrow());
    }

    @Test
    void partialSuffixCannotStealGraphsAsGroup() {
        var menu = new BazaarMenuClassifier("Long product ➜ Gr", 45, BazaarMenuType.Item);
        assertFalse(menu.observe(11, Signal.Entry));
        assertFalse(menu.observe(10, Signal.Price));
        assertTrue(menu.observe(12, Signal.Volume));
        assertEquals(BazaarMenuType.Graphs, menu.menu().orElseThrow());
    }

    @Test
    void onlyCurrentEvidenceCountsWhenPacketsAreReorderedOrReplaced() {
        var group = new BazaarMenuClassifier("(12/12) Oddities ➜ Shards", 54, BazaarMenuType.ItemGroup);
        assertFalse(group.observe(12, Signal.Entry));
        assertFalse(group.observe(12, Signal.Other));
        assertFalse(group.observe(10, Signal.Other));
        assertTrue(group.observe(16, Signal.Entry));
        assertEquals(BazaarMenuType.ItemGroup, group.menu().orElseThrow());
    }

    @Test
    void finalFallbackPrefersGraphButtonOverSharedOrdersBook() {
        var item = new BazaarMenuClassifier("Mining ➜ Sand", 36, null);
        assertTrue(item.finish(true, true));
        assertEquals(BazaarMenuType.Item, item.menu().orElseThrow());
        var group = new BazaarMenuClassifier("Mining ➜ Sand", 36, null);
        assertTrue(group.finish(false, true));
        assertEquals(BazaarMenuType.ItemGroup, group.menu().orElseThrow());
    }

    @Test
    void unrelatedContainersAndIncompleteControlsDoNotVerify() {
        var unrelated = new BazaarMenuClassifier("Calendar and Events", 45, null);
        assertFalse(unrelated.observe(10, Signal.Entry));
        assertFalse(unrelated.finish(false, true));
        var pending = new BazaarMenuClassifier("Foo ➜ Bar", 36, BazaarMenuType.Main);
        assertTrue(pending.pendingWidgets());
        assertFalse(pending.observe(10, Signal.Buy));
        assertFalse(pending.finish(false, true));
        assertFalse(pending.pendingWidgets());
        assertFalse(pending.observe(11, Signal.Sell));
        assertTrue(pending.menu().isEmpty());
        var confirm = new BazaarMenuClassifier("Confirm", 27, null);
        assertTrue(confirm.menu().isEmpty());
    }

    @Test
    void recognizesOnlyEntryLore() {
        assertTrue(BazaarMenuClassifier.isEntryHint("§eClick to view products!"));
        assertTrue(BazaarMenuClassifier.isEntryHint("Click to view product!"));
        assertTrue(BazaarMenuClassifier.isEntryHint("Click to view details!"));
        assertFalse(BazaarMenuClassifier.isEntryHint("Click to view!"));
        assertFalse(BazaarMenuClassifier.isEntryHint("Click to toggle view!"));
    }
}
