package com.github.lutzluca.btrbz.data.conversions;

import com.mojang.serialization.Dynamic;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ForkJoinPool;
import lombok.extern.slf4j.Slf4j;
import net.azureaaron.legacyitemdfu.LegacyItemStackFixer;
import net.azureaaron.legacyitemdfu.TypeReferences;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;

/** Lazily decodes immutable NEU stack data after the client registries are available. */
@Slf4j
final class ProductStackResolver {
    private final ConversionIndexService service;
    private final IdentityScopedCache<String, ItemStackTemplate> templates = new IdentityScopedCache<>();

    ProductStackResolver(ConversionIndexService service) {
        this.service = service;
    }

    Optional<ItemStack> resolve(String productId) {
        if (productId == null || productId.isBlank()) {
            return Optional.empty();
        }

        var client = Minecraft.getInstance();
        if (client == null || client.level == null) {
            return Optional.empty();
        }
        var level = client.level;

        return this.resolveTemplate(this.service.currentIndex(), level.registryAccess(), productId)
            .map(ItemStackTemplate::create);
    }

    static void prewarmFixerAsync() {
        ForkJoinPool.commonPool().execute(() -> {
            try {
                LegacyItemStackFixer.getFixer();
            } catch (RuntimeException err) {
                log.warn("Failed to prewarm LegacyItemStackFixer", err);
            }
        });
    }

    void prewarmAsync(Iterable<String> productIds) {
        var level = Minecraft.getInstance().level;
        if (level == null) {
            return;
        }
        var uniqueIds = new LinkedHashSet<String>();
        for (var id : productIds) {
            if (id != null && !id.isBlank()) {
                uniqueIds.add(id);
            }
        }
        if (uniqueIds.isEmpty()) {
            return;
        }

        var index = this.service.currentIndex();
        var registryAccess = level.registryAccess();
        this.templates.bindScope(index, registryAccess);
        var ids = List.copyOf(uniqueIds);
        ForkJoinPool.commonPool().execute(() -> {
            try {
                var ops = RegistryOps.create(NbtOps.INSTANCE, registryAccess);
                for (var id : ids) {
                    if (!this.prewarmTemplate(index, registryAccess, ops, id)) {
                        return;
                    }
                }
            } catch (RuntimeException err) {
                log.warn("Failed to prewarm Bazaar product stacks", err);
            }
        });
    }

    private boolean prewarmTemplate(
        ConversionIndex index,
        RegistryAccess registryAccess,
        RegistryOps<Tag> ops,
        String productId
    ) {
        var stackData = index.productStackData(productId).filter(data -> ProductStackResolver.isCompatible(
            data,
            SharedConstants.getCurrentVersion().dataVersion().version()));
        var legacyStackData = index.legacyProductStackData(productId);
        if (stackData.isEmpty() && legacyStackData.isEmpty()) {
            return true;
        }

        return this.templates.prewarm(
            index,
            registryAccess,
            productId,
            () -> this.decode(
                productId,
                stackData,
                legacyStackData,
                ops));
    }

    private Optional<ItemStackTemplate> resolveTemplate(
        ConversionIndex index,
        RegistryAccess registryAccess,
        String productId
    ) {
        var stackData = index.productStackData(productId).filter(data -> ProductStackResolver.isCompatible(
            data,
            SharedConstants.getCurrentVersion().dataVersion().version()));
        var legacyStackData = index.legacyProductStackData(productId);
        if (stackData.isEmpty() && legacyStackData.isEmpty()) {
            return Optional.empty();
        }

        return this.templates.getOrResolve(
            index,
            registryAccess,
            productId,
            () -> this.decode(
                productId,
                stackData,
                legacyStackData,
                RegistryOps.create(NbtOps.INSTANCE, registryAccess)));
    }

    void clear() {
        var size = this.templates.clear();
        if (size > 0) {
            log.trace("Cleared product stack template cache with {} entries", size);
        }
    }

    static boolean isCompatible(ProductStackData stackData, int clientDataVersion) {
        return stackData.dataVersion() <= clientDataVersion;
    }

    private Optional<ItemStackTemplate> decode(
        String productId,
        Optional<ProductStackData> overlayData,
        Optional<LegacyProductStackData> legacyData,
        RegistryOps<Tag> registryOps
    ) {
        var baseStack = legacyData.flatMap(data -> this.decodeLegacy(productId, data, registryOps));
        var overlayStack = overlayData.flatMap(data -> this.decodeOverlay(productId, data, registryOps));
        if (baseStack.isPresent() && overlayStack.isPresent()) {
            var base = baseStack.orElseThrow();
            try {
                base.applyComponentsAndValidate(overlayStack.orElseThrow().getComponentsPatch());
            } catch (RuntimeException err) {
                log.warn("Failed to apply NEU stack overlay for product {}", productId, err);
            }
        }
        var template = baseStack.or(() -> overlayStack)
            .filter(stack -> !stack.isEmpty())
            .map(ItemStackTemplate::fromNonEmptyStack);
        var source = "compatible NEU overlay";
        if (baseStack.isPresent()) {
            source = overlayStack.isPresent()
                ? "legacy NEU data with compatible overlay"
                : "legacy NEU data";
        }
        var resolvedSource = source;
        template.ifPresent(_ -> log.debug(
            "Decoded product stack {} from {}",
            productId,
            resolvedSource));
        return template;
    }

    private Optional<ItemStack> decodeOverlay(
        String productId,
        ProductStackData stackData,
        RegistryOps<Tag> registryOps
    ) {
        try {
            var tag = TagParser.parseCompoundFully(stackData.stackSnbt());
            var stack = ItemStack.CODEC.parse(registryOps, tag).getOrThrow();
            return stack.isEmpty() ? Optional.empty() : Optional.of(stack);
        } catch (Exception err) {
            log.warn(
                "Failed to decode indexed product stack overlay {} from NEU data version {}",
                productId,
                stackData.dataVersion(),
                err);
            return Optional.empty();
        }
    }

    private Optional<ItemStack> decodeLegacy(
        String productId,
        LegacyProductStackData stackData,
        RegistryOps<Tag> registryOps
    ) {
        try {
            var item = new CompoundTag();
            item.put("tag", LegacyNbtParser.parse(stackData.nbtTag()));
            item.putString("id", stackData.itemId());
            item.putShort("Damage", (short) stackData.damage());
            item.putInt("Count", 1);

            var fixed = LegacyItemStackFixer.getFixer().update(
                TypeReferences.LEGACY_ITEM_STACK,
                new Dynamic<Tag>(registryOps, item),
                LegacyItemStackFixer.getFirstVersion(),
                LegacyItemStackFixer.getLatestVersion());
            var stack = LegacyStackNormalizer.normalize(ItemStack.CODEC.parse(fixed).getOrThrow());
            return stack.isEmpty() ? Optional.empty() : Optional.of(stack);
        } catch (Exception err) {
            log.warn("Failed to decode legacy NEU product stack {}", productId, err);
            return Optional.empty();
        }
    }
}
