package com.github.lutzluca.btrbz.core.iteminfo;

import com.github.lutzluca.btrbz.core.orderbook.OrderBookHintConfig;
import com.github.lutzluca.btrbz.core.runtime.ProfileMode;
import com.github.lutzluca.btrbz.core.trackedorders.TrackedOrderManager.TrackedOrderSnapshot;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.IndexedProduct;
import com.github.lutzluca.btrbz.data.LiveProductSnapshot;
import com.github.lutzluca.btrbz.data.OrderModels.OrderStatus;
import com.github.lutzluca.btrbz.data.OrderModels.OrderType;
import com.github.lutzluca.btrbz.data.OrderModels.TrackedOrderId;
import com.github.lutzluca.btrbz.data.ProductIdentity;
import com.github.lutzluca.btrbz.data.coflnet.HistoryPoint;
import com.github.lutzluca.btrbz.data.coflnet.HistoryQuery;
import com.github.lutzluca.btrbz.data.coflnet.HistoryResponse;
import com.github.lutzluca.btrbz.data.coflnet.HistorySource;
import com.github.lutzluca.btrbz.data.npc.NpcItemCatalog;
import com.github.lutzluca.btrbz.data.npc.NpcItemMetadata;
import com.google.gson.Gson;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.hypixel.api.reply.skyblock.SkyBlockBazaarReply;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

/** In-memory Item Info fixtures for Storybook and visual captures. */
public final class ItemInfoPreviewFixtures {
    private static final IndexedProduct DIAMOND_BLOCK = new IndexedProduct(
        "ENCHANTED_DIAMOND_BLOCK", "§9Enchanted Diamond Block");
    private static final ProductIdentity PRODUCT = ProductIdentity.fromIndex(DIAMOND_BLOCK);
    private static final NpcItemCatalog PREVIEW_NPC_CATALOG = new NpcItemCatalog(0L, Instant.EPOCH, Map.of(
        "ENCHANTED_DIAMOND_BLOCK",
        new NpcItemMetadata(
            "ENCHANTED_DIAMOND_BLOCK",
            "Enchanted Diamond Block",
            204_800.0,
            "ORE",
            "RARE",
            null,
            null,
            Set.of())));

    private ItemInfoPreviewFixtures() {}

    public static ItemInfoScreen orderBook(@Nullable Screen parent) {
        return create(parent, ItemInfoScreen.Tab.OrderBook, false, false, false);
    }

    public static ItemInfoScreen orderBookWithQuote(@Nullable Screen parent) {
        return create(parent, ItemInfoScreen.Tab.OrderBook, false, false, true);
    }

    public static ItemInfoScreen history(@Nullable Screen parent) {
        return create(parent, ItemInfoScreen.Tab.History, false, false, false);
    }

    public static ItemInfoScreen historyWithVolume(@Nullable Screen parent) {
        return create(parent, ItemInfoScreen.Tab.History, true, false, false);
    }

    public static ItemInfoScreen historyWithGaps(@Nullable Screen parent) {
        return create(parent, ItemInfoScreen.Tab.History, false, true, false);
    }

    private static ItemInfoScreen create(
        @Nullable Screen parent,
        ItemInfoScreen.Tab tab,
        boolean showVolume,
        boolean includeGaps,
        boolean showDepthQuote
    ) {
        var market = new BazaarData() {
            @Override
            public Optional<ItemStack> productStack(ProductIdentity identity) {
                return Optional.of(new ItemStack(Items.DIAMOND_BLOCK));
            }

            @Override
            public Optional<ItemStack> productStack(IndexedProduct product) {
                return Optional.of(new ItemStack(Items.DIAMOND_BLOCK));
            }

            @Override
            public Optional<IndexedProduct> resolveIndexedProduct(ProductIdentity identity) {
                return Optional.of(DIAMOND_BLOCK);
            }

            @Override
            public List<IndexedProduct> searchIndexedProducts(String query, int limit) {
                return List.of(DIAMOND_BLOCK);
            }
        };

        var now = Instant.now();
        var reply = new Gson().fromJson("""
            {"products":{"ENCHANTED_DIAMOND_BLOCK":{
                "quick_status":{
                    "sellVolume":185000,"sellOrders":142,"sellMovingWeek":1340000,
                    "buyVolume":12400,"buyOrders":58,"buyMovingWeek":715000
                },
                "sell_summary":[
                    {"pricePerUnit":202203.5,"amount":238,"orders":1},
                    {"pricePerUnit":202203.4,"amount":5246,"orders":3},
                    {"pricePerUnit":202203.2,"amount":826,"orders":3},
                    {"pricePerUnit":202202.9,"amount":1833,"orders":1},
                    {"pricePerUnit":202202.5,"amount":430,"orders":2},
                    {"pricePerUnit":202202.4,"amount":86,"orders":1},
                    {"pricePerUnit":202202.1,"amount":114,"orders":1},
                    {"pricePerUnit":202202.0,"amount":1886,"orders":2},
                    {"pricePerUnit":202201.9,"amount":256,"orders":1},
                    {"pricePerUnit":202201.7,"amount":746,"orders":1}
                ],
                "buy_summary":[
                    {"pricePerUnit":205598.1,"amount":514,"orders":1},
                    {"pricePerUnit":205598.3,"amount":412,"orders":1},
                    {"pricePerUnit":205598.4,"amount":98,"orders":1},
                    {"pricePerUnit":205598.5,"amount":18,"orders":1},
                    {"pricePerUnit":205598.7,"amount":224,"orders":2},
                    {"pricePerUnit":205598.9,"amount":698,"orders":2},
                    {"pricePerUnit":205599.0,"amount":305,"orders":1},
                    {"pricePerUnit":205599.4,"amount":15,"orders":1},
                    {"pricePerUnit":205599.6,"amount":47,"orders":1},
                    {"pricePerUnit":205599.8,"amount":150,"orders":1}
                ]
            }}}
            """, SkyBlockBazaarReply.class);
        market.publishSnapshot(BazaarData.MarketSnapshot.fromProducts(reply.getProducts(), now.minusSeconds(6)));
        Optional<LiveProductSnapshot> live = market.liveProduct(PRODUCT);

        var start = now.minus(Duration.ofDays(7));
        var query = new HistoryQuery(start, now, HistorySource.Week);
        var points = samplePoints(start, now, includeGaps);
        var response = new HistoryResponse(points, now.minusSeconds(35),
            points.getFirst().timestamp(), points.getLast().timestamp(), HistorySource.Week);

        var session = ItemInfoSession.preview(market, PRODUCT, live, HistoryRange.Week, query, response, false, null);
        var config = new ItemInfoConfig();
        config.showVolume = showVolume;
        config.showDepthQuote = showDepthQuote;
        var hints = new OrderBookHintConfig();

        List<TrackedOrderSnapshot> orders = List.of(
            new TrackedOrderSnapshot(
                new TrackedOrderId(new UUID(0L, 1L)),
                PRODUCT,
                DIAMOND_BLOCK.strippedName(),
                DIAMOND_BLOCK.formattedName(),
                OrderType.Buy,
                128,
                202_203.4,
                new OrderStatus.Matched(),
                10,
                64,
                0L));

        return new ItemInfoScreen(
            parent, market, () -> PREVIEW_NPC_CATALOG, () -> 0L, () -> ProfileMode.Normal, () -> 0L,
            session, config, () -> {}, () -> orders, hints, () -> 1.125, "", tab, (_, _) -> {});
    }

    private static List<HistoryPoint> samplePoints(Instant start, Instant end, boolean includeGaps) {
        var points = new ArrayList<HistoryPoint>();
        int count = 84;
        long span = Duration.between(start, end).toMillis();
        for (int index = 0; index <= count; index++) {
            if (includeGaps && index >= 36 && index <= 48) {
                continue;
            }
            Instant time = start.plusMillis(span * index / count);
            double wave = Math.sin(index * 0.24) * 520.0 + Math.cos(index * 0.11) * 340.0;
            double spike = index >= 50 && index <= 62 ? 1_650.0 * Math.sin((index - 49) * 0.25) : 0.0;
            double buyOrder = 202_800.0 + wave * 0.65 + spike * 0.25;
            double sellOffer = 205_100.0 + wave + spike;
            long buyMoving = 1_260_000L + (long) (Math.sin(index * 0.15) * 95_000L + index * 1_100L);
            long sellMoving = 705_000L + (long) (Math.cos(index * 0.19) * 55_000L - index * 450L);
            long buyOpen = 180_000L + (long) (Math.sin(index * 0.21) * 28_000L);
            long sellOpen = 14_000L + (long) (Math.cos(index * 0.30) * 3_500L);
            points.add(new HistoryPoint(
                time, buyOrder, sellOffer,
                buyOrder - 120.0, buyOrder + 140.0,
                sellOffer - 180.0, sellOffer + 210.0,
                buyOpen, sellOpen,
                buyMoving, sellMoving));
        }
        return List.copyOf(points);
    }
}
