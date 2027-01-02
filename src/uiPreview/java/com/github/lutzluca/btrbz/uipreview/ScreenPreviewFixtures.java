package com.github.lutzluca.btrbz.uipreview;

import com.github.lutzluca.btrbz.core.config.Config;
import com.github.lutzluca.btrbz.core.config.ProfileConfig;
import com.github.lutzluca.btrbz.core.config.ProfileManagementScreen;
import com.github.lutzluca.btrbz.core.runtime.ProfileTracker;
import com.github.lutzluca.btrbz.core.widgets.presets.PresetSetsScreen;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.IndexedProduct;
import com.github.lutzluca.btrbz.data.ProductIdentity;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

/** In-memory Storybook fixtures for PresetSetsScreen and ProfileManagementScreen. */
final class ScreenPreviewFixtures {
    private static final IndexedProduct DIAMOND_BLOCK = new IndexedProduct(
        "ENCHANTED_DIAMOND_BLOCK", "§9Enchanted Diamond Block");
    private static final IndexedProduct TOPAZ = new IndexedProduct(
        "FINE_TOPAZ_GEM", "§5Fine Topaz Gemstone");
    private static final IndexedProduct BLAZE = new IndexedProduct(
        "ENCHANTED_BLAZE_ROD", "§5Enchanted Blaze Rod");

    private ScreenPreviewFixtures() {}

    static PresetSetsScreen presetSets(@Nullable Screen parent) {
        var config = new Config();
        var profileConfig = new ProfileConfig(() -> config, () -> {});
        var mainId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        profileConfig.updateScope(new ProfileConfig.Scope.Verified(mainId), "Peach");
        profileConfig.mutateOrderPresetsFor(profileConfig.scope(), data -> {
            data.volumes().clear();
            data.volumes().addAll(List.of(16, 64, 160));
            var gems = data.createSet("Gemstones", List.of(1, 5, 16, 64));
            gems.ifPresent(id -> data.assign(TOPAZ.productId(), id));
            var bulk = data.createSet("Bulk Flips", List.of(160, 640, 1024));
            bulk.ifPresent(id -> {
                data.assign(DIAMOND_BLOCK.productId(), id);
                data.assign(BLAZE.productId(), id);
            });
            return true;
        });

        var market = new BazaarData() {
            @Override
            public List<IndexedProduct> allProducts() {
                return List.of(DIAMOND_BLOCK, TOPAZ, BLAZE);
            }

            @Override
            public Optional<IndexedProduct> resolveIndexedProduct(ProductIdentity identity) {
                for (var item : this.allProducts()) {
                    if (item.productId().equals(identity.bazaarProductId().orElse(""))) {
                        return Optional.of(item);
                    }
                }
                return Optional.empty();
            }

            @Override
            public List<IndexedProduct> searchIndexedProducts(String query, int limit) {
                String lower = query.toLowerCase(Locale.ROOT);
                return this.allProducts().stream()
                    .filter(item -> item.strippedName().toLowerCase(Locale.ROOT).contains(lower))
                    .limit(limit)
                    .toList();
            }

            @Override
            public Optional<ItemStack> productStack(IndexedProduct product) {
                return Optional.of(switch (product.productId()) {
                    case "ENCHANTED_DIAMOND_BLOCK" -> new ItemStack(Items.DIAMOND_BLOCK);
                    case "FINE_TOPAZ_GEM" -> new ItemStack(Items.AMETHYST_SHARD);
                    default -> new ItemStack(Items.BLAZE_ROD);
                });
            }
        };

        return new PresetSetsScreen(() -> parent, market, profileConfig, () -> {});
    }

    static ProfileManagementScreen profileManagement(@Nullable Screen parent) {
        var config = new Config();
        var profileConfig = new ProfileConfig(() -> config, () -> {});
        var mainId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        var altId = UUID.fromString("22222222-2222-2222-2222-222222222222");
        var thirdId = UUID.fromString("33333333-3333-3333-3333-333333333333");

        profileConfig.updateScope(new ProfileConfig.Scope.Verified(altId), "Coconut");
        profileConfig.setDailyLimitFor(profileConfig.scope(), 10_000_000_000L);

        profileConfig.updateScope(new ProfileConfig.Scope.Verified(thirdId), "Lemon");
        profileConfig.setTaxFor(profileConfig.scope(), 1.25);

        profileConfig.updateScope(new ProfileConfig.Scope.Verified(mainId), "Peach");
        profileConfig.setDailyLimitFor(profileConfig.scope(), 12_000_000_000L);
        profileConfig.setTaxFor(profileConfig.scope(), 1.125);

        var tracker = new ProfileTracker(() -> true, (_, _) -> {}, () -> false, () -> {}, _ -> {});
        return new ProfileManagementScreen(parent, profileConfig, tracker, _ -> {});
    }
}
