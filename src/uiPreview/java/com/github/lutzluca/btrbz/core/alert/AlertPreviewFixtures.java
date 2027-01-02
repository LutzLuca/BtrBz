package com.github.lutzluca.btrbz.core.alert;

import com.github.lutzluca.btrbz.core.runtime.Activation;
import com.github.lutzluca.btrbz.core.runtime.FeatureRuntime;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.BazaarData.BazaarProduct;
import com.github.lutzluca.btrbz.data.BazaarData.OrderSummary;
import com.github.lutzluca.btrbz.data.IndexedProduct;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

/** In-memory alert state for UI previews and Storybook. */
public final class AlertPreviewFixtures {
    private static final IndexedProduct DIAMOND = new IndexedProduct("ENCHANTED_DIAMOND", "§aEnchanted Diamond");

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
        data.publishSnapshot(BazaarData.MarketSnapshot.fromProducts(Map.of(
            "ENCHANTED_DIAMOND",
            BazaarProduct.of(
                List.of(new OrderSummary(1230, 1800, 2)),
                List.of(new OrderSummary(1240, 2000, 2))))));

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

        return new AlertScreen(parent, data, manager, runtime, (_, _) -> false);
    }

    public static IndexedProduct sampleProduct() {
        return DIAMOND;
    }
}
