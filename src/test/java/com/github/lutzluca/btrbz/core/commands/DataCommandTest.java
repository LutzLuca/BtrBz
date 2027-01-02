package com.github.lutzluca.btrbz.core.commands;

import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.data.BazaarData.BazaarProduct;
import com.github.lutzluca.btrbz.data.BazaarData.MarketSnapshot;
import com.github.lutzluca.btrbz.data.conversions.ConversionSourceCounts;
import com.github.lutzluca.btrbz.data.conversions.ConversionStatus;
import com.github.lutzluca.btrbz.data.neu.NeuIndex;
import com.github.lutzluca.btrbz.data.neu.NeuIndexStatus;
import com.github.lutzluca.btrbz.utils.Notifier;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class DataCommandTest {

    @Test
    void healthyStatusHidesVerboseFlagsAndFormatsCountsCleanly() {
        var now = Instant.parse("2027-01-01T17:30:00Z");
        var liveBazaar = MarketSnapshot.fromProducts(
            Map.of(
                "ENCHANTED_DIAMOND", BazaarProduct.of(List.of(), List.of()),
                "BOOSTER_COOKIE", BazaarProduct.of(List.of(), List.of())),
            Instant.parse("2027-01-01T17:29:48Z"));
        var conv = new ConversionStatus(
            ConversionStatus.IndexLoadSource.RemoteRefresh,
            new ConversionSourceCounts(1917, 0),
            0,
            Optional.of("31a2df02abcdef"),
            "2027-01-01T17:15:00Z",
            Optional.of("2027-01-01T17:15:00Z"),
            Optional.empty(),
            false);
        var neu = new NeuIndexStatus(
            NeuIndexStatus.LoadSource.RemoteRefresh,
            Optional.of("31a2df02abcdef"),
            Optional.of(Instant.parse("2027-01-01T17:15:00Z")),
            Optional.of(Instant.parse("2027-01-01T17:15:53.718677200Z")),
            2749,
            124,
            1112,
            NeuIndex.ParseSummary.EMPTY,
            false,
            Optional.empty(),
            Optional.empty());

        var message = DataCommand.buildStatusMessage(
            liveBazaar, conv, neu, 5962, 2435, false, false, Optional.empty(), now);
        String text = message.getString();

        Assertions.assertTrue(text.startsWith("[BtrBz] Local data\n"));
        Assertions.assertTrue(text.contains("Live Bazaar: 2 products (updated 12s ago)"));
        Assertions.assertTrue(text.contains("Bazaar catalog: 1,917 products (RemoteRefresh, neu 1,917, derived 0)"));
        Assertions.assertTrue(text.contains("missing 0, commit 31a2df02, idle"));
        Assertions.assertTrue(text.contains("NEU index: 2,749 crafts, 124 Forge, 1,112 NPC offers (RemoteRefresh)"));
        Assertions.assertTrue(text.contains("commit 31a2df02, checked 2027-01-01 17:15 UTC (14m ago), idle"));
        Assertions.assertTrue(text.contains("Hypixel NPC items: 5,962 items, 2,435 sell prices"));
        Assertions.assertTrue(text.contains("fresh, idle"));
        Assertions.assertFalse(text.contains("·"));
        Assertions.assertFalse(text.contains("running="));
        Assertions.assertFalse(text.contains("stale="));
        Assertions.assertFalse(text.contains("718677200Z"));
    }

    @Test
    void unhealthyStatusSurfacesUnavailableMarketMissingStaleRefreshingAndFailures() {
        var now = Instant.parse("2027-01-01T17:30:00Z");
        var liveBazaar = MarketSnapshot.fromProducts(Map.of());
        var conv = new ConversionStatus(
            ConversionStatus.IndexLoadSource.LocalCache,
            new ConversionSourceCounts(1900, 10),
            7,
            Optional.empty(),
            "",
            Optional.empty(),
            Optional.empty(),
            true);
        var neu = new NeuIndexStatus(
            NeuIndexStatus.LoadSource.LocalCache,
            Optional.empty(),
            Optional.empty(),
            Optional.empty(),
            10,
            2,
            3,
            NeuIndex.ParseSummary.EMPTY,
            true,
            Optional.of("timeout"),
            Optional.of("disk full"));

        var message = DataCommand.buildStatusMessage(
            liveBazaar, conv, neu, 100, 50, true, true, Optional.of("HTTP 503"), now);
        String text = message.getString();

        Assertions.assertTrue(text.contains("Live Bazaar: unavailable"));
        Assertions.assertTrue(text.contains("missing 7"));
        Assertions.assertTrue(text.contains("stale, refreshing"));
        Assertions.assertTrue(text.contains("checked <never>"));
        Assertions.assertTrue(text.contains("NEU failure: timeout"));
        Assertions.assertTrue(text.contains("NEU cache persist failure: disk full"));
        Assertions.assertTrue(text.contains("NPC items failure: HTTP 503"));
        Assertions.assertFalse(text.contains("·"));
    }

    @Test
    void notifierPrefixStylesBracketedTagGoldWithoutLeakingToAppendedText() {
        var message = Notifier.prefix().append(Component.literal("Hello"));
        Assertions.assertEquals("[BtrBz] Hello", message.getString());
        Assertions.assertEquals(UiStyles.primary(), message.getStyle());
        Assertions.assertEquals(UiStyles.modPrefix(), message.getSiblings().get(0).getStyle());
        Assertions.assertNull(message.getSiblings().get(1).getStyle().getColor());
    }
}
