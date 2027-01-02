package com.github.lutzluca.btrbz.core.productinfo;

import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.OrderInfoParser;
import com.github.lutzluca.btrbz.data.ProductIdentity;
import com.github.lutzluca.btrbz.data.npc.NpcItemCatalog;
import com.github.lutzluca.btrbz.data.npc.NpcItemMetadata;
import com.github.lutzluca.btrbz.data.npc.NpcPricingService;
import com.github.lutzluca.btrbz.screen.ScreenTracker.BazaarMenuType;
import com.github.lutzluca.btrbz.utils.GameUtils;
import com.github.lutzluca.btrbz.utils.Utils;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import org.jetbrains.annotations.Nullable;

final class ProductInfoContextResolver {

    private static final Set<String> REFORGEABLE_CATEGORIES = Set.of(
        "SWORD", "LONGSWORD", "BOW", "WAND",
        "HELMET", "CHESTPLATE", "LEGGINGS", "BOOTS",
        "NECKLACE", "CLOAK", "BELT", "GLOVES", "BRACELET",
        "PICKAXE", "DRILL", "GAUNTLET", "AXE", "HOE", "SHEARS", "SPADE",
        "FISHING_ROD", "FISHING_WEAPON", "ACCESSORY", "HATCCESSORY",
        "VACUUM", "CHISEL");

    private final BazaarData bazaarData;

    ProductInfoContextResolver(BazaarData bazaarData) {
        this.bazaarData = bazaarData;
    }

    @Nullable
    ResolvedProduct resolve(ItemStack stack, @Nullable MenuContext menu, boolean requireMatchingName) {
        if (stack.isEmpty()) {
            return null;
        }
        if (menu != null) {
            var item = new MenuItem(stack, menu, requireMatchingName);
            var entry = ProductInfoMatching.menuEntry(item.lore(), menu.bazaarMenu());
            if (entry == ProductInfoMatching.MenuEntry.Skip) {
                return null;
            }
            if (entry == ProductInfoMatching.MenuEntry.DirectProduct) {
                boolean singleProductEntry = ProductInfoMatching.isSingleProductMenuEntry(
                    item.lore(), menu.bazaarMenu());
                return this.resolveStack(
                    stack,
                    this.bazaarData.resolveMenuProduct(stack),
                    requireMatchingName,
                    singleProductEntry);
            }

            var title = menu.title();
            if (menu.bazaarMenu() == BazaarMenuType.Orders && ProductInfoMatching.isOrderStack(stack)) {
                return this.resolveOrder(item);
            }
            if (ProductInfoMatching.isAttributeMenu(title)) {
                return this.resolveAttribute(item);
            }
            if (ProductInfoMatching.isSuperpairsMenu(title) || ProductInfoMatching.isRngMenu(title)) {
                return this.resolveExperimentationReward(item);
            }
            if (ProductInfoMatching.isHuntingBoxMenu(title)) {
                return this.resolveHuntingBox(item);
            }
            if (title.equals("View Stash")) {
                return this.resolveStash(item);
            }
            if (title.equals("Composter")
                && "Collect Compost".equals(Utils.cleanDisplayName(stack.getHoverName().getString()))) {
                return this.resolveComposter(item);
            }
            // NOTE: Consider container name validation once all essence shop entry titles have been verified.
            var essenceMenu = title.equals("Your Essence");
            var essenceType = essenceMenu
                ? ProductInfoMatching.essenceType(stack.getHoverName().getString())
                : ProductInfoMatching.essenceShopType(stack.getHoverName().getString());
            if (essenceType.isPresent()) {
                var type = essenceType.get();
                var count = essenceMenu
                    ? ProductInfoContextParser.ownedEssence(item.lore(), type)
                    : ProductInfoContextParser.essenceBalance(item.lore(), type);
                return new ResolvedProduct(this.resolveEssence(type),
                    new ProductInfoQuantity(ProductInfoQuantity.Source.ESSENCE_BALANCE, count));
            }
            if (ProductInfoMatching.isSackStack(stack)) {
                return this.resolveSack(item);
            }
        }
        return this.resolveStack(stack, this.bazaarData.resolveProduct(stack), requireMatchingName);
    }

    @Nullable
    EssenceCost resolveEssenceCost(ItemStack stack, @Nullable MenuContext menu) {
        if (menu == null) {
            return null;
        }
        return ProductInfoMatching.essenceShopType(menu.title()).map(type -> {
            var count = ProductInfoContextParser.essenceCost(
                stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines(), type);
            return count.isPresent() ? new EssenceCost(this.resolveEssence(type), count.getAsInt()) : null;
        }).orElse(null);
    }

    private ProductIdentity resolveEssence(String type) {
        return this.bazaarData.resolveProduct("ESSENCE_" + type.toUpperCase(Locale.ROOT).replace(' ', '_'),
            type + " Essence");
    }

    @Nullable
    NpcLookup resolveNpc(
        ItemStack stack,
        @Nullable MenuContext menu,
        boolean playerInventorySlot,
        @Nullable ResolvedProduct bazaarResolved,
        boolean requireMatchingName,
        NpcPricingService npcPricing
    ) {
        if (stack.isEmpty()) {
            return null;
        }
        var lore = stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines();
        var menuType = menu == null ? null : menu.bazaarMenu();
        int slotIdx = menu == null ? -1 : menu.slotIndex();
        String hoverName = stack.getHoverName().getString();
        if (!ProductInfoMatching.allowsNpcTooltip(
            menuType,
            slotIdx,
            playerInventorySlot,
            stack.isEmpty(),
            ProductInfoMatching.isGlassPane(stack),
            hoverName,
            lore)) {
            return null;
        }

        String rawCustomId = GameUtils.customDataId(stack)
            .filter(id -> !"ENCHANTED_BOOK".equalsIgnoreCase(id) && !"ATTRIBUTE_SHARD".equalsIgnoreCase(id))
            .orElse(null);

        if (menu != null && ProductInfoMatching.isMuseumMenu(menu.title())) {
            var armorSet = this.resolveMuseumArmorSet(rawCustomId, hoverName, menu.title(), lore, npcPricing);
            if (armorSet.isPresent()) {
                return new NpcLookup(null, armorSet.get(),
                    new ProductInfoQuantity(ProductInfoQuantity.Source.STACK, OptionalInt.of(1)));
            }
        }

        boolean resolvedViaBazaar = bazaarResolved != null && bazaarResolved.product().bazaarProductId().isPresent();
        String itemId = null;
        if (resolvedViaBazaar) {
            itemId = bazaarResolved.product().bazaarProductId().get();
        } else if (rawCustomId != null) {
            itemId = rawCustomId;
        } else if (menu != null
            && (menu.bazaarMenu() == BazaarMenuType.Main || menu.bazaarMenu() == BazaarMenuType.ItemGroup)) {
            itemId = npcPricing.items().uniqueItemByName(hoverName).map(NpcItemMetadata::id).orElse(null);
        }

        if (itemId == null) {
            return null;
        }
        var metadata = npcPricing.itemMetadata(itemId).orElse(null);
        if (metadata == null || metadata.npcSellPrice() == null) {
            return null;
        }
        if (requireMatchingName && !resolvedViaBazaar) {
            String nameForCheck = displayNameForNpcCheck(hoverName, menu);
            if (!matchesNpcDisplayedName(nameForCheck, metadata)) {
                return null;
            }
        }
        var quantity = resolveNpcQuantity(stack, menu, lore, bazaarResolved);
        return new NpcLookup(metadata.npcSellPrice(), null, quantity);
    }

    static boolean matchesNpcDisplayedName(String rawDisplayedName, NpcItemMetadata metadata) {
        String displayed = stripDecorativeEdges(Utils.normalizeDisplayName(rawDisplayedName));
        String expected = stripDecorativeEdges(Utils.normalizeDisplayName(metadata.name()));
        if (displayed.isEmpty() || expected.isEmpty()) {
            return false;
        }
        if (displayed.equals(expected)) {
            return true;
        }
        if (!isReforgeableCategory(metadata.category())) {
            return false;
        }
        String suffix = " " + expected;
        if (!displayed.endsWith(suffix)) {
            return false;
        }
        String prefix = displayed.substring(0, displayed.length() - suffix.length()).trim();
        if (prefix.isEmpty() || prefix.equals("enchanted")) {
            return false;
        }
        int wordCount = 1;
        for (int i = 0; i < prefix.length(); i++) {
            if (prefix.charAt(i) == ' ') {
                wordCount++;
            }
        }
        return wordCount <= 2;
    }

    private static boolean isReforgeableCategory(@Nullable String category) {
        return category != null && REFORGEABLE_CATEGORIES.contains(category.trim().toUpperCase(Locale.ROOT));
    }

    private static String stripDecorativeEdges(String text) {
        int start = 0;
        int end = text.length();
        while (start < end && !Character.isLetterOrDigit(text.charAt(start))) {
            start++;
        }
        while (end > start && !Character.isLetterOrDigit(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(start, end).trim();
    }

    private static String displayNameForNpcCheck(String hoverName, @Nullable MenuContext menu) {
        if (menu != null && "View Stash".equals(menu.title())) {
            return ProductInfoContextParser.stashEntry(hoverName).productName();
        }
        String cleaned = Utils.cleanDisplayName(hoverName);
        if (menu != null && menu.bazaarMenu() == BazaarMenuType.Orders) {
            if (cleaned.startsWith("BUY ")) {
                return cleaned.substring("BUY ".length());
            }
            if (cleaned.startsWith("SELL ")) {
                return cleaned.substring("SELL ".length());
            }
        }
        return hoverName;
    }

    private static ProductInfoQuantity resolveNpcQuantity(
        ItemStack stack,
        @Nullable MenuContext menu,
        List<Component> lore,
        @Nullable ResolvedProduct bazaarResolved
    ) {
        if (bazaarResolved != null) {
            return bazaarResolved.quantity();
        }
        if (menu != null) {
            if ("View Stash".equals(menu.title())) {
                var entry = ProductInfoContextParser.stashEntry(stack.getHoverName().getString());
                var count = entry.hasQuantitySuffix()
                    ? entry.count()
                    : OptionalInt.of(stack.getItem() == Items.ENCHANTED_BOOK ? 1 : Math.max(1, stack.getCount()));
                return new ProductInfoQuantity(ProductInfoQuantity.Source.STASH, count);
            }
            if (ProductInfoMatching.isSackStack(stack)) {
                return new ProductInfoQuantity(
                    ProductInfoQuantity.Source.SACK, ProductInfoContextParser.sackQuantity(lore));
            }
        }
        return new ProductInfoQuantity(
            ProductInfoQuantity.Source.STACK,
            OptionalInt.of(stack.getItem() == Items.ENCHANTED_BOOK ? 1 : Math.max(1, stack.getCount())));
    }

    private Optional<NpcItemCatalog.MuseumArmorSetValuation> resolveMuseumArmorSet(
        @Nullable String rawCustomId,
        String hoverName,
        String menuTitle,
        List<Component> lore,
        NpcPricingService npcPricing
    ) {
        boolean armorSetsMenu = ProductInfoMatching.isMuseumArmorSetsMenu(menuTitle);
        boolean loreIndicatesSet = loreIndicatesArmorSet(lore);
        if (!armorSetsMenu && !loreIndicatesSet) {
            return Optional.empty();
        }
        // Prefer exact displayed set name first to avoid ambiguity when a piece belongs to multiple sets.
        var byName = npcPricing.museumArmorSetByName(hoverName);
        if (byName.isPresent() && byName.get().pricedPieces() > 0) {
            return byName;
        }
        if (rawCustomId != null) {
            var byPiece = npcPricing.museumArmorSetForItem(rawCustomId);
            if (byPiece.isPresent() && byPiece.get().pricedPieces() > 0) {
                return byPiece;
            }
        }
        return Optional.empty();
    }

    private static boolean loreIndicatesArmorSet(List<Component> lore) {
        for (var line : lore) {
            String cleaned = Utils.cleanDisplayName(line.getString()).toLowerCase(Locale.ROOT);
            if (cleaned.contains("armor set") || cleaned.contains("full set") || cleaned.startsWith("pieces:")) {
                return true;
            }
        }
        return false;
    }

    private @Nullable ResolvedProduct resolveStack(
        ItemStack stack,
        ProductIdentity product,
        boolean requireMatchingName
    ) {
        return this.resolveStack(stack, product, requireMatchingName, false);
    }

    private @Nullable ResolvedProduct resolveStack(
        ItemStack stack,
        ProductIdentity product,
        boolean requireMatchingName,
        boolean allowBazaarSingleProductArabicTier
    ) {
        return this.matchesName(
            stack.getHoverName().getString(),
            stack,
            product,
            requireMatchingName,
            allowBazaarSingleProductArabicTier)
                ? new ResolvedProduct(product, stackQuantity(stack, product))
                : null;
    }

    private ResolvedProduct resolveOrder(MenuItem item) {
        var order = OrderInfoParser.parseOrderInfo(item.stack(), item.menu().slotIndex(), this.bazaarData);
        if (order.isPresent()) {
            var info = order.get();
            return new ResolvedProduct(info.product(),
                new ProductInfoQuantity(ProductInfoQuantity.Source.ORDER, OptionalInt.of(info.volume())));
        }
        return new ResolvedProduct(this.bazaarData.resolveProduct(item.stack()),
            new ProductInfoQuantity(ProductInfoQuantity.Source.ORDER, OptionalInt.empty()));
    }

    private @Nullable ResolvedProduct resolveAttribute(MenuItem item) {
        return ProductInfoContextParser.attributeShardName(item.lore())
            .flatMap(this::resolveShard)
            .map(product -> new ResolvedProduct(product,
                new ProductInfoQuantity(ProductInfoQuantity.Source.STACK, OptionalInt.of(1))))
            .orElse(null);
    }

    private @Nullable ResolvedProduct resolveHuntingBox(MenuItem item) {
        var name = Utils.cleanDisplayName(item.stack().getHoverName().getString());
        var shardName = name.endsWith(" Shard") ? name : name + " Shard";
        return this.resolveShard(shardName)
            .map(product -> new ResolvedProduct(product,
                new ProductInfoQuantity(ProductInfoQuantity.Source.HUNTING_BOX,
                    ProductInfoContextParser.ownedShards(item.lore()))))
            .orElse(null);
    }

    private Optional<ProductIdentity> resolveShard(String name) {
        var product = this.bazaarData.resolveProductName(name);
        return product.bazaarProductId().filter(id -> id.startsWith("SHARD_")).map(_ -> product);
    }

    private @Nullable ResolvedProduct resolveStash(MenuItem item) {
        var entry = ProductInfoContextParser.stashEntry(item.stack().getHoverName().getString());
        var product = this.bazaarData.resolveProduct(item.stack(), entry.productName());
        if (!this.matchesName(entry.productName(), item.stack(), product, item.requireMatchingName())) {
            return null;
        }
        var count = entry.hasQuantitySuffix() ? entry.count() : stackQuantity(item.stack(), product).count();
        return new ResolvedProduct(product, new ProductInfoQuantity(ProductInfoQuantity.Source.STASH, count));
    }

    private ResolvedProduct resolveComposter(MenuItem item) {
        return new ResolvedProduct(this.bazaarData.resolveProduct("COMPOST", "Compost"),
            new ProductInfoQuantity(ProductInfoQuantity.Source.COMPOSTER,
                ProductInfoContextParser.availableCompost(item.lore())));
    }

    private @Nullable ResolvedProduct resolveSack(MenuItem item) {
        var product = this.bazaarData.resolveProduct(item.stack());
        return this.matchesName(item.stack().getHoverName().getString(), item.stack(), product,
            item.requireMatchingName())
                ? new ResolvedProduct(product, new ProductInfoQuantity(ProductInfoQuantity.Source.SACK,
                    ProductInfoContextParser.sackQuantity(item.lore())))
                : null;
    }

    private @Nullable ResolvedProduct resolveExperimentationReward(MenuItem item) {
        var stack = item.stack();
        var product = this.bazaarData.resolveProduct(stack);
        var indexed = this.bazaarData.resolveIndexedProduct(product).orElse(null);
        var identifiedBook = indexed != null && isIdentifiedEnchantmentBook(stack, indexed.productId());
        var displayedName = stack.getHoverName().getString();
        var genericBook = ProductInfoMatching.isSuperpairsMenu(item.menu().title())
            && "Enchanted Book".equals(Utils.cleanDisplayName(displayedName));
        var rewardName = genericBook && !identifiedBook
            ? ProductInfoContextParser.superpairsEnchantmentName(item.lore()).orElse(null) : displayedName;
        if (rewardName == null) {
            return null;
        }
        if (indexed == null) {
            product = this.bazaarData.resolveProductName(rewardName);
            indexed = this.bazaarData.resolveIndexedProduct(product).orElse(null);
        }
        if (genericBook && (indexed == null || !indexed.productId().startsWith("ENCHANTMENT_"))) {
            return null;
        }
        if (item.requireMatchingName()
            && (indexed == null || !ProductInfoMatching.matchesDisplayedName(rewardName, indexed, identifiedBook))) {
            return null;
        }
        return new ResolvedProduct(product, stackQuantity(stack, product));
    }

    private boolean matchesName(String name, ItemStack stack, ProductIdentity product, boolean requireMatchingName) {
        return this.matchesName(name, stack, product, requireMatchingName, false);
    }

    private boolean matchesName(
        String name,
        ItemStack stack,
        ProductIdentity product,
        boolean requireMatchingName,
        boolean allowBazaarSingleProductArabicTier
    ) {
        if (!requireMatchingName) {
            return true;
        }
        var indexed = this.bazaarData.resolveIndexedProduct(product).orElse(null);
        return indexed != null && ProductInfoMatching.matchesDisplayedName(
            name,
            indexed,
            isIdentifiedEnchantmentBook(stack, indexed.productId()),
            allowBazaarSingleProductArabicTier);
    }

    private static boolean isIdentifiedEnchantmentBook(ItemStack stack, String productId) {
        return stack.getItem() == Items.ENCHANTED_BOOK && productId.startsWith("ENCHANTMENT_");
    }

    private static ProductInfoQuantity stackQuantity(ItemStack stack, ProductIdentity product) {
        return ProductInfoQuantity.stack(stack.getCount(), product, stack.getItem() == Items.ENCHANTED_BOOK);
    }

    record MenuContext(String title, @Nullable BazaarMenuType bazaarMenu, int slotIndex) {}

    record ResolvedProduct(ProductIdentity product, ProductInfoQuantity quantity) {}

    record EssenceCost(ProductIdentity product, int count) {}

    record NpcLookup(
        @Nullable Double npcSellPrice,
        @Nullable NpcItemCatalog.MuseumArmorSetValuation armorSet,
        ProductInfoQuantity quantity
    ) {}

    private record MenuItem(ItemStack stack, MenuContext menu, boolean requireMatchingName) {
        List<Component> lore() {
            return this.stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines();
        }
    }
}
