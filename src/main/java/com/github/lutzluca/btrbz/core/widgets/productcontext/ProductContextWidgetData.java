package com.github.lutzluca.btrbz.core.widgets.productcontext;

import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.ProductIdentity;
import com.github.lutzluca.btrbz.cache.CacheDependencies;
import com.github.lutzluca.btrbz.core.widgets.cache.WidgetDataSource;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetProductContext;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import com.github.lutzluca.btrbz.utils.GameUtils;
import com.github.lutzluca.btrbz.screen.ScreenTracker;
import com.github.lutzluca.btrbz.utils.Utils;
import java.util.Optional;
import java.util.OptionalInt;
import com.github.lutzluca.btrbz.core.ui.PreviewProduct;

import net.minecraft.world.item.ItemStack;

public final class ProductContextWidgetData implements WidgetDataSource<ProductContextWidgetData.Snapshot> {
    private static final String INVENTORY_PREFIX = "Inventory: ";
    private static final int PRODUCT_SLOT = 13;
    private static final int SELL_INSTANTLY_SLOT = 11;
    private final BazaarData market;
    private final CacheDependencies dependencies;

    public ProductContextWidgetData(BazaarData market) {
        this.market = market;
        var screens = ScreenTracker.get();
        this.dependencies = CacheDependencies.of(
            screens.inventoryChanges(), market.marketChanges(), market.indexChanges());
    }

    @Override
    public CacheDependencies cacheDependencies() {
        return this.dependencies;
    }

    @Override
    public boolean sessionSensitive() {
        return false;
    }

    @Override
    public Snapshot snapshot(WidgetSession session) {
        var info = ScreenTracker.get().getCurrInfo();
        var productStack = info.getItemStack(PRODUCT_SLOT);
        if (productStack.isEmpty()) {
            return new Snapshot(Optional.empty(), emptyPrices(), Optional.empty(), OptionalInt.empty());
        }

        var stack = productStack.orElseThrow();
        var identity = this.market.resolveProduct(stack);
        var product = new WidgetProductContext(identity, stack.getHoverName(), Optional.of(stack));
        var count = info.getItemStack(SELL_INSTANTLY_SLOT).map(this::listedCount).orElseGet(OptionalInt::empty);
        var prices = this.market.getMarketPrices(identity);

        return new Snapshot(Optional.of(product), new BazaarData.MarketPrices(
            usablePrice(prices.highestBuyOrderPrice()), usablePrice(prices.lowestSellOfferPrice())),
            this.market.productActivity(identity), count);
    }

    public static Snapshot preview() {
        return new Snapshot(
            Optional
                .of(new WidgetProductContext(ProductIdentity.fromName(PreviewProduct.EnchantedDiamond.getDisplayName()),
                    PreviewProduct.EnchantedDiamond.nativeName(),
                    Optional.of(PreviewProduct.EnchantedDiamond.stack()))),
            new BazaarData.MarketPrices(Optional.of(1_250.4), Optional.of(1_262.8)),
            Optional.of(new BazaarData.ProductActivity(
                new BazaarData.SideActivity(1_234, 1_842_560, 82_656_000),
                new BazaarData.SideActivity(876, 964_320, 62_193_600))),
            OptionalInt.of(640));
    }

    private OptionalInt listedCount(ItemStack stack) {
        return GameUtils.getLore(stack).stream()
            .filter(line -> line.startsWith(INVENTORY_PREFIX))
            .findFirst()
            .map(ProductContextWidgetData::parseInventoryCount)
            .orElseGet(OptionalInt::empty);
    }

    static OptionalInt parseInventoryCount(String line) {
        String suffix = line.endsWith(" items") ? " items" : " item";
        if (!line.startsWith(INVENTORY_PREFIX) || !line.endsWith(suffix)
            || line.length() < INVENTORY_PREFIX.length() + suffix.length()) {
            return OptionalInt.empty();
        }
        String number = line.substring(INVENTORY_PREFIX.length(), line.length() - suffix.length());
        try {
            int count = Integer.parseInt(number.replace(",", ""));
            if (count >= 0
                && (number.equals(Integer.toString(count))
                    || number.equals(Utils.formatDecimal(count, 0, true)))) {
                return OptionalInt.of(count);
            }
            return OptionalInt.empty();
        } catch (NumberFormatException _) {
            return OptionalInt.empty();
        }
    }

    private static Optional<Double> usablePrice(Optional<Double> price) {
        return price.filter(value -> Double.isFinite(value) && value > 0);
    }

    private static BazaarData.MarketPrices emptyPrices() {
        return new BazaarData.MarketPrices(Optional.empty(), Optional.empty());
    }

    public record Snapshot(
        Optional<WidgetProductContext> product,
        BazaarData.MarketPrices prices,
        Optional<BazaarData.ProductActivity> activity,
        OptionalInt quantity
    ) {
        public Optional<Double> perItem() {
            return Utils.zipOptionals(this.prices.lowestSellOfferPrice(), this.prices.highestBuyOrderPrice())
                .map(pair -> pair.getLeft() - pair.getRight());
        }

        public Optional<Double> total() {
            return this.quantity.isPresent()
                ? this.perItem().map(spread -> spread * this.quantity.getAsInt()) : Optional.empty();
        }
    }
}
