package com.github.lutzluca.btrbz.core.widgets.bookmarks;

import com.github.lutzluca.btrbz.utils.GameUtils;

import com.github.lutzluca.btrbz.cache.CacheDependencies;
import com.github.lutzluca.btrbz.core.widgets.cache.WidgetDataSource;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import java.util.List;
import java.util.Objects;

import net.minecraft.network.chat.Component;
import com.github.lutzluca.btrbz.core.ui.PreviewProduct;

import net.minecraft.world.item.ItemStack;

public final class BookmarksWidgetData implements WidgetDataSource<BookmarksWidgetData.Snapshot> {
    private final BookmarkComponent component;
    private final CacheDependencies dependencies;

    public BookmarksWidgetData(BookmarkComponent component) {
        this.component = component;
        this.dependencies = CacheDependencies.of(component.dataChanges());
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
        return new Snapshot(
            this.component.currentBookmarks().stream().map(bookmark -> new Bookmark(
                bookmark.productId(), bookmark.productName(),
                GameUtils.legacyFormattedComponent(bookmark.formattedName()),
                bookmark.itemStack(), bookmark.hasBuyOrder(), bookmark.hasSellOffer())).toList(),
            this.component.allowsRemoteAccess());
    }

    public static Snapshot preview() {
        return new Snapshot(List.of(
            previewBookmark(PreviewProduct.BoosterCookie, true, false),
            previewBookmark(PreviewProduct.EnchantedDiamond, true, true),
            previewBookmark(PreviewProduct.EnchantedGoldBlock, false, true),
            previewBookmark(PreviewProduct.EnchantedEnderPearl, false, false),
            previewBookmark(PreviewProduct.EnchantedBlazeRod, true, false),
            previewBookmark(PreviewProduct.EnchantedEmerald, false, true)));
    }

    private static Bookmark previewBookmark(PreviewProduct product, boolean buy, boolean sell) {
        return new Bookmark(product.getProductId(), product.getDisplayName(), product.nativeName(), product.stack(),
            buy, sell);
    }

    public record Bookmark(
        String productId,
        String productName,
        Component nativeName,
        ItemStack itemStack,
        boolean buyOrder,
        boolean sellOrder
    ) {
        public Bookmark {
            Objects.requireNonNull(productId, "productId");
            Objects.requireNonNull(productName, "productName");
            nativeName = Objects.requireNonNull(
                nativeName, "nativeName").copy();
            itemStack = itemStack.copy();
        }

        public Bookmark(
            String productId,
            String productName,
            ItemStack itemStack,
            boolean buyOrder,
            boolean sellOrder
        ) {
            this(productId, productName, Component.literal(productName), itemStack, buyOrder, sellOrder);
        }

        @Override
        public ItemStack itemStack() {
            return this.itemStack.copy();
        }

        @Override
        public Component nativeName() {
            return this.nativeName.copy();
        }

    }

    public record Snapshot(List<Bookmark> bookmarks, boolean remoteAccessAvailable) {
        public Snapshot {
            bookmarks = List.copyOf(bookmarks);
        }

        public Snapshot(List<Bookmark> bookmarks) {
            this(bookmarks, true);
        }
    }
}
