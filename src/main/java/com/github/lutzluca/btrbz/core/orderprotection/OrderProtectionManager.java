package com.github.lutzluca.btrbz.core.orderprotection;

import com.github.lutzluca.btrbz.core.appearance.UiColor;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.BtrBz;
import com.github.lutzluca.btrbz.core.config.ConfigStore;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.BazaarData.MarketPrices;
import com.github.lutzluca.btrbz.data.OrderInfoParser;
import com.github.lutzluca.btrbz.data.OrderModels.OrderType;
import com.github.lutzluca.btrbz.data.OrderModels.OutstandingOrderInfo;
import com.github.lutzluca.btrbz.data.ProductIdentity;
import com.github.lutzluca.btrbz.utils.GameUtils;
import com.github.lutzluca.btrbz.utils.Notifier;
import com.github.lutzluca.btrbz.screen.ScreenTracker.BazaarMenuType;
import com.github.lutzluca.btrbz.utils.SoundUtil;
import com.github.lutzluca.btrbz.utils.Utils;
import com.github.lutzluca.btrbz.screen.slot.SlotClickContext;
import com.github.lutzluca.btrbz.screen.slot.SlotClickResult;
import com.github.lutzluca.btrbz.screen.slot.SlotHook;
import com.github.lutzluca.btrbz.screen.slot.SlotHookRegistry;
import com.github.lutzluca.btrbz.screen.slot.SlotRenderContext;
import com.github.lutzluca.btrbz.screen.slot.SlotView;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.BiConsumer;
import lombok.extern.slf4j.Slf4j;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import org.apache.commons.lang3.tuple.Pair;
import org.jetbrains.annotations.Nullable;

@Slf4j
public class OrderProtectionManager {

    private static final int CONFIRMATION_SLOT_INDEX = 13;
    private static final String VALIDATION_FAILURE_REASON = "Could not validate this order.";
    private static final String VALIDATION_UNAVAILABLE_REASON = "Order validation unavailable.";
    private static final BazaarMenuType[] CONFIRMATION_MENUS = {
        BazaarMenuType.BuyOrderConfirmation,
        BazaarMenuType.SellOfferConfirmation
    };

    private final BazaarData bazaarData;
    private final WeakHashMap<ItemStack, PendingOrderData> validationCache = new WeakHashMap<>();
    private final WeakHashMap<ItemStack, ValidationResult> validationFailureCache = new WeakHashMap<>();
    private boolean hasValidationSettings;
    private boolean cachedEnabled;
    private boolean cachedBlockPercentage;
    private boolean cachedBlockOpposing;
    private double cachedMaxBuyPercentage;
    private double cachedMaxSellPercentage;

    private @Nullable BiConsumer<ItemStack, Optional<PendingOrderData>> setOrderCallback = null;

    public OrderProtectionManager(BazaarData bazaarData) {
        this.bazaarData = bazaarData;
        this.bazaarData.addListener(_ -> this.clearValidationCache());
        this.bazaarData.addIndexChangeListener(this::clearValidationCache);
        SlotHookRegistry.register(new ConfirmationHook());

        ItemTooltipCallback.EVENT.register((stack, ctx, type, lines) -> {
            if (!BtrBz.isActive()) {
                return;
            }
            if (!ConfigStore.get().config().orderProtection.enabled) {
                return;
            }

            var validation = this.getValidationResult(stack).orElse(null);
            if (validation == null) {
                return;
            }

            boolean blocked = validation.protect();
            boolean ctrlHeld = Minecraft.getInstance().hasControlDown();

            lines.add(Component.empty());

            if (!blocked) {
                lines.add(Component
                    .literal("✓ ")
                    .withStyle(UiStyles.color(UiColor.Success))
                    .append(Component.literal("Order Protection: ").withStyle(UiStyles.label()))
                    .append(Component.literal("Safe").withStyle(UiStyles.color(UiColor.Success))));
                return;
            }

            if (ctrlHeld) {
                lines.add(Component
                    .literal("⚠ ")
                    .withStyle(UiStyles.color(UiColor.Warning))
                    .append(Component.literal("Order Protection: ").withStyle(UiStyles.label()))
                    .append(Component.literal("Overridden").withStyle(UiStyles.color(UiColor.Warning))));

                appendReasonLines(lines, validation);

                lines.add(Component
                    .literal("Release Ctrl to cancel override")
                    .withStyle(UiStyles.muted().withItalic(true)));
                return;
            }

            lines.add(Component
                .literal("✗ ")
                .withStyle(UiStyles.color(UiColor.Error))
                .append(Component.literal("Order Protection: ").withStyle(UiStyles.label()))
                .append(Component.literal("Blocked").withStyle(UiStyles.color(UiColor.Error))));

            appendReasonLines(lines, validation);

            lines.add(Component.literal("Hold Ctrl to override").withStyle(UiStyles.muted()));
        });
    }

    public void onSetOrder(BiConsumer<ItemStack, Optional<PendingOrderData>> cb) {
        this.setOrderCallback = cb;
    }

    private static void appendReasonLines(List<Component> lines, ValidationResult validation) {
        lines.add(Component.literal("Reason:").withStyle(UiStyles.label()));
        for (var reason : validation.reasonLines()) {
            lines.add(Component.literal("  ").append(reason).withStyle(UiStyles.color(UiColor.Warning)));
        }
    }

    private void clearValidationCache() {
        this.validationCache.clear();
        this.validationFailureCache.clear();
    }

    private void invalidateChangedSettings() {
        var cfg = ConfigStore.get().config().orderProtection;
        if (!this.hasValidationSettings
            || this.cachedEnabled != cfg.enabled
            || this.cachedBlockPercentage != cfg.blockUndercutPercentage
            || this.cachedBlockOpposing != cfg.blockUndercutOfOpposing
            || Double.compare(this.cachedMaxBuyPercentage, cfg.maxBuyOrderUndercut) != 0
            || Double.compare(this.cachedMaxSellPercentage, cfg.maxSellOfferUndercut) != 0) {
            this.clearValidationCache();
            this.hasValidationSettings = true;
            this.cachedEnabled = cfg.enabled;
            this.cachedBlockPercentage = cfg.blockUndercutPercentage;
            this.cachedBlockOpposing = cfg.blockUndercutOfOpposing;
            this.cachedMaxBuyPercentage = cfg.maxBuyOrderUndercut;
            this.cachedMaxSellPercentage = cfg.maxSellOfferUndercut;
        }
    }

    private Optional<ValidationResult> getValidationResult(ItemStack stack) {
        if (this.validationCache.isEmpty() && this.validationFailureCache.isEmpty()) {
            return Optional.empty();
        }
        this.invalidateChangedSettings();
        var pending = this.validationCache.get(stack);
        if (pending != null) {
            return Optional.of(pending.validationResult());
        }
        return Optional.ofNullable(this.validationFailureCache.get(stack));
    }

    private void dispatchSetOrder(ItemStack stack, Optional<PendingOrderData> data) {
        if (this.setOrderCallback != null) {
            this.setOrderCallback.accept(stack, data);
        }
    }

    /** Called once only after all market hooks allow the vanilla click to proceed. */
    public void observeAcceptedConfirmation(SlotClickContext ctx) {
        var view = ctx.view();
        if (view.playerInventorySlot() || view.slotIdx() != CONFIRMATION_SLOT_INDEX
            || !view.getCurrInfo().inMenu(CONFIRMATION_MENUS)) {
            return;
        }
        var pending = BtrBz.isActive() ? this.validationCache.get(view.getRawStack()) : null;
        this.dispatchSetOrder(view.getRawStack(), Optional.ofNullable(pending));
    }

    private void validateConfirmationStack(ItemStack rawStack) {
        this.invalidateChangedSettings();
        if (rawStack.isEmpty()) {
            return;
        }

        if (this.validationCache.containsKey(rawStack) || this.validationFailureCache.containsKey(rawStack)) {
            return;
        }

        if (GameUtils.getLoreComponents(rawStack).isEmpty()) {
            return;
        }

        OrderInfoParser
            .parseSetOrderItem(rawStack, this.bazaarData)
            .map(orderInfo -> OrderValidator.validate(
                orderInfo,
                this.bazaarData,
                ConfigStore.get().config().orderProtection))
            .onSuccess(pendingOrder -> {
                this.validationCache.put(rawStack, pendingOrder);
                this.validationFailureCache.remove(rawStack);

                log.trace(
                    "Validated: {} - {}",
                    pendingOrder.orderInfo().product().bazaarProductId()
                        .orElse(pendingOrder.orderInfo().productName()),
                    pendingOrder.validationResult().protect() ? "BLOCKED" : "ALLOWED");
            })
            .onFailure(err -> {
                this.validationCache.remove(rawStack);
                this.validationFailureCache.put(
                    rawStack,
                    new ValidationUnavailable(VALIDATION_FAILURE_REASON));
                log.warn(
                    "Failed to parse or validate confirmation item '{}'",
                    rawStack.getHoverName().getString(),
                    err);
            });
    }

    public Optional<Pair<ValidationResult, Boolean>> getVisualOrderInfo(ItemStack stack) {
        if (!ConfigStore.get().config().orderProtection.enabled) {
            return Optional.empty();
        }

        return this.getValidationResult(stack)
            .map(data -> Pair.of(data, data.protect() && Minecraft.getInstance().hasControlDown()));
    }

    public final class ConfirmationHook implements SlotHook {

        private ConfirmationHook() {}

        @Override
        public Set<BazaarMenuType> displayMenus() {
            return Set.of(CONFIRMATION_MENUS);
        }

        @Override
        public int displaySlotIndex() {
            return CONFIRMATION_SLOT_INDEX;
        }

        @Override
        public boolean matches(SlotView view) {
            return !view.playerInventorySlot()
                && view.slotIdx() == CONFIRMATION_SLOT_INDEX
                && view.getCurrInfo().inMenu(CONFIRMATION_MENUS);
        }

        @Override
        public ItemStack createDisplayStack(SlotRenderContext ctx) {
            if (ConfigStore.get().config().orderProtection.enabled) {
                OrderProtectionManager.this.validateConfirmationStack(ctx.view().getRawStack());
            }

            return ctx.view().getRawStack();
        }

        @Override
        public SlotClickResult onClick(SlotClickContext ctx) {
            var stack = ctx.view().getRawStack();
            var cfg = ConfigStore.get().config().orderProtection;

            // The server does not update the screen, re-check the latest market snapshot on
            // the final click for the best available estimate.
            OrderProtectionManager.this.validationCache.remove(stack);
            OrderProtectionManager.this.validationFailureCache.remove(stack);
            OrderProtectionManager.this.validateConfirmationStack(stack);

            var validation = OrderProtectionManager.this.getValidationResult(stack)
                .orElseGet(() -> {
                    log.warn("No cached validation for confirmation item");
                    return new ValidationUnavailable(VALIDATION_UNAVAILABLE_REASON);
                });

            if (BtrBz.isActive() && cfg.enabled && validation.protect() && !ctx.modifiers().controlDown()) {
                if (cfg.showChatMessage) {
                    Notifier.sendBlockedOrderMessage(validation);
                }
                SoundUtil.playSoundIf(cfg.soundOnBlocked, SoundEvents.VILLAGER_NO, 0.6f, 1);
                return SlotClickResult.Consume;
            }

            return SlotClickResult.Pass;
        }
    }

    public record PendingOrderData(
        OutstandingOrderInfo orderInfo, ValidationResult validationResult
    ) {}

    static final class OrderValidator {

        public static PendingOrderData validate(
            OutstandingOrderInfo info,
            BazaarData bazaarData,
            OrderProtectionConfig cfg
        ) {
            if (!cfg.enabled || (!cfg.blockUndercutPercentage && !cfg.blockUndercutOfOpposing)) {
                return new PendingOrderData(info, new Allowed());
            }

            var market = bazaarData.currentSnapshot();
            if (!market.available()) {
                return new PendingOrderData(info, new ValidationUnavailable("Bazaar prices are unavailable."));
            }

            var product = bazaarData.resolveIndexedProduct(info.product());
            if (product.isEmpty()) {
                log.warn("Order protection blocked unresolved product '{}'", info.productName());
                return new PendingOrderData(
                    info,
                    new ValidationUnavailable("Unknown or unresolved product: " + info.productName()));
            }

            var identity = ProductIdentity.fromIndex(product.get());
            if (!market.contains(identity)) {
                return new PendingOrderData(
                    info,
                    new ValidationUnavailable("Product is missing from Bazaar market data: " + info.productName()));
            }

            var prices = market.getMarketPrices(identity);
            var validationResult = validateOrder(info, prices, cfg);
            return new PendingOrderData(info, validationResult);
        }

        static ValidationResult validateOrder(
            OutstandingOrderInfo info,
            MarketPrices prices,
            OrderProtectionConfig cfg
        ) {
            var proposedTicks = priceTicks(info.pricePerUnit());
            var opposingPrice = info.type() == OrderType.Buy
                ? prices.lowestSellOfferPrice()
                : prices.highestBuyOrderPrice();
            if (cfg.blockUndercutOfOpposing && opposingPrice.isPresent()) {
                int comparison = proposedTicks.compareTo(priceTicks(opposingPrice.get()));
                boolean crossesSpread = info.type() == OrderType.Buy ? comparison >= 0 : comparison <= 0;
                if (crossesSpread) {
                    return new SpreadCrossing(info.type(), info.pricePerUnit(), opposingPrice.get());
                }
            }

            var referencePrice = info.type() == OrderType.Buy
                ? prices.highestBuyOrderPrice()
                : prices.lowestSellOfferPrice();
            if (cfg.blockUndercutPercentage && referencePrice.isPresent()) {
                var referenceTicks = priceTicks(referencePrice.get());
                var improvementTicks = info.type() == OrderType.Buy
                    ? proposedTicks.subtract(referenceTicks)
                    : referenceTicks.subtract(proposedTicks);
                // Whole 0.1-coin ticks avoid classifying binary rounding noise as a larger
                // improvement.
                if (improvementTicks.compareTo(BigDecimal.ONE) <= 0) {
                    return new Allowed();
                }

                double percentageLimit = info.type() == OrderType.Buy
                    ? cfg.maxBuyOrderUndercut
                    : cfg.maxSellOfferUndercut;
                if (improvementTicks.multiply(BigDecimal.valueOf(100))
                    .compareTo(referenceTicks.multiply(BigDecimal.valueOf(percentageLimit))) >= 0) {
                    return new PercentageExceeded(
                        info.type(), info.pricePerUnit(), referencePrice.get(), percentageLimit);
                }
            }

            return new Allowed();
        }

        private static BigDecimal priceTicks(double price) {
            return BigDecimal.valueOf(price).movePointRight(1).setScale(0, RoundingMode.HALF_UP);
        }
    }

    public sealed interface ValidationResult
        permits Allowed, SpreadCrossing, PercentageExceeded, ValidationUnavailable {

        default boolean protect() {
            return !(this instanceof Allowed);
        }

        List<Component> reasonLines();
    }

    record Allowed() implements ValidationResult {

        @Override
        public List<Component> reasonLines() {
            return List.of();
        }
    }

    record SpreadCrossing(OrderType type, double proposedPrice, double opposingPrice) implements ValidationResult {

        @Override
        public List<Component> reasonLines() {
            var orderName = this.type == OrderType.Buy ? "Buy Order" : "Sell Offer";
            var comparison = this.type == OrderType.Buy ? "at or above" : "at or below";
            var instantTrade = this.type == OrderType.Buy ? "insta buy" : "insta sell";
            return List.of(
                Component.literal(String.format(
                    "Your %s price of %s coins is %s",
                    orderName, Utils.formatDecimal(this.proposedPrice, 1, true), comparison)),
                Component.literal(String.format(
                    "the %s price of %s coins.", instantTrade,
                    Utils.formatDecimal(this.opposingPrice, 1, true))));
        }
    }

    record PercentageExceeded(
        OrderType type, double proposedPrice, double referencePrice, double limitPercentage
    )
        implements ValidationResult {

        @Override
        public List<Component> reasonLines() {
            double improvement = this.type == OrderType.Buy
                ? this.proposedPrice - this.referencePrice
                : this.referencePrice - this.proposedPrice;
            var change = this.type == OrderType.Buy
                ? "Increases the best buy-order price"
                : "Reduces the best sell-offer price";

            return List.of(Component.literal(String.format(
                "%s by %s%% (limit %s%%).",
                change,
                Utils.formatDecimal(improvement / this.referencePrice * 100, 1, true),
                Utils.formatDecimal(this.limitPercentage, 1, true))));
        }
    }

    record ValidationUnavailable(String reason) implements ValidationResult {

        @Override
        public List<Component> reasonLines() {
            return List.of(Component.literal(this.reason));
        }
    }

}
