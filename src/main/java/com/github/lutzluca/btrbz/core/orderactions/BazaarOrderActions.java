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
import com.github.lutzluca.btrbz.screen.slot.DisplaySlotHook;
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
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;
import lombok.extern.slf4j.Slf4j;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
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

    private final Supplier<OrderActionsConfig> config;
    private final BooleanSupplier isRunning;
    private final BooleanSupplier remoteBazaarAccess;
    private final BiFunction<ItemStack, ProductIdentity, CancelledOrderContext> contextFactory;

    private boolean pendingReopen;
    private OrderOptionsContext orderOptionsContext = OrderOptionsContext.None.INSTANCE;
    private ReopenShortcut reopenShortcut = ReopenShortcut.None.INSTANCE;

    public BazaarOrderActions(BazaarData bazaarData) {
        this(bazaarData, () -> true);
    }

    public BazaarOrderActions(BazaarData bazaarData, BooleanSupplier remoteBazaarAccess) {
        this(
            () -> ConfigStore.get().config().orderActions,
            BtrBz::isRunning,
            remoteBazaarAccess,
            (stack, product) -> CancelledOrderContext.buildDisplayContext(stack, product, bazaarData),
            true);
    }

    BazaarOrderActions(
        Supplier<OrderActionsConfig> config,
        BooleanSupplier isRunning,
        BiFunction<ItemStack, ProductIdentity, CancelledOrderContext> contextFactory,
        boolean registerHooks
    ) {
        this(config, isRunning, () -> true, contextFactory, registerHooks);
    }

    BazaarOrderActions(
        Supplier<OrderActionsConfig> config,
        BooleanSupplier isRunning,
        BooleanSupplier remoteBazaarAccess,
        BiFunction<ItemStack, ProductIdentity, CancelledOrderContext> contextFactory,
        boolean registerHooks
    ) {
        this.config = config;
        this.isRunning = isRunning;
        this.remoteBazaarAccess = remoteBazaarAccess;
        this.contextFactory = contextFactory;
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
            info -> info.inMenu(BazaarMenuType.BuyOrderConfirmation, BazaarMenuType.SellOfferConfirmation),
            _ -> {
                if (this.consumePendingReopen()) {
                    GameUtils.runCommand("bz");
                }
            });

        ScreenTracker.registerOnClose(
            info -> info.inMenu(BazaarMenuType.OrderOptions),
            _ -> this.onOrderOptionsClosed());

        ScreenTracker.registerOnClose(
            info -> info.inMenu(BazaarMenuType.Orders),
            _ -> this.onOrdersClosed());
    }

    private void registerTooltipCallback() {
        ItemTooltipCallback.EVENT.register((stack, ctx, type, lines) -> {
            if (!this.isRunning.getAsBoolean()) {
                return;
            }
            var cfg = this.config.get();
            if (!cfg.enabled || !cfg.copyRemaining || this.remainingOrderAmount() == null) {
                return;
            }

            var screenInfo = ScreenTracker.get().getCurrInfo();
            if (!screenInfo.inMenu(BazaarMenuType.OrderOptions)) {
                return;
            }

            var isCancelOrderSlot = screenInfo.getGenericContainerScreen()
                .map(screen -> screen instanceof AbstractContainerScreenAccessor accessor
                    ? accessor.getHoveredSlot() : null)
                .filter(this::isCancelOrderSlot)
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

    public void observeAcceptedConfirmation() {
        this.pendingReopen = this.isRunning.getAsBoolean()
            && this.remoteBazaarAccess.getAsBoolean()
            && this.config.get().reopenBazaar;
    }

    boolean consumePendingReopen() {
        boolean pending = this.pendingReopen;
        this.pendingReopen = false;
        return pending
            && this.isRunning.getAsBoolean()
            && this.remoteBazaarAccess.getAsBoolean()
            && this.config.get().reopenBazaar;
    }

    public void onRemoteAccessChanged(boolean allowed) {
        if (!allowed) {
            this.cancelPendingReopen();
        }
    }

    public void cancelPendingReopen() {
        this.pendingReopen = false;
    }

    public void observeAcceptedOrderClick(OrderInfo info, ItemStack slotItem) {
        if (!this.config.get().enabled) {
            return;
        }

        this.orderOptionsContext = OrderOptionsContext.None.INSTANCE;

        if (info.hasUnclaimed()) {
            log.warn("Order has unclaimed items or proceeds, resetting state");
            return;
        }

        int remaining = info.volume() - info.filledAmountSnapshot();
        log.debug("Setting remainingOrderAmount to {} from order info {}", remaining, info);

        if (info.type() == OrderType.Buy) {
            var cancelContext = this.contextFactory.apply(slotItem, info.product());
            this.orderOptionsContext = new OrderOptionsContext.BuyOrder(remaining, cancelContext);
            log.debug(
                "Set active order context for transition: productName='{}'",
                cancelContext.product().strippedName());
            return;
        }

        this.orderOptionsContext = new OrderOptionsContext.RemainingOnly(remaining);
    }

    @Nullable
    Integer remainingOrderAmount() {
        return switch (this.orderOptionsContext) {
            case OrderOptionsContext.None _ -> null;
            case OrderOptionsContext.RemainingOnly remaining -> remaining.remainingAmount();
            case OrderOptionsContext.BuyOrder buy -> buy.remainingAmount();
        };
    }

    @Nullable
    CancelledOrderContext activeReopenShortcut() {
        return this.reopenShortcut.activeContext(this.config.get().clearOnClose);
    }

    void onOrderOptionsClosed() {
        this.orderOptionsContext = OrderOptionsContext.None.INSTANCE;
    }

    void onOrdersClosed() {
        if (this.reopenShortcut instanceof ReopenShortcut.Visible visible) {
            this.reopenShortcut = new ReopenShortcut.Hidden(visible.context());
        }
    }

    void onCancelOrderConfirmed(boolean copyRequested, IntConsumer copyToClipboard) {
        switch (this.orderOptionsContext) {
            case OrderOptionsContext.None _ -> {
            }
            case OrderOptionsContext.BuyOrder buy -> {
                this.reopenShortcut = new ReopenShortcut.Visible(buy.cancelContext());
                log.debug(
                    "Cancelled buy order for productName='{}', setting as last cancelled buy order",
                    buy.cancelContext().product().strippedName());
                if (copyRequested) {
                    log.debug("Copying remaining order amount '{}' to clipboard", buy.remainingAmount());
                    copyToClipboard.accept(buy.remainingAmount());
                    this.orderOptionsContext = OrderOptionsContext.None.INSTANCE;
                } else {
                    this.orderOptionsContext = new OrderOptionsContext.RemainingOnly(buy.remainingAmount());
                }
            }
            case OrderOptionsContext.RemainingOnly remaining -> {
                if (copyRequested) {
                    log.debug("Copying remaining order amount '{}' to clipboard", remaining.remainingAmount());
                    copyToClipboard.accept(remaining.remainingAmount());
                    this.orderOptionsContext = OrderOptionsContext.None.INSTANCE;
                }
            }
        }
    }

    public void resetSession() {
        this.cancelPendingReopen();
        this.orderOptionsContext = OrderOptionsContext.None.INSTANCE;
        this.reopenShortcut = ReopenShortcut.None.INSTANCE;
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
            var cfg = BazaarOrderActions.this.config.get();
            return cfg.enabled
                && !view.playerInventorySlot()
                && view.getCurrInfo().inMenu(BazaarMenuType.OrderOptions)
                && view.getPrevInfo().inMenu(BazaarMenuType.Orders)
                && BazaarOrderActions.this.isCancelOrderSlot(view.getSlot());
        }

        @Override
        public SlotClickResult onClick(SlotClickContext ctx) {
            var cfg = BazaarOrderActions.this.config.get();
            boolean copyRequested = cfg.copyRemaining && cfg.copyRemainingModifier.isDown();
            BazaarOrderActions.this.onCancelOrderConfirmed(copyRequested, GameUtils::copyToClipboard);
            return SlotClickResult.Pass;
        }
    }

    public final class ReopenOrderHook implements DisplaySlotHook {

        private ReopenOrderHook() {}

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
            var cfg = BazaarOrderActions.this.config.get();

            return cfg.enabled
                && cfg.reopenLastBuyOrderEnabled
                && BazaarOrderActions.this.remoteBazaarAccess.getAsBoolean()
                && BazaarOrderActions.this.activeReopenShortcut() != null
                && !view.playerInventorySlot()
                && view.getCurrInfo().inMenu(BazaarMenuType.Orders)
                && view.slotIdx() == BazaarOrderActions.this.getReopenTargetSlotIdx(view);
        }

        @Override
        public @Nullable ItemStack createDisplayStack(SlotRenderContext ctx) {
            if (!BazaarOrderActions.this.remoteBazaarAccess.getAsBoolean()) {
                return null;
            }
            var shortcut = BazaarOrderActions.this.activeReopenShortcut();
            return shortcut != null ? shortcut.displayItem() : null;
        }

        @Override
        public SlotClickResult onClick(SlotClickContext ctx) {
            if (!BazaarOrderActions.this.remoteBazaarAccess.getAsBoolean()) {
                return SlotClickResult.Pass;
            }
            var shortcut = BazaarOrderActions.this.activeReopenShortcut();
            if (shortcut == null) {
                return SlotClickResult.Pass;
            }
            log.debug("Reopening bazaar page for product '{}'", shortcut.product().strippedName());
            GameUtils.runCommand("bz " + shortcut.product().strippedName());
            return SlotClickResult.Consume;
        }
    }

    private sealed interface OrderOptionsContext
        permits OrderOptionsContext.None, OrderOptionsContext.RemainingOnly, OrderOptionsContext.BuyOrder {
        record None() implements OrderOptionsContext {
            static final None INSTANCE = new None();
        }

        record RemainingOnly(int remainingAmount) implements OrderOptionsContext {}

        record BuyOrder(int remainingAmount, CancelledOrderContext cancelContext) implements OrderOptionsContext {}
    }

    private sealed interface ReopenShortcut
        permits ReopenShortcut.None, ReopenShortcut.Visible, ReopenShortcut.Hidden {
        record None() implements ReopenShortcut {
            static final None INSTANCE = new None();
        }

        record Visible(CancelledOrderContext context) implements ReopenShortcut {}

        record Hidden(CancelledOrderContext context) implements ReopenShortcut {}

        default @Nullable CancelledOrderContext activeContext(boolean clearOnClose) {
            return switch (this) {
                case None _ -> null;
                case Visible visible -> visible.context();
                case Hidden hidden -> clearOnClose ? null : hidden.context();
            };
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
            return ConfigUi.booleanOption(
                "Return to Bazaar After Placing an Order",
                false,
                () -> this.reopenBazaar,
                val -> this.reopenBazaar = val,
                ConfigUi.createDescription(() -> ConfigUi.paragraphs(
                    Component
                        .literal("Run ")
                        .append(ConfigUi.command("/bz"))
                        .append(Component.literal(" after placing a buy order or sell offer.")),
                    ConfigUi.note(
                        "The menu may briefly close and unlock the mouse while the server reopens it."))));
        }

        public Option.Builder<Boolean> createCopyRemainingOption() {
            return ConfigUi.booleanOption(
                "Copy Remaining Amount",
                true,
                () -> this.copyRemaining,
                enabled -> this.copyRemaining = enabled,
                "Copy the unfilled amount when cancelling a buy order or sell offer, "
                    + "ready to paste into the next order.");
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
            return ConfigUi.booleanOption(
                "Enable Cancelled Order Actions",
                true,
                () -> this.enabled,
                enabled -> this.enabled = enabled,
                "Enable shortcuts for cancelled buy orders and sell offers.");
        }

        public Option.Builder<Boolean> createReopenLastBuyOrderEnabledOption() {
            return ConfigUi.booleanOption(
                "Reopen Last Cancelled Buy Order",
                true,
                () -> this.reopenLastBuyOrderEnabled,
                val -> this.reopenLastBuyOrderEnabled = val,
                "Show a shortcut on the Bazaar Orders page to reopen the product page of the last "
                    + "cancelled buy order.");
        }

        public Option.Builder<Boolean> createClearOnCloseOption() {
            return ConfigUi.booleanOption(
                "Hide Button After Closing Orders",
                true,
                () -> this.clearOnClose,
                val -> this.clearOnClose = val,
                ConfigUi.createDescription(() -> ConfigUi.paragraphs(
                    ConfigUi.text(
                        "Hide the reopen button when you leave the Bazaar Orders page. It returns after another "
                            + "buy order is cancelled."),
                    ConfigUi.requires("Reopen Last Cancelled Buy Order"))));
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
