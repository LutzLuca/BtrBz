package com.github.lutzluca.btrbz.core.alert;

import com.github.lutzluca.btrbz.BtrBz;
import com.github.lutzluca.btrbz.core.orderbook.OrderBookScreenController;
import com.github.lutzluca.btrbz.core.runtime.Activation;
import com.github.lutzluca.btrbz.core.runtime.FeatureRuntime;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.IndexedProduct;
import com.github.lutzluca.btrbz.screen.BazaarProductContext;
import com.google.gson.Gson;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import net.hypixel.api.reply.skyblock.SkyBlockBazaarReply;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

/** In-memory alert state for UI previews and Storybook. */
public final class AlertPreviewFixtures {
    private static final IndexedProduct DIAMOND = new IndexedProduct("ENCHANTED_DIAMOND", "§aEnchanted Diamond");
    private static @Nullable OrderBookScreenController previewOrderBook;

    private AlertPreviewFixtures() {}

    public static AlertScreen create(@Nullable Screen parent, boolean populate) {
        var data = new BazaarData() {
            @Override
            public Optional<ItemStack> productStack(IndexedProduct product) {
                return product.productId().equals(DIAMOND.productId())
                    ? Optional.of(new ItemStack(Items.DIAMOND)) : Optional.empty();
            }

            @Override
            public List<IndexedProduct> searchProducts(String query, int limit) {
                if (limit <= 0) {
                    return List.of();
                }
                String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
                if (needle.isEmpty() || "enchanted diamond".contains(needle) || "enchanted_diamond".contains(needle)) {
                    return List.of(DIAMOND);
                }
                return List.of();
            }
        };
        var reply = new Gson().fromJson("""
            {"products":{"ENCHANTED_DIAMOND":{
              "buy_summary":[{"pricePerUnit":1240,"amount":2000,"orders":2}],
              "sell_summary":[{"pricePerUnit":1230,"amount":1800,"orders":2}]}}}
            """, SkyBlockBazaarReply.class);
        data.publishSnapshot(BazaarData.MarketSnapshot.fromProducts(reply.getProducts()));

        var config = new AlertConfig();
        var manager = new AlertManager(data, () -> config, () -> {}, _ -> {});
        var runtime = new FeatureRuntime(
            new Activation(() -> true, () -> true, _ -> {}),
            data, () -> {}, () -> {}, () -> {}, () -> {});
        runtime.activate();

        if (populate) {
            manager.saveAlert(null, new AlertDefinition(0, DIAMOND,
                new AlertCondition.Price(new AlertType(AlertType.PriceSource.Buy, AlertType.Direction.Below), 1100)),
                AlertLifecycle.Once);
            var alert = new Alert(new UUID(0, 1), new AlertDefinition(0, DIAMOND,
                new AlertCondition.Liquidity(AlertCondition.LiquiditySide.SellOffers, 1200, 1300)),
                AlertLifecycle.Repeat);
            long now = System.currentTimeMillis();
            config.reachedAlerts.add(new ReachedAlert(alert, now - 3 * 60_000,
                new AlertCondition.Observation.Liquidity(1500)));
            config.reachedAlerts.add(new ReachedAlert(alert, now - 60 * 60_000,
                new AlertCondition.Observation.Liquidity(1500)).dismissed(now - 30 * 60_000));
        }

        if (previewOrderBook == null) {
            previewOrderBook = new OrderBookScreenController(
                new BazaarProductContext(data), BtrBz.widgetRuntime());
        }
        return new AlertScreen(parent, data, manager, runtime, previewOrderBook);
    }

    public static IndexedProduct sampleProduct() {
        return DIAMOND;
    }
}
