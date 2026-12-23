package com.github.lutzluca.btrbz.data;

import com.github.lutzluca.btrbz.cache.CacheToken;
import com.github.lutzluca.btrbz.data.conversions.ConversionStatus;
import java.util.List;
import java.util.Optional;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/** Read and resolution contract for product metadata, decoupled from live Bazaar market quotes. */
public interface ProductCatalog {

    Optional<IndexedProduct> productById(String productId);

    default Optional<IndexedProduct> resolveIndexedProduct(ProductIdentity identity) {
        return identity.bazaarProductId().flatMap(this::productById);
    }

    default IndexedProduct refreshIndexedProduct(IndexedProduct product) {
        return this.productById(product.productId()).orElse(product);
    }

    List<IndexedProduct> allProducts();

    List<IndexedProduct> searchProducts(String query);

    Optional<ItemStack> productStack(String productId);

    ProductIdentity resolveProduct(ItemStack stack);

    ProductIdentity resolveProduct(ItemStack stack, String displayNameEvidence);

    ProductIdentity resolveProduct(
        ItemStack stack,
        String displayNameEvidence,
        @Nullable String formattedNameEvidence
    );

    ProductIdentity resolveProduct(@Nullable String rawProductId, String displayName);

    ProductIdentity resolveProductName(String displayName);

    ConversionStatus status();

    boolean refreshConversionIndex(boolean manual, boolean force);

    CacheToken changes();

    void addIndexChangeListener(Runnable listener);

    void removeIndexChangeListener(Runnable listener);
}
