package com.github.lutzluca.btrbz.core.commands;

import com.github.lutzluca.btrbz.core.appearance.UiColor;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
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
import net.minecraft.network.chat.HoverEvent.ShowText;
import net.minecraft.network.chat.MutableComponent;

/** Unified status and refresh command for Bazaar catalog, NEU index, and Hypixel NPC items. */
public final class DataCommand {

    private static final DateTimeFormatter UTC_MINUTE_FORMAT = DateTimeFormatter
        .ofPattern("yyyy-MM-dd HH:mm 'UTC'", Locale.ROOT)
        .withZone(ZoneOffset.UTC);

    private DataCommand() {}

    public static LiteralArgumentBuilder<FabricClientCommandSource> build(
        ProductCatalog catalog,
        NeuIndexService neuIndex,
        NpcPricingService npcPricing
    ) {
        return ClientCommands
            .literal("data")
            .executes(_ -> {
                notifyStatus(catalog.status(), neuIndex.status(), npcPricing);
                return 1;
            })
            .then(ClientCommands
                .literal("status")
                .executes(_ -> {
                    notifyStatus(catalog.status(), neuIndex.status(), npcPricing);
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
        ConversionStatus conv,
        NeuIndexStatus neu,
        NpcPricingService npcPricing
    ) {
        var npcItems = npcPricing.items();
        long pricedNpc = npcItems.itemsById().values().stream().filter(item -> item.hasNpcSellPrice()).count();
        Notifier.notifyPlayer(buildStatusMessage(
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
            .append(Component.literal("Local data").withStyle(UiStyles.heading()))
            .append(Component.literal(" (hover for details)").withStyle(UiStyles.muted()));

        // 1. Bazaar catalog
        var catalogHover = Component.literal("Source: " + formatLoadSource(conv.activeLoadSource())
            + "\nNEU entries: " + formatCount(counts.neu())
            + ", derived: " + formatCount(counts.derived())
            + "\nMissing: " + formatCount(conv.missingProductCount())
            + "\nCommit: " + shortCommit(conv.neuCommit())
            + "\nRefreshing: " + (conv.refreshInFlight() ? "yes" : "no"))
            .withStyle(UiStyles.label());
        var catalogLine = Component.empty()
            .append(Component.literal("Bazaar catalog").withStyle(UiStyles.action()))
            .append(Component.literal("  " + formatCount(counts.total()) + " products").withStyle(UiStyles.primary()));
        if (conv.missingProductCount() > 0) {
            catalogLine.append(Component.literal(" · ").withStyle(UiStyles.muted()))
                .append(Component.literal(formatCount(conv.missingProductCount()) + " missing")
                    .withStyle(UiStyles.color(UiColor.Warning)));
        }
        if (conv.refreshInFlight()) {
            catalogLine.append(Component.literal(" · refreshing").withStyle(UiStyles.muted()));
        }
        message.append(Component.literal("\n"))
            .append(catalogLine.withStyle(style -> style.withHoverEvent(new ShowText(catalogHover))));

        // 2. NEU index
        var neuHover = Component.literal("Source: " + formatLoadSource(neu.activeLoadSource())
            + "\nCommit: " + shortCommit(neu.neuCommit())
            + "\nChecked: " + formatChecked(neu.lastCheckedAt(), now)
            + "\nRefreshing: " + (neu.refreshInFlight() ? "yes" : "no"))
            .withStyle(UiStyles.label());
        var neuLine = Component.empty()
            .append(Component.literal("NEU index").withStyle(UiStyles.action()))
            .append(Component.literal("  " + formatCount(neu.craftingRecipeCount()) + " crafts")
                .withStyle(UiStyles.primary()))
            .append(Component.literal(" · ").withStyle(UiStyles.muted()))
            .append(Component.literal(formatCount(neu.forgeRecipeCount()) + " Forge").withStyle(UiStyles.primary()))
            .append(Component.literal(" · ").withStyle(UiStyles.muted()))
            .append(Component.literal(formatCount(neu.npcShopOfferCount()) + " NPC offers")
                .withStyle(UiStyles.primary()));
        if (neu.refreshInFlight()) {
            neuLine.append(Component.literal(" · refreshing").withStyle(UiStyles.muted()));
        }
        message.append(Component.literal("\n"))
            .append(neuLine.withStyle(style -> style.withHoverEvent(new ShowText(neuHover))));

        // 3. Hypixel NPC items
        var npcHover = Component.literal("Total items: " + formatCount(npcTotal)
            + "\nWith NPC sell price: " + formatCount(npcPriced)
            + "\nStale: " + (npcStale ? "yes" : "no")
            + "\nRefreshing: " + (npcRefreshing ? "yes" : "no"))
            .withStyle(UiStyles.label());
        var npcLine = Component.empty()
            .append(Component.literal("Hypixel NPC items").withStyle(UiStyles.action()))
            .append(Component.literal("  " + formatCount(npcTotal) + " items").withStyle(UiStyles.primary()))
            .append(Component.literal(" · ").withStyle(UiStyles.muted()))
            .append(Component.literal(formatCount(npcPriced) + " sell prices").withStyle(UiStyles.primary()));
        if (npcStale) {
            npcLine.append(Component.literal(" · ").withStyle(UiStyles.muted()))
                .append(Component.literal("stale").withStyle(UiStyles.color(UiColor.Warning)));
        }
        if (npcRefreshing) {
            npcLine.append(Component.literal(" · refreshing").withStyle(UiStyles.muted()));
        }
        message.append(Component.literal("\n"))
            .append(npcLine.withStyle(style -> style.withHoverEvent(new ShowText(npcHover))));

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
