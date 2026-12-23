package com.github.lutzluca.btrbz.core.orderactions;

import com.github.lutzluca.btrbz.core.config.ConfigUi;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.BtrBz;
import com.github.lutzluca.btrbz.core.config.ConfigStore;
import com.github.lutzluca.btrbz.core.config.ConfigImages;
import com.github.lutzluca.btrbz.core.config.OptionGrouping;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.OrderModels.OrderInfo;
import com.github.lutzluca.btrbz.data.OrderModels.OrderType;
import com.github.lutzluca.btrbz.data.ProductIdentity;
import com.github.lutzluca.btrbz.mixin.AbstractContainerScreenAccessor;
import com.github.lutzluca.btrbz.utils.GameUtils;
import com.github.lutzluca.btrbz.screen.ScreenTracker;
import com.github.lutzluca.btrbz.screen.ScreenTracker.BazaarMenuType;
import com.github.lutzluca.btrbz.screen.slot.SlotClickContext;
import com.github.lutzluca.btrbz.screen.slot.SlotClickResult;
import com.github.lutzluca.btrbz.screen.slot.SlotHook;
import com.github.lutzluca.btrbz.screen.slot.SlotHookRegistry;
import com.github.lutzluca.btrbz.screen.slot.SlotRenderContext;
import com.github.lutzluca.btrbz.screen.slot.SlotView;
import dev.isxander.yacl3.api.Option;
import dev.isxander.yacl3.api.OptionGroup;
import dev.isxander.yacl3.api.controller.EnumControllerBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;
import lombok.extern.slf4j.Slf4j;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

@Slf4j
public class BazaarOrderActions {
    public static final int CANCEL_ORDER_SLOT = 11;
    public static final int CANCEL_OFFER_SLOT = 13;

    private final BazaarData bazaarData;
    private final Supplier<OrderActionsConfig> config;
    private final BooleanSupplier isRunning;

    private boolean shouldReopenBazaar = false;
    private @Nullable Integer remainingOrderAmount = null;

    @Nullable
    private CancelledOrderContext activeBuyOrderContext = null;
    @Nullable
    private CancelledOrderContext lastCancelledBuyOrder = null;

    private boolean hideCancelledOrderButton = false;

    public BazaarOrderActions(BazaarData bazaarData) {
        this(bazaarData, () -> ConfigStore.get().config().orderActions, BtrBz::isRunning, true);
    }

    BazaarOrderActions(
        BazaarData bazaarData,
        Supplier<OrderActionsConfig> config,
        BooleanSupplier isRunning,
        boolean registerHooks
    ) {
        this.bazaarData = bazaarData;
        this.config = config;
        this.isRunning = isRunning;
        if (registerHooks) {
            this.registerCloseHandlers();
            this.registerSlotHooks();
            this.registerTooltipCallback();
        }
    }

    public record CancelledOrderContext(ItemStack productItem, ProductIdentity product) {
        public CancelledOrderContext {
            productItem = productItem.copy();
        }

        @Override
        public ItemStack productItem() {
            return this.productItem.copy();
        }

        public static CancelledOrderContext buildDisplayContext(
            ItemStack originalItem,
            ProductIdentity product,
            BazaarData bazaarData
        ) {
            var display = bazaarData.productStack(product).orElseGet(() -> {
                var fallback = new ItemStack(originalItem.getItem());

                fallback.set(DataComponents.ITEM_MODEL, originalItem.get(DataComponents.ITEM_MODEL));
                fallback.set(DataComponents.CUSTOM_MODEL_DATA, originalItem.get(DataComponents.CUSTOM_MODEL_DATA));
                fallback.set(DataComponents.PROFILE, originalItem.get(DataComponents.PROFILE));
                fallback.set(DataComponents.DYED_COLOR, originalItem.get(DataComponents.DYED_COLOR));
                fallback.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, originalItem.hasFoil());
                return fallback;
            });

            display.setCount(1);
            return new CancelledOrderContext(display, product);
        }

        public ItemStack displayItem() {
            var display = this.productItem.copy();
            display.set(
                DataComponents.CUSTOM_NAME,
                Component.literal("Reopen: ")
                    .withStyle(UiStyles.action().withItalic(false))
                    .append(
                        Component.empty()
                            .withStyle(UiStyles.primary().withItalic(false))
                            .append(UiStyles.productName(this.product.visualName()))));

            var loreLines = new ArrayList<Component>();
            loreLines.add(Component.empty());
            loreLines.add(
                Component.literal("Click to reopen this product's Bazaar page")
                    .withStyle(UiStyles.label())
                    .withStyle(style -> style.withItalic(false)));
            display.set(DataComponents.LORE, new ItemLore(loreLines));

            return display;
        }
    }

    private void registerSlotHooks() {
        SlotHookRegistry.register(new CancelOrderHook());
        SlotHookRegistry.register(new ReopenOrderHook());
    }

    private void registerCloseHandlers() {
        ScreenTracker.registerOnClose(
            info -> info.inMenu(
                BazaarMenuType.SellOfferConfirmation,
                BazaarMenuType.BuyOrderConfirmation),
            info -> {
                if (BtrBz.isRunning() && ConfigStore.get().config().orderActions.reopenBazaar
                    && BazaarOrderActions.this.shouldReopenBazaar) {
                    GameUtils.runCommand("bz");
                }
                BazaarOrderActions.this.shouldReopenBazaar = false;
            });

        ScreenTracker.registerOnClose(
            info -> info.inMenu(BazaarMenuType.OrderOptions),
            _ -> {
                BazaarOrderActions.this.remainingOrderAmount = null;
                BazaarOrderActions.this.activeBuyOrderContext = null;
            });
    }

    private void registerReopenCloseHandler() {
        ScreenTracker.registerOnClose(
            info -> info.inMenu(BazaarMenuType.Orders),
            info -> BazaarOrderActions.this.hideCancelledOrderButton = true);
    }

    private void registerTooltipCallback() {
        ItemTooltipCallback.EVENT.register((stack, ctx, type, lines) -> {
            if (!BtrBz.isRunning()) {
                return;
            }
            var cfg = ConfigStore.get().config().orderActions;
            if (!cfg.enabled || !cfg.copyRemaining || BazaarOrderActions.this.remainingOrderAmount == null) {
                return;
            }

            var screenInfo = ScreenTracker.get().getCurrInfo();
            if (!screenInfo.inMenu(BazaarMenuType.OrderOptions)) {
                return;
            }

            var isCancelOrderSlot = screenInfo.getGenericContainerScreen()
                .map(screen -> screen instanceof AbstractContainerScreenAccessor accessor
                    ? accessor.getHoveredSlot() : null)
                .filter(BazaarOrderActions.this::isCancelOrderSlot)
                .isPresent();

            if (!isCancelOrderSlot) {
                return;
            }

            lines.add(Component.empty());
            lines.add(Component.literal("[BtrBz]").withStyle(UiStyles.modLabel()));
            var modifier = cfg.copyRemainingModifier;
            var keyName = switch (modifier) {
                case Ctrl -> "Ctrl";
                case Alt -> "Alt";
                case None -> null;
            };

            var hint = keyName != null
                ? String.format("Hold %s to copy the remaining amount.", keyName)
                : "Copies the remaining amount.";

            lines.add(Component.literal(hint).withStyle(UiStyles.label()));
        });
    }

    public void observeAcceptedOrderClick(OrderInfo info, ItemStack slotItem) {
        if (!this.config.get().enabled) {
            return;
        }

        this.activeBuyOrderContext = null;
        this.remainingOrderAmount = null;

        if (info.hasUnclaimed()) {
            log.warn("Order has unclaimed items or proceeds, resetting state");
            return;
        }

        this.captureRemainingAmount(info);

        if (info.type() == OrderType.Buy) {
            this.activeBuyOrderContext = CancelledOrderContext.buildDisplayContext(slotItem, info.product(),
                this.bazaarData);
            log.debug(
                "Set active order context for transition: productName='{}'",
                this.activeBuyOrderContext.product().strippedName());
        }
    }

    private void captureRemainingAmount(OrderInfo info) {
        this.remainingOrderAmount = info.volume() - info.filledAmountSnapshot();
        log.debug(
            "Setting remainingOrderAmount to {} from order info {}",
            this.remainingOrderAmount,
            info);
    }

    public void setReopenBazaar() {
        this.shouldReopenBazaar = this.isRunning.getAsBoolean();
    }

    boolean shouldReopenBazaar() {
        return this.shouldReopenBazaar;
    }

    @Nullable
    Integer remainingOrderAmount() {
        return this.remainingOrderAmount;
    }

    public void cancelPendingActions() {
        this.shouldReopenBazaar = false;
    }

    public void resetSession() {
        this.cancelPendingActions();
        this.remainingOrderAmount = null;
        this.activeBuyOrderContext = null;
        this.lastCancelledBuyOrder = null;
        this.hideCancelledOrderButton = false;
    }

    private int getReopenTargetSlotIdx(SlotView slot) {
        return slot.getCurrInfo()
            .getGenericContainerScreen()
            .map(gcs -> gcs.getMenu().getContainer().getContainerSize() - 6)
            .orElse(-1);
    }

    private boolean isCancelOrderSlot(@Nullable Slot slot) {
        return slot != null
            && (slot.getContainerSlot() == CANCEL_ORDER_SLOT || slot.getContainerSlot() == CANCEL_OFFER_SLOT)
            && slot
                .getItem()
                .getHoverName()
                .getString()
                .equals("Cancel Order");
    }

    public final class CancelOrderHook implements SlotHook {

        private CancelOrderHook() {}

        @Override
        public boolean requiresMarketData() {
            return false;
        }

        @Override
        public boolean matches(SlotView view) {
            var cfg = ConfigStore.get().config().orderActions;
            return cfg.enabled
                && !view.playerInventorySlot()
                && view.getCurrInfo().inMenu(BazaarMenuType.OrderOptions)
                && view.getPrevInfo().inMenu(BazaarMenuType.Orders)
                && BazaarOrderActions.this.isCancelOrderSlot(view.getSlot());
        }

        @Override
        public SlotClickResult onClick(SlotClickContext ctx) {
            if (BazaarOrderActions.this.activeBuyOrderContext != null) {
                BazaarOrderActions.this.lastCancelledBuyOrder = BazaarOrderActions.this.activeBuyOrderContext;
                BazaarOrderActions.this.hideCancelledOrderButton = false;
                log.debug(
                    "Cancelled buy order for productName='{}', setting as last cancelled buy order",
                    BazaarOrderActions.this.lastCancelledBuyOrder.product().strippedName());
            }
            BazaarOrderActions.this.activeBuyOrderContext = null;

            var cfg = ConfigStore.get().config().orderActions;
            if (cfg.copyRemaining && cfg.copyRemainingModifier.isDown()
                && BazaarOrderActions.this.remainingOrderAmount != null) {
                log.debug("Copying remaining order amount '{}' to clipboard",
                    BazaarOrderActions.this.remainingOrderAmount);
                GameUtils.copyToClipboard(BazaarOrderActions.this.remainingOrderAmount);
                BazaarOrderActions.this.remainingOrderAmount = null;
            }

            return SlotClickResult.Pass;
        }
    }

    public final class ReopenOrderHook implements SlotHook {

        private ReopenOrderHook() {
            BazaarOrderActions.this.registerReopenCloseHandler();
        }

        @Override
        public boolean requiresMarketData() {
            return false;
        }

        @Override
        public Set<BazaarMenuType> displayMenus() {
            return Set.of(BazaarMenuType.Orders);
        }

        @Override
        public boolean matches(SlotView view) {
            var cfg = ConfigStore.get().config().orderActions;

            return cfg.enabled
                && cfg.reopenLastBuyOrderEnabled
                && (!cfg.clearOnClose || !BazaarOrderActions.this.hideCancelledOrderButton)
                && BazaarOrderActions.this.lastCancelledBuyOrder != null
                && !view.playerInventorySlot()
                && view.getCurrInfo().inMenu(BazaarMenuType.Orders)
                && view.slotIdx() == BazaarOrderActions.this.getReopenTargetSlotIdx(view);
        }

        @Override
        public ItemStack createDisplayStack(SlotRenderContext ctx) {
            return BazaarOrderActions.this.lastCancelledBuyOrder.displayItem();
        }

        @Override
        public SlotClickResult onClick(SlotClickContext ctx) {
            log.debug("Reopening bazaar page for product '{}'",
                BazaarOrderActions.this.lastCancelledBuyOrder.product().strippedName());
            GameUtils.runCommand("bz " + BazaarOrderActions.this.lastCancelledBuyOrder.product().strippedName());
            return SlotClickResult.Consume;
        }
    }

    public static class OrderActionsConfig {

        public boolean enabled = true;
        public boolean copyRemaining = true;
        public Modifier copyRemainingModifier = Modifier.Ctrl;
        public boolean reopenBazaar = false;
        public boolean reopenLastBuyOrderEnabled = true;
        public boolean clearOnClose = true;

        public enum Modifier {
            None,
            Ctrl,
            Alt;

            public static EnumControllerBuilder<Modifier> controller(Option<Modifier> option) {
                return EnumControllerBuilder
                    .create(option)
                    .enumClass(Modifier.class)
                    .formatValue(modifier -> switch (modifier) {
                        case None -> Component.literal("None");
                        case Ctrl -> Component.literal("Ctrl");
                        case Alt -> Component.literal("Alt");
                    });
            }

            public boolean isDown() {
                var mc = Minecraft.getInstance();
                return switch (this) {
                    case None -> true;
                    case Ctrl -> mc.hasControlDown();
                    case Alt -> mc.hasAltDown();
                };
            }
        }

        public Option.Builder<Boolean> createReopenBazaarOption() {
            return Option
                .<Boolean>createBuilder()
                .name(Component.literal("Return to Bazaar After Placing an Order"))
                .binding(false, () -> this.reopenBazaar, val -> this.reopenBazaar = val)
                .description(ConfigUi.createDescription(() -> ConfigUi.paragraphs(
                    Component
                        .literal("Run ")
                        .append(ConfigUi.command("/bz"))
                        .append(Component.literal(" after placing a buy order or sell offer.")),
                    ConfigUi.note(
                        "The menu may briefly close and unlock the mouse while the server reopens it."))))
                .controller(ConfigUi::createBooleanController);
        }

        public Option.Builder<Boolean> createCopyRemainingOption() {
            return Option
                .<Boolean>createBuilder()
                .name(Component.literal("Copy Remaining Amount"))
                .binding(true, () -> this.copyRemaining, enabled -> this.copyRemaining = enabled)
                .description(ConfigUi.createDescription(
                    "Copy the unfilled amount when cancelling a buy order or sell offer, "
                        + "ready to paste into the next order."))
                .controller(ConfigUi::createBooleanController);
        }

        public Option.Builder<Modifier> createCopyRemainingModifierOption() {
            return Option
                .<Modifier>createBuilder()
                .name(Component.literal("Copy Amount Modifier"))
                .binding(
                    Modifier.Ctrl,
                    () -> this.copyRemainingModifier != null ? this.copyRemainingModifier : Modifier.Ctrl,
                    val -> this.copyRemainingModifier = val)
                .description(ConfigUi.createDescription(() -> ConfigUi.paragraphs(
                    ConfigUi.text(
                        "Hold this key while cancelling a buy order or sell offer to copy its unfilled amount."),
                    ConfigUi.requires("Copy Remaining Amount"))))
                .controller(Modifier::controller);
        }

        public Option.Builder<Boolean> createEnabledOption() {
            return Option
                .<Boolean>createBuilder()
                .name(Component.literal("Enable Cancelled Order Actions"))
                .binding(true, () -> this.enabled, enabled -> this.enabled = enabled)
                .description(ConfigUi.createDescription(
                    "Enable shortcuts for cancelled buy orders and sell offers."))
                .controller(ConfigUi::createBooleanController);
        }

        public Option.Builder<Boolean> createReopenLastBuyOrderEnabledOption() {
            return Option
                .<Boolean>createBuilder()
                .name(Component.literal("Reopen Last Cancelled Buy Order"))
                .binding(true, () -> this.reopenLastBuyOrderEnabled, val -> this.reopenLastBuyOrderEnabled = val)
                .description(ConfigUi.createDescription(
                    "Show a shortcut on the Bazaar Orders page to reopen the product page of the last "
                        + "cancelled buy order."))
                .controller(ConfigUi::createBooleanController);
        }

        public Option.Builder<Boolean> createClearOnCloseOption() {
            return Option
                .<Boolean>createBuilder()
                .name(Component.literal("Hide Button After Closing Orders"))
                .binding(true, () -> this.clearOnClose, val -> this.clearOnClose = val)
                .description(ConfigUi.createDescription(() -> ConfigUi.paragraphs(
                    ConfigUi.text(
                        "Hide the reopen button when you leave the Bazaar Orders page. It returns after another "
                            + "buy order is cancelled."),
                    ConfigUi.requires("Reopen Last Cancelled Buy Order"))))
                .controller(ConfigUi::createBooleanController);
        }

        public List<OptionGroup> createGroups() {
            var copyGroup = new OptionGrouping(this.createCopyRemainingOption())
                .addOptions(this.createCopyRemainingModifierOption());

            var reopenGroup = new OptionGrouping(this.createReopenLastBuyOrderEnabledOption())
                .addOptions(this.createClearOnCloseOption());

            var rootGroup = new OptionGrouping(this.createEnabledOption())
                .addSubgroups(copyGroup, reopenGroup);

            return List.of(
                OptionGroup
                    .createBuilder()
                    .name(Component.literal("After Placing an Order"))
                    .description(ConfigUi.createDescription(
                        "Configure what happens after placing a buy order or sell offer."))
                    .options(List.of(this.createReopenBazaarOption().build()))
                    .collapsed(true)
                    .build(),
                OptionGroup
                    .createBuilder()
                    .name(Component.literal("Cancelled Order Actions"))
                    .description(ConfigUi.createDescription(
                        "Copy the remaining amount or reopen the product page of the last cancelled buy order.",
                        ConfigImages.ReopenLastOrder))
                    .options(rootGroup.build())
                    .collapsed(true)
                    .build());
        }
    }
}
