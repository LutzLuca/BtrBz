package com.github.lutzluca.btrbz.core.productinfo;

import com.github.lutzluca.btrbz.core.appearance.UiColor;
import com.github.lutzluca.btrbz.core.ui.TextRenderRevision;
import com.github.lutzluca.btrbz.core.ui.UiStyles;

import com.github.lutzluca.btrbz.BtrBz;
import com.github.lutzluca.btrbz.compat.mc.PlatformCompat;
import com.github.lutzluca.btrbz.core.runtime.ProfileTracker;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.ProductIdentity;
import com.github.lutzluca.btrbz.data.npc.NpcPricingService;
import com.github.lutzluca.btrbz.screen.BazaarProductContext;
import com.github.lutzluca.btrbz.screen.ScreenTracker;
import com.github.lutzluca.btrbz.screen.ScreenTracker.BazaarMenuType;
import com.github.lutzluca.btrbz.screen.slot.DisplaySlotHook;
import com.github.lutzluca.btrbz.screen.slot.SlotClickContext;
import com.github.lutzluca.btrbz.screen.slot.SlotClickResult;
import com.github.lutzluca.btrbz.screen.slot.SlotHook;
import com.github.lutzluca.btrbz.screen.slot.SlotHookRegistry;
import com.github.lutzluca.btrbz.screen.slot.SlotRenderContext;
import com.github.lutzluca.btrbz.screen.slot.SlotView;
import com.github.lutzluca.btrbz.utils.GameUtils;
import com.github.lutzluca.btrbz.utils.Notifier;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import org.jetbrains.annotations.Nullable;

@Slf4j
public final class ProductInformation {

    private static final int CUSTOM_ITEM_IDX = 22;
    private final BazaarData bazaarData;
    private final BazaarProductContext productContext;
    private final NpcPricingService npcPricing;
    private final ProfileTracker profileTracker;
    private final Supplier<ProductInfoConfig> config;
    private final ProductInfoContextResolver contextResolver;
    private final PriceCache priceCache;

    private @Nullable ItemStack cachedProductInfoItem = null;
    private @Nullable ProductInfoConfig.Site cachedProductInfoSite = null;
    private long cachedTextRevision = -1;

    private @Nullable TooltipLookupCache tooltipCache;
    private @Nullable EssenceLookupCache essenceCache;

    public ProductInformation(
        BazaarData bazaarData,
        BazaarProductContext productContext,
        NpcPricingService npcPricing,
        ProfileTracker profileTracker,
        Supplier<ProductInfoConfig> config
    ) {
        this.bazaarData = bazaarData;
        this.productContext = productContext;
        this.npcPricing = npcPricing;
        this.profileTracker = profileTracker;
        this.config = config;
        this.contextResolver = new ProductInfoContextResolver(bazaarData);
        this.priceCache = new PriceCache();
        ScreenTracker.registerOnSwitch(_ -> {
            this.priceCache.clear();
            this.tooltipCache = null;
            this.essenceCache = null;
        });
        this.registerSlotHooks();
        this.registerTooltipDisplay();
    }

    private void registerSlotHooks() {
        SlotHookRegistry.register(new InfoSiteButtonHook());
        SlotHookRegistry.register(new ProductLookupHook());
    }

    private ItemStack createProductInfoItem() {
        var cfg = this.config.get();

        if (this.cachedProductInfoItem != null
            && !this.cachedProductInfoItem.isEmpty()
            && this.cachedProductInfoItem.getCount() == 1
            && this.cachedProductInfoSite == cfg.site
            && this.cachedTextRevision == TextRenderRevision.current()) {
            return this.cachedProductInfoItem;
        }

        var item = new ItemStack(Items.PAPER);
        item.set(
            DataComponents.CUSTOM_NAME,
            Component
                .literal("Product Info")
                .withStyle(UiStyles.heading())
                .withStyle(style -> style.withItalic(false)));

        var loreLines = Stream.of(
            Component.literal("View detailed Bazaar statistics").withStyle(UiStyles.label()),
            Component.literal("and live market data for this item.").withStyle(UiStyles.label()),
            Component.empty(),
            Component
                .literal("➤ Click to open ")
                .withStyle(UiStyles.muted())
                .withStyle(style -> style.withItalic(false))
                .append(Component
                    .literal(cfg.site.displayName())
                    .withStyle(UiStyles.action())))
            .<Component>map(line -> line.withStyle(style -> style.withItalic(false))).toList();

        item.set(DataComponents.LORE, new ItemLore(loreLines));

        this.cachedProductInfoItem = item;
        this.cachedProductInfoSite = cfg.site;
        this.cachedTextRevision = TextRenderRevision.current();
        return this.cachedProductInfoItem;
    }

    private void registerTooltipDisplay() {
        ItemTooltipCallback.EVENT.register((stack, ctx, type, lines) -> {
            if (!BtrBz.isRunning()) {
                return;
            }
            var cfg = this.config.get();
            if (!cfg.enabled) {
                return;
            }
            var mode = this.profileTracker.effectiveMode();
            boolean marketActive = BtrBz.isMarketActive();
            boolean wantCtrlShift = marketActive && cfg.ctrlShiftEnabled;
            boolean wantPrice = marketActive && cfg.priceTooltipEnabled;
            boolean wantEssence = marketActive && !mode.isRestricted() && cfg.essenceCostEnabled;
            boolean wantNpc = cfg.npcPriceTooltipEnabled;
            if (!wantCtrlShift && !wantPrice && !wantEssence && !wantNpc) {
                return;
            }

            var hoveredSlot = GameUtils.hoveredSlot(stack).orElse(null);
            boolean playerInvStack = hoveredSlot != null
                ? GameUtils.isPlayerInventorySlot(hoveredSlot)
                : this.isStackInPlayerInventoryFallback(stack);
            var menu = (hoveredSlot != null && !playerInvStack) ? this.menuContext(hoveredSlot) : null;

            boolean ctrlShiftEligible = wantCtrlShift && this.isCtrlShiftEligible(cfg, playerInvStack);
            TooltipLookup lookup = (ctrlShiftEligible || wantPrice || wantNpc)
                ? this.cachedTooltipLookup(stack, menu, playerInvStack, marketActive, cfg.requireMatchingName)
                : null;

            var bazaar = lookup == null ? null : lookup.bazaar();
            String bazaarProductId = bazaar == null ? null : bazaar.marketProductId().orElse(null);
            boolean bazaarAllowedForItem = bazaarProductId != null && mode.canTradeOnBazaar(bazaarProductId);

            if (ctrlShiftEligible && bazaarAllowedForItem) {
                lines.add(Component.empty());
                lines.add(Component.literal("CTRL").withStyle(UiStyles.key())
                    .append(Component.literal("+").withStyle(UiStyles.muted()))
                    .append(Component.literal("SHIFT").withStyle(UiStyles.key()))
                    .append(Component.literal(" Click ").withStyle(UiStyles.label()))
                    .append(Component.literal("to view on ").withStyle(UiStyles.muted())
                        .withStyle(style -> style.withBold(false)))
                    .append(Component.literal(cfg.site.displayName()).withStyle(UiStyles.action())));
            }

            boolean shiftHeld = Minecraft.getInstance().hasShiftDown();
            var npc = wantNpc && lookup != null ? lookup.npc() : null;
            boolean showBuy = wantPrice && bazaarProductId != null
                && mode.canBuyOnBazaar(bazaarProductId)
                && bazaar != null
                && bazaar.prices() != null;
            boolean showSell = wantPrice && bazaarProductId != null
                && mode.canSellOnBazaar(bazaarProductId)
                && bazaar != null
                && bazaar.prices() != null;

            ProductInfoTooltip.Prices combinedPrices = null;
            ProductInfoQuantity combinedQuantity = null;
            if (showBuy || showSell) {
                combinedPrices = bazaar.prices().withDisplay(
                    showBuy, showSell, npc != null ? npc.npcSellPrice() : null);
                combinedQuantity = bazaar.quantity();
            } else if (npc != null && npc.npcSellPrice() != null) {
                combinedPrices = ProductInfoTooltip.Prices.npcOnly(npc.npcSellPrice());
                combinedQuantity = npc.quantity();
            }

            boolean priceSectionAppended = false;
            if (combinedPrices != null && combinedQuantity != null) {
                ProductInfoTooltip.append(lines, combinedPrices, combinedQuantity, shiftHeld);
                priceSectionAppended = true;
            }

            if (npc != null && npc.armorSet() != null) {
                ProductInfoTooltip.appendMuseumArmorSet(lines, npc.armorSet(), !priceSectionAppended);
            }

            if (wantEssence) {
                var cost = this.cachedEssenceCost(stack, menu);
                var prices = cost != null ? this.priceCache.get(cost.product()) : null;
                if (prices != null) {
                    ProductInfoTooltip.appendEssenceCost(lines, prices, cost.count());
                }
            }
        });
    }

    private TooltipLookup cachedTooltipLookup(
        ItemStack stack,
        @Nullable ProductInfoContextResolver.MenuContext menu,
        boolean playerInventorySlot,
        boolean marketActive,
        boolean requireMatchingName
    ) {
        long marketRev = this.bazaarData.marketChanges().revision();
        long indexRev = this.bazaarData.indexChanges().revision();
        long npcRev = this.npcPricing.changes().revision();
        long profileRev = this.profileTracker.modeChanges().revision();
        int count = stack.getCount();
        if (this.tooltipCache != null
            && this.tooltipCache.matches(
                stack, count, menu, playerInventorySlot, marketActive, marketRev, indexRev, npcRev, profileRev,
                requireMatchingName)) {
            return this.tooltipCache.result();
        }
        var resolved = this.contextResolver.resolve(stack, menu, requireMatchingName);
        ProductLookup bazaarLookup = (marketActive && resolved != null)
            ? new ProductLookup(resolved.product(), this.priceCache.get(resolved.product()), resolved.quantity())
            : null;
        var npcLookup = this.contextResolver.resolveNpc(
            stack, menu, playerInventorySlot, resolved, requireMatchingName, this.npcPricing);
        var result = new TooltipLookup(bazaarLookup, npcLookup);
        this.tooltipCache = new TooltipLookupCache(
            stack, count, menu, playerInventorySlot, marketActive, marketRev, indexRev, npcRev, profileRev,
            requireMatchingName, result);
        return result;
    }

    private @Nullable ProductInfoContextResolver.EssenceCost cachedEssenceCost(
        ItemStack stack,
        @Nullable ProductInfoContextResolver.MenuContext menu
    ) {
        long indexRev = this.bazaarData.indexChanges().revision();
        if (this.essenceCache != null && this.essenceCache.matches(stack, menu, indexRev)) {
            return this.essenceCache.result();
        }
        var cost = this.contextResolver.resolveEssenceCost(stack, menu);
        this.essenceCache = new EssenceLookupCache(stack, menu, indexRev, cost);
        return cost;
    }

    private boolean isCtrlShiftEligible(ProductInfoConfig cfg, boolean playerInventoryStack) {
        if (!cfg.enabled || !cfg.ctrlShiftEnabled) {
            return false;
        }
        if (ScreenTracker.inBazaar()) {
            return playerInventoryStack || cfg.ctrlShiftOnBazaarItems;
        }
        return cfg.showOutsideBazaar;
    }

    private @Nullable ProductLookup lookup(SlotView view) {
        // Clicks and tooltips resolve the displayed stack, which may be projected.
        return this.lookup(view.getSlot().getItem(),
            this.menuContext(view.playerInventorySlot() ? null : view.getSlot()));
    }

    private @Nullable ProductInfoContextResolver.MenuContext menuContext(@Nullable Slot menuSlot) {
        var info = ScreenTracker.get().getCurrInfo();
        var screen = info.getGenericContainerScreen().orElse(null);
        if (menuSlot != null && screen != null && menuSlot.container == screen.getMenu().getContainer()) {
            return new ProductInfoContextResolver.MenuContext(
                info.containerName().orElse(""),
                info.getMenuType().orElse(null),
                menuSlot.getContainerSlot());
        }
        return null;
    }

    private @Nullable ProductLookup lookup(ItemStack stack, @Nullable ProductInfoContextResolver.MenuContext menu) {
        var resolved = this.contextResolver.resolve(stack, menu, this.config.get().requireMatchingName);
        return resolved != null
            ? new ProductLookup(resolved.product(), this.priceCache.get(resolved.product()),
                resolved.quantity())
            : null;
    }

    private boolean isStackInPlayerInventoryFallback(ItemStack stack) {
        var player = Minecraft.getInstance().player;
        if (player == null) {
            return false;
        }

        for (var playerStack : player.getInventory()) {
            if (playerStack == stack) {
                return true;
            }
        }

        return false;
    }

    private void confirmAndOpen(String link) {
        URI uri;
        try {
            uri = new URI(link);
        } catch (URISyntaxException _) {
            Notifier.notifyPlayer(Component
                .literal("Failed to open link: ")
                .withStyle(UiStyles.color(UiColor.Error))
                .append(Component.literal(link).withStyle(UiStyles.action())));
            return;
        }
        GameUtils.setScreen(PlatformCompat.confirmLinkScreen(
            confirmed -> {
                if (confirmed) {
                    try {
                        PlatformCompat.openUri(uri);
                    } catch (RuntimeException _) {
                        Notifier.notifyPlayer(Component
                            .literal("Failed to open link: ")
                            .withStyle(UiStyles.color(UiColor.Error))
                            .append(Component
                                .literal(link)
                                .withStyle(UiStyles.action())));
                    }
                }

                var prev = ScreenTracker.get().getPrevInfo();
                GameUtils.setScreen(prev != null ? prev.getScreen() : null);
            }, uri, true));
    }

    private record ProductLookup(
        ProductIdentity product,
        @Nullable ProductInfoTooltip.Prices prices,
        ProductInfoQuantity quantity
    ) {
        Optional<String> marketProductId() {
            return this.prices != null ? this.product.bazaarProductId() : Optional.empty();
        }
    }

    private record TooltipLookup(
        @Nullable ProductLookup bazaar,
        @Nullable ProductInfoContextResolver.NpcLookup npc
    ) {}

    private record TooltipLookupCache(
        ItemStack stack,
        int count,
        @Nullable ProductInfoContextResolver.MenuContext menu,
        boolean playerInventorySlot,
        boolean marketActive,
        long marketRev,
        long indexRev,
        long npcRev,
        long profileRev,
        boolean requireMatchingName,
        TooltipLookup result
    ) {
        boolean matches(
            ItemStack otherStack,
            int otherCount,
            @Nullable ProductInfoContextResolver.MenuContext otherMenu,
            boolean otherPlayerInventorySlot,
            boolean otherMarketActive,
            long otherMarketRev,
            long otherIndexRev,
            long otherNpcRev,
            long otherProfileRev,
            boolean otherRequireMatchingName
        ) {
            return this.stack == otherStack
                && this.count == otherCount
                && this.playerInventorySlot == otherPlayerInventorySlot
                && this.marketActive == otherMarketActive
                && this.marketRev == otherMarketRev
                && this.indexRev == otherIndexRev
                && this.npcRev == otherNpcRev
                && this.profileRev == otherProfileRev
                && this.requireMatchingName == otherRequireMatchingName
                && Objects.equals(this.menu, otherMenu);
        }
    }

    private record EssenceLookupCache(
        ItemStack stack,
        @Nullable ProductInfoContextResolver.MenuContext menu,
        long indexRev,
        @Nullable ProductInfoContextResolver.EssenceCost result
    ) {
        boolean matches(
            ItemStack otherStack,
            @Nullable ProductInfoContextResolver.MenuContext otherMenu,
            long otherIndexRev
        ) {
            return this.stack == otherStack
                && this.indexRev == otherIndexRev
                && Objects.equals(this.menu, otherMenu);
        }
    }

    private final class InfoSiteButtonHook implements DisplaySlotHook {

        private InfoSiteButtonHook() {}

        @Override
        public Set<BazaarMenuType> displayMenus() {
            return Set.of(BazaarMenuType.Item);
        }

        @Override
        public int displaySlotIndex() {
            return CUSTOM_ITEM_IDX;
        }

        @Override
        public boolean matches(SlotView view) {
            var cfg = ProductInformation.this.config.get();
            var opened = ProductInformation.this.productContext.openedProduct();
            return cfg.enabled
                && cfg.itemClickEnabled
                && opened != null
                && ProductInformation.this.profileTracker.effectiveMode().canTradeOnBazaar(opened.productId())
                && !view.playerInventorySlot()
                && view.slotIdx() == CUSTOM_ITEM_IDX
                && view.getCurrInfo().inMenu(BazaarMenuType.Item);
        }

        @Override
        public ItemStack createDisplayStack(SlotRenderContext ctx) {
            return ProductInformation.this.createProductInfoItem();
        }

        @Override
        public SlotClickResult onClick(SlotClickContext ctx) {
            var cfg = ProductInformation.this.config.get();
            ProductInformation.this.confirmAndOpen(
                cfg.site.format(ProductInformation.this.productContext.openedProduct().productId()));
            return SlotClickResult.Consume;
        }
    }

    private final class ProductLookupHook implements SlotHook {

        private ProductLookupHook() {}

        @Override
        public boolean matches(SlotView view) {
            return true; // view displayed stack on click
        }

        @Override
        public SlotClickResult onClick(SlotClickContext ctx) {
            if (!ctx.modifiers().controlDown() || !ctx.modifiers().shiftDown()) {
                return SlotClickResult.Pass;
            }

            var cfg = ProductInformation.this.config.get();
            if (!ProductInformation.this.isCtrlShiftEligible(cfg, ctx.view().playerInventorySlot())) {
                return SlotClickResult.Pass;
            }
            var lookup = ProductInformation.this.lookup(ctx.view());
            if (lookup == null) {
                return SlotClickResult.Pass;
            }

            var productId = lookup.marketProductId();
            if (productId.isEmpty()) {
                log.warn("No Bazaar product found for {}", ctx.view().getSlot().getItem().getHoverName().getString());
                return SlotClickResult.Pass;
            }
            if (!ProductInformation.this.profileTracker.effectiveMode().canTradeOnBazaar(productId.get())) {
                return SlotClickResult.Pass;
            }

            ProductInformation.this.confirmAndOpen(cfg.site.format(productId.get()));
            return SlotClickResult.Consume;
        }
    }

    private final class PriceCache {
        private final Map<ProductIdentity, ProductInfoTooltip.Prices> cache = new HashMap<>();

        PriceCache() {
            ProductInformation.this.bazaarData.addListener(_ -> this.clear());
            ProductInformation.this.bazaarData.addIndexChangeListener(this::clear);
        }

        @Nullable
        ProductInfoTooltip.Prices get(ProductIdentity product) {
            if (this.cache.containsKey(product)) {
                return this.cache.get(product);
            }
            var data = ProductInformation.this.bazaarData;
            var prices = data.contains(product)
                ? new ProductInfoTooltip.Prices(data.lowestSellOfferPrice(product).orElse(null),
                    data.highestBuyOrderPrice(product).orElse(null))
                : null;
            this.cache.put(product, prices);
            return prices;
        }

        void clear() {
            this.cache.clear();
        }
    }
}
