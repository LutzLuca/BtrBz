package com.github.lutzluca.btrbz.core.widgets.bookmarks;

import com.github.lutzluca.btrbz.BtrBz;
import com.github.lutzluca.btrbz.cache.CacheDependencies;
import com.github.lutzluca.btrbz.cache.CacheToken;
import com.github.lutzluca.btrbz.core.config.ProfileConfig;
import com.github.lutzluca.btrbz.core.trackedorders.TrackedOrderManager;
import com.github.lutzluca.btrbz.core.widgets.bookmarks.BookmarksWidgetConfig.BookmarkedProduct;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.screen.BazaarProductContext;
import com.github.lutzluca.btrbz.screen.ScreenTracker.BazaarMenuType;
import com.github.lutzluca.btrbz.screen.slot.DisplaySlotHook;
import com.github.lutzluca.btrbz.screen.slot.SlotClickContext;
import com.github.lutzluca.btrbz.screen.slot.SlotClickResult;
import com.github.lutzluca.btrbz.screen.slot.SlotHookRegistry;
import com.github.lutzluca.btrbz.screen.slot.SlotRenderContext;
import com.github.lutzluca.btrbz.screen.slot.SlotView;
import com.github.lutzluca.btrbz.utils.GameUtils;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;
import lombok.Getter;
import lombok.experimental.Accessors;
import net.minecraft.world.item.ItemStack;

/** Bookmark storage and semantic operations without presentation ownership. */
public final class BookmarkComponent {
    private static final int PRODUCT_SLOT = 13;

    private final BazaarData bazaarData;
    private final BazaarProductContext productContext;
    private final TrackedOrderManager trackedOrders;
    private final Supplier<BookmarksWidgetConfig> config;
    private final ProfileConfig profileConfig;
    private final Predicate<String> canTradeOnBazaar;
    private final BooleanSupplier remoteBazaarAccess;

    private final Set<String> buyProducts = new HashSet<>();
    private final Set<String> sellProducts = new HashSet<>();
    private final Set<String> bookmarkedIds = new HashSet<>();
    private long bookmarkedIdsRevision = Long.MIN_VALUE;

    @Getter
    @Accessors(fluent = true)
    private final CacheToken dataChanges = CacheToken.named("bookmarks.data");

    public BookmarkComponent(
        BazaarData bazaarData,
        BazaarProductContext productContext,
        TrackedOrderManager trackedOrders,
        Supplier<BookmarksWidgetConfig> config,
        ProfileConfig profileConfig,
        Predicate<String> canTradeOnBazaar,
        BooleanSupplier remoteBazaarAccess
    ) {
        this(bazaarData, productContext, trackedOrders, config, profileConfig, canTradeOnBazaar, remoteBazaarAccess,
            true);
    }

    BookmarkComponent(
        BazaarData bazaarData,
        BazaarProductContext productContext,
        TrackedOrderManager trackedOrders,
        Supplier<BookmarksWidgetConfig> config,
        ProfileConfig profileConfig,
        Predicate<String> canTradeOnBazaar,
        BooleanSupplier remoteBazaarAccess,
        boolean registerHooks
    ) {
        this.bazaarData = Objects.requireNonNull(bazaarData, "bazaarData");
        this.productContext = Objects.requireNonNull(productContext, "productContext");
        this.trackedOrders = Objects.requireNonNull(trackedOrders, "trackedOrders");
        this.config = Objects.requireNonNull(config, "config");
        this.profileConfig = Objects.requireNonNull(profileConfig, "profileConfig");
        this.canTradeOnBazaar = Objects.requireNonNull(canTradeOnBazaar, "canTradeOnBazaar");
        this.remoteBazaarAccess = Objects.requireNonNull(remoteBazaarAccess, "remoteBazaarAccess");

        this.profileConfig.cleanNullBookmarks();
        this.rebuildOrderCache();

        trackedOrders.addOnOrderAddedListener(_ -> this.rebuildOrderCache());
        trackedOrders.addOnOrderRemovedListener(_ -> this.rebuildOrderCache());
        trackedOrders.addOnOrderUpdatedListener(_ -> this.rebuildOrderCache());
        trackedOrders.addOnOrdersResetListener(this::rebuildOrderCache);

        bazaarData.addIndexChangeListener(this::refreshProducts);
        if (registerHooks) {
            SlotHookRegistry.register(new BookmarkHook());
        }
    }

    public CacheDependencies dataDependencies() {
        return CacheDependencies.of(this.dataChanges, this.profileConfig.bookmarksChanges());
    }

    public void onProfileModeChanged() {
        this.dataChanges.invalidate("profile mode changed");
    }

    public void onProfileScopeChanged() {
        this.dataChanges.invalidate("profile scope changed");
    }

    public void onRemoteAccessChanged() {
        this.dataChanges.invalidate("booster cookie state changed");
    }

    public boolean allowsRemoteAccess() {
        return this.remoteBazaarAccess.getAsBoolean();
    }

    public List<Snapshot> currentBookmarks() {
        return this.bookmarks().stream()
            .map(BookmarkedProduct::product)
            .filter(product -> this.canTradeOnBazaar.test(product.productId()))
            .map(product -> new Snapshot(
                product.productId(),
                product.strippedName(),
                product.formattedName(),
                this.bazaarData.productStack(product).orElse(ItemStack.EMPTY),
                this.buyProducts.contains(product.productId()),
                this.sellProducts.contains(product.productId())))
            .toList();
    }

    public boolean contains(String productId) {
        this.syncBookmarkedIds();
        return this.bookmarkedIds.contains(productId);
    }

    private void syncBookmarkedIds() {
        long revision = this.profileConfig.bookmarksChanges().revision();
        if (this.bookmarkedIdsRevision == revision) {
            return;
        }
        this.bookmarkedIds.clear();
        for (var bookmark : this.profileConfig.effectiveBookmarks()) {
            this.bookmarkedIds.add(bookmark.product().productId());
        }
        this.bookmarkedIdsRevision = revision;
    }

    public boolean open(String productId) {
        if (!this.canTradeOnBazaar.test(productId) || !this.allowsRemoteAccess()) {
            return false;
        }
        return this.bookmarks().stream()
            .map(BookmarkedProduct::product)
            .filter(product -> product.productId().equals(productId))
            .findFirst()
            .map(product -> {
                GameUtils.runCommand("bz " + product.strippedName());
                return true;
            })
            .orElse(false);
    }

    public boolean remove(String productId) {
        var result = this.profileConfig.mutateBookmarks(
            bookmarks -> bookmarks.removeIf(bookmark -> bookmark.product().productId().equals(productId)));
        if (result.applied()) {
            this.dataChanges.invalidate("bookmark removed");
            return true;
        }
        return false;
    }

    /** Uses a drop-boundary insertion index in {@code 0..size}. */
    public boolean reorder(String productId, int insertionIndex) {
        var result = this.profileConfig.mutateBookmarks(bookmarks -> {
            if (insertionIndex < 0 || insertionIndex > bookmarks.size()) {
                return false;
            }
            int source = -1;
            for (int i = 0; i < bookmarks.size(); i++) {
                if (bookmarks.get(i).product().productId().equals(productId)) {
                    source = i;
                    break;
                }
            }
            if (source < 0) {
                return false;
            }
            var bookmark = bookmarks.remove(source);
            int target = insertionIndex > source ? insertionIndex - 1 : insertionIndex;
            bookmarks.add(Math.min(target, bookmarks.size()), bookmark);
            return true;
        });
        if (result.applied()) {
            this.dataChanges.invalidate("bookmarks reordered");
            return true;
        }
        return false;
    }

    private boolean toggle() {
        var product = this.productContext.openedProduct();
        if (product == null || !this.profileConfig.canWriteActiveScope()) {
            return product != null && this.contains(product.productId());
        }

        if (this.contains(product.productId())) {
            this.remove(product.productId());
            return this.contains(product.productId());
        }

        var result = this.profileConfig.mutateBookmarks(bookmarks -> {
            if (bookmarks.stream().anyMatch(entry -> entry.product().productId().equals(product.productId()))) {
                return false;
            }
            bookmarks.add(new BookmarkedProduct(product));
            return true;
        });
        if (result.applied()) {
            this.dataChanges.invalidate("bookmark added");
        }
        return this.contains(product.productId());
    }

    private void refreshProducts() {
        this.profileConfig.refreshAllBookmarkProducts(this.bazaarData::refreshIndexedProduct);
        this.dataChanges.invalidate("bookmark conversion index refreshed");
    }

    private void rebuildOrderCache() {
        this.buyProducts.clear();
        this.sellProducts.clear();

        this.trackedOrders.getTrackedOrders().forEach(order -> order.product.bazaarProductId().ifPresent(id -> {
            switch (order.type) {
                case Buy -> this.buyProducts.add(id);
                case Sell -> this.sellProducts.add(id);
            }
        }));

        this.dataChanges.invalidate("bookmark order indicators rebuilt");
    }

    private List<BookmarkedProduct> bookmarks() {
        return this.profileConfig.effectiveBookmarks();
    }

    public record Snapshot(
        String productId,
        String productName,
        String formattedName,
        ItemStack itemStack,
        boolean hasBuyOrder,
        boolean hasSellOffer
    ) {
        public Snapshot {
            itemStack = itemStack.copy();
        }

        @Override
        public ItemStack itemStack() {
            return this.itemStack.copy();
        }
    }

    private final class BookmarkHook implements DisplaySlotHook {
        @Override
        public Set<BazaarMenuType> displayMenus() {
            return Set.of(BazaarMenuType.Item);
        }

        @Override
        public int displaySlotIndex() {
            return PRODUCT_SLOT;
        }

        @Override
        public boolean matches(SlotView view) {
            var opened = BookmarkComponent.this.productContext.openedProduct();
            return BookmarkComponent.this.config.get().frame.enabled
                && opened != null
                && BookmarkComponent.this.canTradeOnBazaar.test(opened.productId())
                && view.slotIdx() == PRODUCT_SLOT
                && view.getCurrInfo().inMenu(BazaarMenuType.Item);
        }

        @Override
        public ItemStack createDisplayStack(SlotRenderContext context) {
            var raw = context.view().getRawStack();
            var product = BookmarkComponent.this.productContext.openedProduct();

            if (raw.isEmpty() || context.view().playerInventorySlot() || product == null) {
                return null;
            }

            boolean bookmarked = BookmarkComponent.this.contains(product.productId());
            if (!Boolean.valueOf(bookmarked).equals(raw.get(BtrBz.BOOKMARKED))) {
                raw.set(BtrBz.BOOKMARKED, bookmarked);
            }

            return raw;
        }

        @Override
        public SlotClickResult onClick(SlotClickContext context) {
            if (!BookmarkComponent.this.config.get().frame.enabled) {
                return SlotClickResult.Pass;
            }

            var raw = context.view().getRawStack();

            if (raw.get(BtrBz.BOOKMARKED) == null
                || BookmarkComponent.this.productContext.openedProduct() == null) {
                return SlotClickResult.Pass;
            }

            raw.set(BtrBz.BOOKMARKED, BookmarkComponent.this.toggle());

            return SlotClickResult.Consume;
        }
    }
}
