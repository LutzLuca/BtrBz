package com.github.lutzluca.btrbz.core.commands;

import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.data.conversions.ConversionSourceCounts;
import com.github.lutzluca.btrbz.data.conversions.ConversionStatus;
import com.github.lutzluca.btrbz.data.neu.NeuIndex;
import com.github.lutzluca.btrbz.data.neu.NeuIndexStatus;
import com.github.lutzluca.btrbz.utils.Notifier;
import java.time.Instant;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class DataCommandTest {

    @Test
    void healthyStatusHidesVerboseFlagsAndFormatsCountsCleanly() {
        var now = Instant.parse("2027-01-01T17:30:00Z");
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
            conv, neu, 5962, 2435, false, false, Optional.empty(), now);
        String text = message.getString();

        Assertions.assertTrue(text.startsWith("[BtrBz] Local data"));
        Assertions.assertTrue(text.contains("Bazaar catalog  1,917 products"));
        Assertions.assertTrue(text.contains("NEU index  2,749 crafts · 124 Forge · 1,112 NPC offers"));
        Assertions.assertTrue(text.contains("Hypixel NPC items  5,962 items · 2,435 sell prices"));
        Assertions.assertFalse(text.contains("running="));
        Assertions.assertFalse(text.contains("stale="));
        Assertions.assertFalse(text.contains("Missing: 0"));
        Assertions.assertFalse(text.contains("718677200Z"));
    }

    @Test
    void unhealthyStatusSurfacesMissingStaleRefreshingAndFailures() {
        var now = Instant.parse("2027-01-01T17:30:00Z");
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
            conv, neu, 100, 50, true, true, Optional.of("HTTP 503"), now);
        String text = message.getString();

        Assertions.assertTrue(text.contains("7 missing"));
        Assertions.assertTrue(text.contains("stale"));
        Assertions.assertTrue(text.contains("refreshing"));
        Assertions.assertTrue(text.contains("NEU failure: timeout"));
        Assertions.assertTrue(text.contains("NEU cache persist failure: disk full"));
        Assertions.assertTrue(text.contains("NPC items failure: HTTP 503"));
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
