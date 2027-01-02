package com.github.lutzluca.btrbz.data;

import com.github.lutzluca.btrbz.data.OrderModels.OrderType;
import com.github.lutzluca.btrbz.cache.CacheToken;
import com.github.lutzluca.btrbz.data.conversions.ConversionIndexService;
import com.github.lutzluca.btrbz.data.conversions.ConversionStatus;
import com.github.lutzluca.btrbz.utils.GameUtils;
import com.github.lutzluca.btrbz.utils.Utils;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.ToString;
import lombok.extern.slf4j.Slf4j;
import lombok.experimental.Accessors;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

@Slf4j
public class BazaarData implements AutoCloseable {

    private final List<Consumer<MarketSnapshot>> listeners = new ArrayList<>();
    private final ConversionIndexService conversionIndexService;
    private MarketSnapshot marketSnapshot = new MarketSnapshot(Map.of());

    @Getter
    @Accessors(fluent = true)
    private final CacheToken marketChanges = CacheToken.named("bazaar.market");

    public BazaarData() {
        this(new ConversionIndexService());
    }

    public BazaarData(ConversionIndexService conversionIndexService) {
        this.conversionIndexService = conversionIndexService;
    }

    public ProductCatalog catalog() {
        return this.conversionIndexService;
    }

    private static Optional<Double> firstSummaryPrice(List<OrderSummary> summaries) {
        if (summaries == null || summaries.isEmpty()) {
            return Optional.empty();
        }

        return Optional.ofNullable(summaries.getFirst()).map(OrderSummary::pricePerUnit);
    }

    public void loadConversions() {
        log.info("Loading bazaar conversion index");
        this.conversionIndexService.loadConversionIndex();
    }

    public void drainPendingConversionWork() {
        this.conversionIndexService.drainPendingClientWork();
    }

    @Override
    public void close() {
        this.conversionIndexService.close();
    }

    public boolean refreshConversions(boolean manual) {
        return this.refreshConversions(manual, false);
    }

    public boolean refreshConversions(boolean manual, boolean force) {
        return this.conversionIndexService.refreshConversionIndex(manual, force);
    }

    public ConversionStatus getConversionStatus() {
        return this.conversionIndexService.status();
    }

    public Optional<IndexedProduct> resolveProductId(String productId) {
        return this.conversionIndexService.productById(productId);
    }

    public Optional<IndexedProduct> resolveIndexedProduct(ProductIdentity identity) {
        return identity.bazaarProductId().flatMap(this::resolveProductId);
    }

    public List<IndexedProduct> allProducts() {
        return this.conversionIndexService.allProducts();
    }

    /** Returns ranked index matches which currently expose at least one usable market quote. */
    public List<IndexedProduct> searchProducts(String query, int limit) {
        if (limit <= 0 || !this.hasMarketData()) {
            return List.of();
        }

        return this.conversionIndexService.searchProducts(query)
            .stream()
            .filter(product -> hasUsableQuote(this.getMarketPrices(ProductIdentity.fromIndex(product))))
            .limit(limit)
            .toList();
    }

    /** Returns ranked index matches regardless of whether live quotes are currently available. */
    public List<IndexedProduct> searchIndexedProducts(String query, int limit) {
        if (limit <= 0) {
            return List.of();
        }

        return this.conversionIndexService.searchProducts(query)
            .stream()
            .limit(limit)
            .toList();
    }

    public Optional<ItemStack> productStack(ProductIdentity identity) {
        return identity.bazaarProductId().flatMap(this.conversionIndexService::productStack);
    }

    public Optional<ItemStack> productStack(IndexedProduct product) {
        return this.conversionIndexService.productStack(product.productId());
    }

    public void prewarmStackFixer() {
        this.conversionIndexService.prewarmStackFixer();
    }

    public void prewarmProductStacks(Iterable<String> productIds) {
        this.conversionIndexService.prewarmProductStacks(productIds);
    }

    public void clearProductStackCache() {
        this.conversionIndexService.clearProductStackCache();
    }

    public IndexedProduct refreshIndexedProduct(IndexedProduct product) {
        // Keep stale display metadata if the active conversion index no longer contains this id.
        return this.resolveProductId(product.productId()).orElse(product);
    }

    public ProductIdentity resolveProduct(ItemStack stack) {
        return this.conversionIndexService.resolveProduct(stack);
    }

    public ProductIdentity resolveProduct(ItemStack stack, String displayNameEvidence) {
        return this.conversionIndexService.resolveProduct(stack, displayNameEvidence);
    }

    /** Only for a direct Bazaar listing or a successfully parsed order. */
    public ProductIdentity resolveMenuProduct(ItemStack stack) {
        return this.withMenuNameFallback(stack, this.resolveProduct(stack));
    }

    ProductIdentity resolveMenuProduct(
        ItemStack stack,
        String displayNameEvidence,
        @Nullable String formattedNameEvidence
    ) {
        var product = this.conversionIndexService.resolveProduct(stack, displayNameEvidence, formattedNameEvidence);
        return this.withMenuNameFallback(stack, product);
    }

    private ProductIdentity withMenuNameFallback(ItemStack stack, ProductIdentity product) {
        // Keep menu-only evidence out of the ordinary stack cache and respect explicit family IDs.
        if (product.bazaarProductId().isPresent() || GameUtils.customDataId(stack).isPresent()) {
            return product;
        }
        var index = this.conversionIndexService.currentIndex();
        var exact = index.uniqueProductByName(product.strippedName());
        if (exact.isPresent()) {
            return ProductIdentity.fromIndex(exact.get());
        }
        if (!hasSingleProductMenuLore(stack)) {
            return product;
        }
        return trailingArabicToRoman(product.strippedName())
            .flatMap(index::uniqueProductByName)
            .map(ProductIdentity::fromIndex)
            .orElse(product);
    }

    private static boolean hasSingleProductMenuLore(ItemStack stack) {
        boolean singleProduct = false;
        for (var line : GameUtils.getLoreComponents(stack)) {
            var cleaned = Utils.cleanDisplayName(line.getString());
            if ("Click to view products!".equals(cleaned)) {
                return false;
            }
            if ("Click to view product!".equals(cleaned)) {
                singleProduct = true;
            }
        }
        return singleProduct;
    }

    public static Optional<String> trailingArabicToRoman(String displayName) {
        var cleaned = Utils.cleanDisplayName(displayName);
        int space = cleaned.lastIndexOf(' ');
        if (space <= 0 || space == cleaned.length() - 1) {
            return Optional.empty();
        }

        String roman = switch (cleaned.substring(space + 1)) {
            case "1" -> "I";
            case "2" -> "II";
            case "3" -> "III";
            case "4" -> "IV";
            case "5" -> "V";
            case "6" -> "VI";
            case "7" -> "VII";
            case "8" -> "VIII";
            case "9" -> "IX";
            case "10" -> "X";
            default -> null;
        };
        return roman == null ? Optional.empty() : Optional.of(cleaned.substring(0, space + 1) + roman);
    }

    public ProductIdentity resolveProduct(@Nullable String rawProductId, String displayName) {
        return this.conversionIndexService.resolveProduct(rawProductId, displayName);
    }

    public ProductIdentity resolveProductName(String displayName) {
        return this.conversionIndexService.resolveProductName(displayName);
    }

    public void addIndexChangeListener(Runnable listener) {
        this.conversionIndexService.addIndexChangeListener(listener);
    }

    public void removeIndexChangeListener(Runnable listener) {
        this.conversionIndexService.removeIndexChangeListener(listener);
    }

    public void addConversionEventListener(Consumer<ConversionEvent> listener) {
        this.conversionIndexService.addConversionEventListener(listener);
    }

    public CacheToken indexChanges() {
        return this.conversionIndexService.changes();
    }

    /** Install a snapshot and notify consumers after invalidating derived market data. */
    public void publishSnapshot(MarketSnapshot snapshot) {
        this.marketSnapshot = snapshot;
        this.marketChanges.invalidate("market snapshot published");
        this.notifyListeners();
    }

    private void notifyListeners() {
        var snapshot = this.currentSnapshot();

        for (var listener : this.listeners) {
            try {
                listener.accept(snapshot);
            } catch (RuntimeException err) {
                log.error(
                    "Bazaar update listener '{}' failed while processing {} products",
                    listener.getClass().getName(),
                    snapshot.size(),
                    err);
            }
        }
    }

    /** Make quotes unavailable without representing a successful producer publication. */
    public void clearMarketData() {
        log.debug("Clearing Bazaar market snapshot with {} products", this.marketSnapshot.size());
        this.marketSnapshot = new MarketSnapshot(Map.of());
        this.marketChanges.invalidate("market unavailable");
        this.notifyListeners();
    }

    public boolean hasMarketData() {
        return this.currentSnapshot().available();
    }

    public void addListener(Consumer<MarketSnapshot> listener) {
        this.listeners.add(listener);
    }

    public void removeListener(Consumer<MarketSnapshot> listener) {
        this.listeners.remove(listener);
    }

    public MarketSnapshot currentSnapshot() {
        return this.marketSnapshot;
    }

    public Optional<Double> lowestSellOfferPrice(ProductIdentity product) {
        return this.currentSnapshot().lowestSellOfferPrice(product);
    }

    public Optional<Double> highestBuyOrderPrice(ProductIdentity product) {
        return this.currentSnapshot().highestBuyOrderPrice(product);
    }

    public boolean contains(ProductIdentity product) {
        return this.currentSnapshot().contains(product);
    }

    public MarketPrices getMarketPrices(ProductIdentity product) {
        return this.currentSnapshot().getMarketPrices(product);
    }

    private static boolean hasUsableQuote(MarketPrices prices) {
        return prices.highestBuyOrderPrice().filter(BazaarData::isUsableQuote).isPresent()
            || prices.lowestSellOfferPrice().filter(BazaarData::isUsableQuote).isPresent();
    }

    private static boolean isUsableQuote(double price) {
        return Double.isFinite(price) && price > 0;
    }

    public OrderLists getOrderLists(ProductIdentity product) {
        return this.currentSnapshot().getOrderLists(product);
    }

    public Optional<ProductActivity> productActivity(ProductIdentity product) {
        return this.currentSnapshot().productActivity(product);
    }

    public Optional<LiveProductSnapshot> liveProduct(ProductIdentity product) {
        return this.currentSnapshot().liveProduct(product);
    }

    public Optional<OrderQueueInfo> calculateQueuePosition(
        ProductIdentity product,
        OrderType orderType,
        double pricePerUnit
    ) {
        return this.calculateQueuePosition(product, orderType, pricePerUnit, false);
    }

    public Optional<OrderQueueInfo> calculateQueuePosition(
        ProductIdentity product,
        OrderType orderType,
        double pricePerUnit,
        boolean includeAtPrice
    ) {
        var summaries = this.currentSnapshot().summariesForOrderType(product, orderType);
        if (summaries == null || summaries.isEmpty()) {
            return Optional.empty();
        }

        var queueInfo = new OrderQueueInfo(0, 0);
        for (var summary : summaries) {
            boolean isSamePrice = summary.pricePerUnit() == pricePerUnit;
            boolean isBetter = switch (orderType) {
                case Sell -> summary.pricePerUnit() < pricePerUnit;
                case Buy -> summary.pricePerUnit() > pricePerUnit;
            };

            if (!isBetter && !(isSamePrice && includeAtPrice)) {
                break;
            }
            queueInfo.ordersAhead += (int) summary.orders();
            queueInfo.itemsAhead += (int) summary.amount();
        }

        return queueInfo.ordersAhead > 0 ? Optional.of(queueInfo) : Optional.empty();
    }

    public Optional<Double> getEstimatedFillTimeMinutes(
        ProductIdentity product,
        OrderType orderType,
        int remainingVolume
    ) {
        if (remainingVolume <= 0) {
            return Optional.of(0.0);
        }

        return this.productActivity(product)
            .map(activity -> switch (orderType) {
                case Buy -> activity.buyOrders();
                case Sell -> activity.sellOffers();
            })
            .map(SideActivity::weeklyAverageHourlyMovement)
            .filter(hourlyRate -> hourlyRate > 0)
            .map(hourlyRate -> remainingVolume / (hourlyRate / 60.0));
    }

    @ToString
    @AllArgsConstructor
    public static final class OrderQueueInfo {
        public int ordersAhead;
        public int itemsAhead;
    }

    public record MarketPrices(
        Optional<@Nullable Double> highestBuyOrderPrice,
        Optional<@Nullable Double> lowestSellOfferPrice
    ) {}

    public record OrderSummary(double pricePerUnit, long amount, long orders) {}

    public record BazaarProduct(
        List<OrderSummary> buyOrders,
        List<OrderSummary> sellOffers,
        @Nullable ProductActivity activity
    ) {
        public BazaarProduct {
            buyOrders = buyOrders == null || buyOrders.isEmpty() ? List.of() : List.copyOf(buyOrders);
            sellOffers = sellOffers == null || sellOffers.isEmpty() ? List.of() : List.copyOf(sellOffers);
        }

        public static BazaarProduct of(
            List<OrderSummary> buyOrders,
            List<OrderSummary> sellOffers
        ) {
            return new BazaarProduct(buyOrders, sellOffers, null);
        }
    }

    public record OrderLists(List<OrderSummary> buyOrders, List<OrderSummary> sellOffers) {
        public static OrderLists empty() {
            return new OrderLists(List.of(), List.of());
        }
    }

    public record SideActivity(long orders, long listedItems, long movingWeek) {
        public double weeklyAverageHourlyMovement() {
            return this.movingWeek / 168.0;
        }
    }

    public record ProductActivity(SideActivity buyOrders, SideActivity sellOffers) {}

    public static final class MarketSnapshot {

        private final Map<String, BazaarProduct> products;
        private final @Nullable Instant sourceUpdatedAt;
        private final boolean available;

        private MarketSnapshot(Map<String, BazaarProduct> products) {
            this(products, null);
        }

        private MarketSnapshot(Map<String, BazaarProduct> products, @Nullable Instant sourceUpdatedAt) {
            this.products = products;
            this.sourceUpdatedAt = sourceUpdatedAt;
            this.available = !products.isEmpty() && products.entrySet().stream()
                .allMatch(entry -> entry.getKey() != null && entry.getValue() != null);
        }

        private MarketSnapshot(
            Map<String, BazaarProduct> products,
            @Nullable Instant sourceUpdatedAt,
            boolean available
        ) {
            this.products = products;
            this.sourceUpdatedAt = sourceUpdatedAt;
            this.available = available;
        }

        public static MarketSnapshot fromProducts(Map<String, BazaarProduct> products) {
            return fromProducts(products, null);
        }

        public static MarketSnapshot fromProducts(
            Map<String, BazaarProduct> products,
            @Nullable Instant sourceUpdatedAt
        ) {
            return new MarketSnapshot(Collections.unmodifiableMap(new LinkedHashMap<>(
                products == null ? Map.of() : products)), sourceUpdatedAt);
        }

        static MarketSnapshot fromTrustedProducts(
            Map<String, BazaarProduct> products,
            @Nullable Instant sourceUpdatedAt
        ) {
            return new MarketSnapshot(Collections.unmodifiableMap(products), sourceUpdatedAt, !products.isEmpty());
        }

        public int size() {
            return this.products.size();
        }

        public boolean available() {
            return this.available;
        }

        public Optional<Instant> sourceUpdatedAt() {
            return Optional.ofNullable(this.sourceUpdatedAt);
        }

        public boolean contains(ProductIdentity product) {
            return this.rawProduct(product).isPresent();
        }

        public Optional<Double> lowestSellOfferPrice(ProductIdentity product) {
            return this.rawProduct(product)
                .flatMap(prod -> firstSummaryPrice(prod.sellOffers()));
        }

        public Optional<Double> highestBuyOrderPrice(ProductIdentity product) {
            return this.rawProduct(product)
                .flatMap(prod -> firstSummaryPrice(prod.buyOrders()));
        }

        public MarketPrices getMarketPrices(ProductIdentity product) {
            return new MarketPrices(
                this.highestBuyOrderPrice(product),
                this.lowestSellOfferPrice(product));
        }

        public OrderLists getOrderLists(ProductIdentity product) {
            return this.rawProduct(product)
                .map(prod -> new OrderLists(prod.buyOrders(), prod.sellOffers()))
                .orElse(OrderLists.empty());
        }

        public Optional<ProductActivity> productActivity(ProductIdentity product) {
            return this.rawProduct(product).map(BazaarProduct::activity);
        }

        public Optional<LiveProductSnapshot> liveProduct(ProductIdentity product) {
            return this.rawProduct(product)
                .map(raw -> LiveProductSnapshot.fromProduct(product, this.sourceUpdatedAt(), raw));
        }

        public List<OrderSummary> summariesForOrderType(ProductIdentity product, OrderType orderType) {
            var lists = this.getOrderLists(product);
            return switch (orderType) {
                case Buy -> lists.buyOrders();
                case Sell -> lists.sellOffers();
            };
        }

        private Optional<BazaarProduct> rawProduct(ProductIdentity product) {
            return product.bazaarProductId().map(this.products::get);
        }
    }

}
