package com.github.lutzluca.btrbz.core.commands;

import com.github.lutzluca.btrbz.core.appearance.UiColor;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.BazaarData.MarketSnapshot;
import com.github.lutzluca.btrbz.data.ProductCatalog;
import com.github.lutzluca.btrbz.data.conversions.ConversionStatus;
import com.github.lutzluca.btrbz.data.neu.NeuIndexService;
import com.github.lutzluca.btrbz.data.neu.NeuIndexStatus;
import com.github.lutzluca.btrbz.data.npc.NpcPricingService;
import com.github.lutzluca.btrbz.utils.Notifier;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Optional;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** Unified status and refresh command for live Bazaar data, Bazaar catalog, NEU index, and Hypixel NPC items. */
public final class DataCommand {

    private static final DateTimeFormatter UTC_MINUTE_FORMAT = DateTimeFormatter
        .ofPattern("yyyy-MM-dd HH:mm 'UTC'", Locale.ROOT)
        .withZone(ZoneOffset.UTC);

    private DataCommand() {}

    public static LiteralArgumentBuilder<FabricClientCommandSource> build(
        BazaarData bazaarData,
        NeuIndexService neuIndex,
        NpcPricingService npcPricing
    ) {
        ProductCatalog catalog = bazaarData.catalog();
        return ClientCommands
            .literal("data")
            .executes(_ -> {
                notifyStatus(bazaarData.currentSnapshot(), catalog.status(), neuIndex.status(), npcPricing);
                return 1;
            })
            .then(ClientCommands
                .literal("status")
                .executes(_ -> {
                    notifyStatus(bazaarData.currentSnapshot(), catalog.status(), neuIndex.status(), npcPricing);
                    return 1;
                }))
            .then(ClientCommands
                .literal("refresh")
                .executes(_ -> startRefresh(catalog, neuIndex, npcPricing, false))
                .then(ClientCommands
                    .literal("force")
                    .executes(_ -> startRefresh(catalog, neuIndex, npcPricing, true))));
    }

    private static int startRefresh(
        ProductCatalog catalog,
        NeuIndexService neuIndex,
        NpcPricingService npcPricing,
        boolean force
    ) {
        var started = new ArrayList<String>(3);
        boolean catalogStarted = catalog.refreshConversionIndex(true, force);
        if (catalogStarted) {
            started.add(force ? "Bazaar catalog (forced)" : "Bazaar catalog");
        }
        if (neuIndex.refreshNow(true)) {
            started.add("NEU index");
        }
        if (npcPricing.refreshItemsNow()) {
            started.add("NPC items");
        }

        String message = started.isEmpty()
            ? "Data refresh is already running"
            : "Started refresh for " + String.join(", ", started);
        Notifier.notifyPlayer(Notifier.prefix().append(Component.literal(message).withStyle(UiStyles.label())));
        return 1;
    }

    private static void notifyStatus(
        MarketSnapshot liveBazaar,
        ConversionStatus conv,
        NeuIndexStatus neu,
        NpcPricingService npcPricing
    ) {
        var npcItems = npcPricing.items();
        long pricedNpc = npcItems.itemsById().values().stream().filter(item -> item.hasNpcSellPrice()).count();
        Notifier.notifyPlayer(buildStatusMessage(
            liveBazaar,
            conv,
            neu,
            npcItems.size(),
            pricedNpc,
            npcPricing.isItemsStale(),
            npcPricing.isRefreshInFlight(),
            npcPricing.lastFailure(),
            Instant.now()));
    }

    static MutableComponent buildStatusMessage(
        MarketSnapshot liveBazaar,
        ConversionStatus conv,
        NeuIndexStatus neu,
        int npcTotal,
        long npcPriced,
        boolean npcStale,
        boolean npcRefreshing,
        Optional<String> npcFailure,
        Instant now
    ) {
        var counts = conv.sourceCounts();
        var message = Notifier.prefix()
            .append(Component.literal("Local data").withStyle(UiStyles.heading()));

        // 1. Live Bazaar snapshot
        message.append(Component.literal("\n"))
            .append(Component.literal("Live Bazaar").withStyle(UiStyles.action()))
            .append(Component.literal(": ").withStyle(UiStyles.muted()));
        if (liveBazaar.available()) {
            message.append(Component.literal(formatCount(liveBazaar.size()) + " products")
                .withStyle(UiStyles.primary()))
                .append(Component.literal(" (updated " + formatLiveAge(liveBazaar.sourceUpdatedAt(), now) + ")")
                    .withStyle(UiStyles.muted()));
        } else {
            message.append(Component.literal("unavailable").withStyle(UiStyles.color(UiColor.Warning)));
        }

        // 2. Bazaar catalog
        message.append(Component.literal("\n"))
            .append(Component.literal("Bazaar catalog").withStyle(UiStyles.action()))
            .append(Component.literal(": ").withStyle(UiStyles.muted()))
            .append(Component.literal(formatCount(counts.total()) + " products").withStyle(UiStyles.primary()))
            .append(Component.literal(" (" + formatLoadSource(conv.activeLoadSource())
                + ", neu " + formatCount(counts.neu())
                + ", derived " + formatCount(counts.derived()) + ")").withStyle(UiStyles.muted()))
            .append(Component.literal("\n  ").withStyle(UiStyles.muted()))
            .append(Component.literal("missing " + formatCount(conv.missingProductCount()))
                .withStyle(conv.missingProductCount() == 0
                    ? UiStyles.muted()
                    : UiStyles.color(UiColor.Warning)))
            .append(Component.literal(", commit " + shortCommit(conv.neuCommit()) + ", ")
                .withStyle(UiStyles.muted()))
            .append(Component.literal(conv.refreshInFlight() ? "refreshing" : "idle")
                .withStyle(conv.refreshInFlight() ? UiStyles.action() : UiStyles.muted()));

        // 3. NEU index
        message.append(Component.literal("\n"))
            .append(Component.literal("NEU index").withStyle(UiStyles.action()))
            .append(Component.literal(": ").withStyle(UiStyles.muted()))
            .append(Component.literal(formatCount(neu.craftingRecipeCount()) + " crafts").withStyle(UiStyles.primary()))
            .append(Component.literal(", ").withStyle(UiStyles.muted()))
            .append(Component.literal(formatCount(neu.forgeRecipeCount()) + " Forge").withStyle(UiStyles.primary()))
            .append(Component.literal(", ").withStyle(UiStyles.muted()))
            .append(Component.literal(formatCount(neu.npcShopOfferCount()) + " NPC offers")
                .withStyle(UiStyles.primary()))
            .append(Component.literal(" (" + formatLoadSource(neu.activeLoadSource()) + ")")
                .withStyle(UiStyles.muted()))
            .append(Component.literal("\n  commit " + shortCommit(neu.neuCommit())
                + ", checked " + formatChecked(neu.lastCheckedAt(), now) + ", ")
                .withStyle(UiStyles.muted()))
            .append(Component.literal(neu.refreshInFlight() ? "refreshing" : "idle")
                .withStyle(neu.refreshInFlight() ? UiStyles.action() : UiStyles.muted()));

        // 4. Hypixel NPC items
        message.append(Component.literal("\n"))
            .append(Component.literal("Hypixel NPC items").withStyle(UiStyles.action()))
            .append(Component.literal(": ").withStyle(UiStyles.muted()))
            .append(Component.literal(formatCount(npcTotal) + " items").withStyle(UiStyles.primary()))
            .append(Component.literal(", ").withStyle(UiStyles.muted()))
            .append(Component.literal(formatCount(npcPriced) + " sell prices").withStyle(UiStyles.primary()))
            .append(Component.literal("\n  ").withStyle(UiStyles.muted()))
            .append(Component.literal(npcStale ? "stale" : "fresh")
                .withStyle(npcStale ? UiStyles.color(UiColor.Warning) : UiStyles.muted()))
            .append(Component.literal(", ").withStyle(UiStyles.muted()))
            .append(Component.literal(npcRefreshing ? "refreshing" : "idle")
                .withStyle(npcRefreshing ? UiStyles.action() : UiStyles.muted()));

        conv.lastFailure().ifPresent(failure -> message.append(Component
            .literal("\nBazaar failure: " + failure.shortMessage())
            .withStyle(UiStyles.color(UiColor.Error))));
        neu.lastFailure().ifPresent(failure -> message.append(Component
            .literal("\nNEU failure: " + failure)
            .withStyle(UiStyles.color(UiColor.Error))));
        neu.lastPersistFailure().ifPresent(failure -> message.append(Component
            .literal("\nNEU cache persist failure: " + failure)
            .withStyle(UiStyles.color(UiColor.Warning))));
        npcFailure.ifPresent(failure -> message.append(Component
            .literal("\nNPC items failure: " + failure)
            .withStyle(UiStyles.color(UiColor.Error))));

        return message;
    }

    private static String formatCount(long count) {
        return String.format(Locale.ROOT, "%,d", count);
    }

    private static String formatLoadSource(Enum<?> source) {
        return source == null ? "unknown" : source.name();
    }

    private static String shortCommit(Optional<String> commit) {
        return commit.map(sha -> sha.length() > 8 ? sha.substring(0, 8) : sha).orElse("<none>");
    }

    private static String formatLiveAge(Optional<Instant> instant, Instant now) {
        return instant.map(value -> {
            long seconds = Math.max(0L, Duration.between(value, now).toSeconds());
            if (seconds == 0L) {
                return "just now";
            }
            if (seconds < 60L) {
                return seconds + "s ago";
            }
            if (seconds < 3_600L) {
                return (seconds / 60L) + "m ago";
            }
            return (seconds / 3_600L) + "h ago";
        }).orElse("unknown");
    }

    private static String formatChecked(Optional<Instant> instant, Instant now) {
        return instant.map(value -> {
            String formatted = UTC_MINUTE_FORMAT.format(value);
            long minutes = Math.max(0L, Duration.between(value, now).toMinutes());
            if (minutes < 1L) {
                return formatted + " (just now)";
            }
            if (minutes < 60L) {
                return formatted + " (" + minutes + "m ago)";
            }
            return formatted + " (" + (minutes / 60L) + "h ago)";
        }).orElse("<never>");
    }
}
