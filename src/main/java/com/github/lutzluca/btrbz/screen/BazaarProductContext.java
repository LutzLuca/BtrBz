package com.github.lutzluca.btrbz.screen;

import com.github.lutzluca.btrbz.cache.CacheToken;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.IndexedProduct;
import com.github.lutzluca.btrbz.screen.ScreenTracker.BazaarMenuType;
import java.util.Objects;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import lombok.experimental.Accessors;
import net.minecraft.client.gui.screens.inventory.SignEditScreen;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/** Tracks the Bazaar product selected by the current screen workflow. */
@Slf4j
@Accessors(fluent = true)
public final class BazaarProductContext {
    static final int PRODUCT_SLOT = 13;
    private static final BazaarMenuType[] PRODUCT_FLOW_MENUS = {
        BazaarMenuType.Item,
        BazaarMenuType.BuyOrderSetupVolume,
        BazaarMenuType.BuyOrderSetupPrice,
        BazaarMenuType.BuyOrderConfirmation,
        BazaarMenuType.SellOfferSetupVolume,
        BazaarMenuType.SellOfferSetup,
        BazaarMenuType.SellOfferConfirmation
    };

    private final BazaarData bazaarData;

    @Getter
    private final CacheToken changes = CacheToken.named("product-context.opened-product");

    @Getter
    private @Nullable IndexedProduct openedProduct;
    private @Nullable ItemStack unresolvedProductStack;

    public BazaarProductContext(BazaarData bazaarData) {
        this.bazaarData = bazaarData;
        ScreenTracker.registerOnMenuContent(this::onMenuContent);
        ScreenTracker.registerOnSwitch(this::onScreenSwitch);
        this.bazaarData.addIndexChangeListener(this::retryOpenProduct);
    }

    private void onMenuContent(ScreenTracker.ScreenInfo info, ScreenInventoryTracker.Inventory inventory) {
        // The controls and product can arrive in either order. Never project the previous
        // product on a new Item while its slot is still missing.
        var stack = inventory.items.get(PRODUCT_SLOT);
        if (!info.inMenu(BazaarMenuType.Item) || stack == null) {
            this.clear();
            return;
        }
        var resolved = this.resolveProduct(stack);
        this.unresolvedProductStack = resolved == null ? stack.copy() : null;
        this.loadProduct(resolved);
    }

    private @Nullable IndexedProduct resolveProduct(ItemStack stack) {
        return this.bazaarData.resolveIndexedProduct(this.bazaarData.resolveProduct(stack)).orElse(null);
    }

    private void retryOpenProduct() {
        if (this.openedProduct != null) {
            return;
        }
        var current = ScreenTracker.get().getCurrInfo();
        if (this.unresolvedProductStack != null) {
            var previous = ScreenTracker.get().getPrevInfo();
            boolean inFlow = current.inMenu(PRODUCT_FLOW_MENUS)
                || current.getScreen() instanceof SignEditScreen
                || (current.getScreen() == null && previous.getScreen() instanceof SignEditScreen);
            if (!inFlow) {
                this.unresolvedProductStack = null;
                return;
            }
            var resolved = this.resolveProduct(this.unresolvedProductStack);
            if (resolved != null) {
                this.unresolvedProductStack = null;
                this.loadProduct(resolved);
            }
            return;
        }
        if (!current.inMenu(BazaarMenuType.Item)) {
            return;
        }
        current.getItemStack(PRODUCT_SLOT)
            .map(this::resolveProduct)
            .ifPresent(this::loadProduct);
    }

    public void clear() {
        this.unresolvedProductStack = null;
        this.setOpenedProduct(null, "Bazaar interaction cancelled");
    }

    private void loadProduct(@Nullable IndexedProduct product) {
        if (product != null) {
            this.setOpenedProduct(product, "Bazaar product opened");
            log.debug("Opened product: {}", product);
            return;
        }

        this.setOpenedProduct(null, "Bazaar product resolution cleared");
        log.warn("No product resolved for Bazaar item screen");
    }

    private void onScreenSwitch(ScreenTracker.ScreenInfo current) {
        if (this.openedProduct == null && this.unresolvedProductStack == null) {
            return;
        }

        var previous = ScreenTracker.get().getPrevInfo();
        boolean closed = current.getScreen() == null;
        boolean transientFlowClose = closed && previous.getScreen() instanceof SignEditScreen;
        boolean leftToNonFlowBazaar = current.inBazaar()
            && !current.inMenu(PRODUCT_FLOW_MENUS);

        if (transientFlowClose) {
            log.debug(
                "Preserving product context on transient flow close: {}",
                this.openedProduct);
            return;
        }

        if (closed || leftToNonFlowBazaar) {
            log.debug("Leaving product flow, clearing product: {}", this.openedProduct);
            this.unresolvedProductStack = null;
            this.setOpenedProduct(null, "left Bazaar product workflow");
        }
    }

    private void setOpenedProduct(@Nullable IndexedProduct product, String reason) {
        if (Objects.equals(this.openedProduct, product)) {
            return;
        }

        this.openedProduct = product;
        this.changes.invalidate(reason);
    }
}
