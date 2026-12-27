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
import java.time.Instant;
import java.util.ArrayList;
import java.util.Optional;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.network.chat.Component;

/** Unified status and refresh command for Bazaar catalog, NEU index, and Hypixel NPC items. */
public final class DataCommand {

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
        if (catalog.refreshConversionIndex(true, force)) {
            started.add("Bazaar catalog");
        }
        if (neuIndex.refreshNow(true)) {
            started.add("NEU index");
        }
        if (npcPricing.refreshItemsNow()) {
            started.add("NPC items");
        }

        String message = started.isEmpty()
            ? "Data refresh is already running"
            : (force ? "Started forced refresh for " : "Started refresh for ") + String.join(", ", started);
        Notifier.notifyPlayer(Notifier.prefix().append(Component.literal(message).withStyle(UiStyles.label())));
        return 1;
    }

    private static void notifyStatus(
        ConversionStatus conv,
        NeuIndexStatus neu,
        NpcPricingService npcPricing
    ) {
        var counts = conv.sourceCounts();
        var npcItems = npcPricing.items();
        long pricedNpc = npcItems.itemsById().values().stream().filter(item -> item.hasNpcSellPrice()).count();

        var message = Notifier
            .prefix()
            .append(Component.literal("BtrBz local data").withStyle(UiStyles.action()))
            .append(Component.literal("\nBazaar catalog: " + counts.total() + " products ("
                + conv.activeLoadSource() + ", neu=" + counts.neu() + ", derived=" + counts.derived() + ")")
                .withStyle(UiStyles.label()))
            .append(Component.literal("\n  Missing: " + conv.missingProductCount()
                + ", commit=" + shortCommit(conv.neuCommit())
                + ", running=" + conv.refreshInFlight())
                .withStyle(conv.missingProductCount() == 0
                    ? UiStyles.label() : UiStyles.color(UiColor.Warning)))
            .append(Component.literal("\nNEU index: " + neu.craftingRecipeCount() + " crafts, "
                + neu.forgeRecipeCount() + " Forge, " + neu.npcShopOfferCount() + " NPC shops ("
                + neu.activeLoadSource() + ")")
                .withStyle(UiStyles.label()))
            .append(Component.literal("\n  Commit: " + shortCommit(neu.neuCommit())
                + ", checked=" + formatInstant(neu.lastCheckedAt())
                + ", running=" + neu.refreshInFlight())
                .withStyle(UiStyles.label()))
            .append(Component.literal("\nHypixel NPC items: " + npcItems.size() + " items ("
                + pricedNpc + " with sell price, stale=" + npcPricing.isItemsStale()
                + ", running=" + npcPricing.isRefreshInFlight() + ")")
                .withStyle(UiStyles.label()));

        conv.lastFailure().ifPresent(failure -> message.append(Component
            .literal("\nBazaar failure: " + failure.shortMessage())
            .withStyle(UiStyles.color(UiColor.Error))));
        neu.lastFailure().ifPresent(failure -> message.append(Component
            .literal("\nNEU failure: " + failure)
            .withStyle(UiStyles.color(UiColor.Error))));
        neu.lastPersistFailure().ifPresent(failure -> message.append(Component
            .literal("\nNEU cache persist failure: " + failure)
            .withStyle(UiStyles.color(UiColor.Warning))));
        npcPricing.lastFailure().ifPresent(failure -> message.append(Component
            .literal("\nNPC items failure: " + failure)
            .withStyle(UiStyles.color(UiColor.Error))));

        Notifier.notifyPlayer(message);
    }

    private static String shortCommit(Optional<String> commit) {
        return commit.map(sha -> sha.length() > 8 ? sha.substring(0, 8) : sha).orElse("<none>");
    }

    private static String formatInstant(Optional<Instant> instant) {
        return instant.map(Instant::toString).orElse("<never>");
    }
}
