package com.github.lutzluca.btrbz.core.iteminfo;

import com.github.lutzluca.btrbz.data.ProductIdentity;
import com.github.lutzluca.btrbz.data.npc.NpcItemMetadata;
import java.util.Objects;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Target item displayed in Item Info. Keeps {@link ProductIdentity} strictly for Bazaar market
 * lookups while supporting non-Bazaar SkyBlock items for NPC valuation and restricted profiles.
 */
public record ItemInfoTarget(
    String skyBlockId,
    String displayName,
    @Nullable ProductIdentity bazaarProduct,
    @Nullable ItemStack fallbackStack
) {
    public ItemInfoTarget {
        skyBlockId = skyBlockId == null ? "" : skyBlockId.trim();
        displayName = displayName == null || displayName.isBlank()
            ? (skyBlockId.isEmpty() ? "Unknown Item" : skyBlockId)
            : displayName.trim();
        fallbackStack = fallbackStack == null || fallbackStack.isEmpty() ? null : fallbackStack.copy();
    }

    public static ItemInfoTarget fromBazaar(ProductIdentity product) {
        Objects.requireNonNull(product, "product");
        return new ItemInfoTarget(
            product.bazaarProductId().orElse(""),
            product.visualName(),
            product,
            null);
    }

    public static ItemInfoTarget fromNpcItem(NpcItemMetadata item, @Nullable ItemStack stack) {
        Objects.requireNonNull(item, "item");
        return new ItemInfoTarget(item.id(), item.name(), null, stack);
    }

    public static ItemInfoTarget fromIdAndName(String skyBlockId, String displayName) {
        return new ItemInfoTarget(skyBlockId, displayName, null, null);
    }

    public boolean isBazaarProduct() {
        return this.bazaarProduct != null && this.bazaarProduct.bazaarProductId().isPresent();
    }

    public boolean sameTarget(@Nullable ItemInfoTarget other) {
        if (other == null) {
            return false;
        }
        if (!this.skyBlockId.isEmpty() && !other.skyBlockId.isEmpty()) {
            return this.skyBlockId.equalsIgnoreCase(other.skyBlockId);
        }
        return Objects.equals(this.bazaarProduct, other.bazaarProduct)
            && this.displayName.equals(other.displayName);
    }
}
