package com.github.lutzluca.btrbz.core.iteminfo;

import com.github.lutzluca.btrbz.BtrBz;
import com.github.lutzluca.btrbz.compat.mc.InputCompat;
import com.github.lutzluca.btrbz.core.orderbook.OrderBookHintConfig;
import com.github.lutzluca.btrbz.core.runtime.FeatureRuntime;
import com.github.lutzluca.btrbz.core.trackedorders.TrackedOrderManager;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.IndexedProduct;
import com.github.lutzluca.btrbz.data.OrderModels.OrderType;
import com.github.lutzluca.btrbz.data.ProductIdentity;
import com.github.lutzluca.btrbz.data.coflnet.CoflnetHistoryClient;
import com.github.lutzluca.btrbz.mixin.AbstractContainerScreenAccessor;
import com.github.lutzluca.btrbz.screen.BazaarProductContext;
import com.github.lutzluca.btrbz.screen.ScreenTracker.BazaarMenuType;
import com.github.lutzluca.btrbz.screen.slot.DisplaySlotHook;
import com.github.lutzluca.btrbz.screen.slot.SlotClickContext;
import com.github.lutzluca.btrbz.screen.slot.SlotClickResult;
import com.github.lutzluca.btrbz.screen.slot.SlotHookRegistry;
import com.github.lutzluca.btrbz.screen.slot.SlotRenderContext;
import com.github.lutzluca.btrbz.screen.slot.SlotView;
import com.github.lutzluca.btrbz.screen.slot.VirtualSlotProjection;
import com.github.lutzluca.btrbz.utils.GameUtils;
import com.github.lutzluca.btrbz.utils.Notifier;
import com.github.lutzluca.btrbz.utils.Utils;
import com.mojang.blaze3d.platform.InputConstants;
import java.time.Clock;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

/** Owns Item Info entry points (hover key, Bazaar slot 8 hook, command, Alerts) and active session lifecycle. */
public final class ItemInfoController implements AutoCloseable {
    private static final int CONTROLLER_SLOT = 8;
    private static final BazaarMenuType[] SUPPORTED_MENUS = {
        BazaarMenuType.Item,
        BazaarMenuType.BuyOrderSetupVolume,
        BazaarMenuType.BuyOrderSetupPrice,
        BazaarMenuType.SellOfferSetup
    };

    private final BazaarData market;
    private final CoflnetHistoryClient client;
    private final FeatureRuntime runtime;
    private final BazaarProductContext productContext;
    private final Supplier<ItemInfoConfig> config;
    private final Runnable save;
    private final TrackedOrderManager orders;
    private final Supplier<OrderBookHintConfig> hints;
    private final @Nullable KeyMapping openKey;
    private @Nullable ItemInfoSession session;

    public ItemInfoController(
        BazaarData market,
        CoflnetHistoryClient client,
        FeatureRuntime runtime,
        BazaarProductContext productContext,
        Supplier<ItemInfoConfig> config,
        Runnable save,
        TrackedOrderManager orders,
        Supplier<OrderBookHintConfig> hints
    ) {
        this(market, client, runtime, productContext, config, save, orders, hints, true);
    }

    ItemInfoController(
        BazaarData market,
        CoflnetHistoryClient client,
        FeatureRuntime runtime,
        BazaarProductContext productContext,
        Supplier<ItemInfoConfig> config,
        Runnable save,
        TrackedOrderManager orders,
        Supplier<OrderBookHintConfig> hints,
        boolean registerHooks
    ) {
        this.market = Objects.requireNonNull(market, "market");
        this.client = Objects.requireNonNull(client, "client");
        this.runtime = Objects.requireNonNull(runtime, "runtime");
        this.productContext = Objects.requireNonNull(productContext, "productContext");
        this.config = Objects.requireNonNull(config, "config");
        this.save = Objects.requireNonNull(save, "save");
        this.orders = Objects.requireNonNull(orders, "orders");
        this.hints = Objects.requireNonNull(hints, "hints");
        if (registerHooks) {
            var category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(BtrBz.MOD_ID, "item_info"));
            this.openKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.btrbz.open_item_info", InputCompat.keyboardInputType(), InputConstants.KEY_I, category));
            SlotHookRegistry.register(new BazaarSlotHook());
        } else {
            this.openKey = null;
        }
    }

    public boolean handleKey(AbstractContainerScreen<?> parent, KeyEvent event) {
        if (this.openKey == null || !this.openKey.matches(event)) {
            return false;
        }
        return this.openHoveredSlot(parent);
    }

    public boolean handleMouse(AbstractContainerScreen<?> parent, MouseButtonEvent event) {
        if (this.openKey == null || !this.openKey.matchesMouse(event)) {
            return false;
        }
        return this.openHoveredSlot(parent);
    }

    private boolean openHoveredSlot(AbstractContainerScreen<?> parent) {
        if (this.unavailableReason() != null || parent.getFocused() instanceof EditBox) {
            return false;
        }
        var slot = ((AbstractContainerScreenAccessor) parent).getHoveredSlot();
        if (slot == null) {
            return false;
        }
        var stack = VirtualSlotProjection.withProjectionSuppressed(slot::getItem);
        if (stack.isEmpty()) {
            return false;
        }
        var product = this.market.resolveProduct(stack);
        if (!this.isKnownProduct(product)) {
            var orderName = orderTitleProductName(stack.getHoverName().getString());
            if (orderName.isPresent()) {
                product = this.market.resolveProduct(stack, orderName.orElseThrow());
            }
        }
        return this.isKnownProduct(product) && this.open(parent, product, "", ItemInfoScreen.Tab.OrderBook);
    }

    private boolean isKnownProduct(ProductIdentity product) {
        return this.market.resolveIndexedProduct(product).isPresent()
            || this.market.liveProduct(product).isPresent();
    }

    static Optional<String> orderTitleProductName(@Nullable String rawTitle) {
        if (rawTitle == null || rawTitle.isBlank()) {
            return Optional.empty();
        }
        String[] parts = Utils.stripFormattingCodes(rawTitle).trim().split(" ", 2);
        if (parts.length != 2 || OrderType.tryFrom(parts[0]).isEmpty()) {
            return Optional.empty();
        }
        String productName = parts[1].trim();
        return productName.isEmpty() ? Optional.empty() : Optional.of(productName);
    }

    public void openFromCommand(String query) {
        Minecraft.getInstance().schedule(() -> {
            String reason = this.unavailableReason();
            if (reason != null) {
                Notifier.notifyPlayer(Notifier.prefix().append(Component.literal(reason)));
                return;
            }
            String normalized = query == null ? "" : query.trim();
            var product = this.market.resolveProductId(normalized.toUpperCase(Locale.ROOT))
                .map(ProductIdentity::fromIndex)
                .orElseGet(() -> normalized.isEmpty() ? null : this.market.resolveProductName(normalized));
            if (product != null && product.bazaarProductId().isEmpty()) {
                product = null;
            }
            this.open(GameUtils.screen(), product, product == null ? normalized : "", ItemInfoScreen.Tab.OrderBook);
        });
    }

    public boolean open(@Nullable Screen parent, IndexedProduct product) {
        return this.open(parent, ProductIdentity.fromIndex(product), "", ItemInfoScreen.Tab.OrderBook);
    }

    public @Nullable String unavailableReason() {
        if (!this.config.get().enabled) {
            return "Item Info is disabled in settings.";
        }
        return this.runtime.isRunning()
            ? null
            : "Item Info is available while BtrBz is running in SkyBlock.";
    }

    private boolean open(
        @Nullable Screen parent,
        @Nullable ProductIdentity product,
        String initialSearch,
        ItemInfoScreen.Tab initialTab
    ) {
        if (this.unavailableReason() != null) {
            return false;
        }
        this.close();
        var minecraft = Minecraft.getInstance();
        long generation = this.runtime.sessionGeneration();
        var level = minecraft.level;
        var connection = minecraft.getConnection();
        var section = this.config.get();
        this.session = new ItemInfoSession(
            this.market,
            this.client,
            () -> this.runtime.isRunning()
                && this.runtime.sessionGeneration() == generation
                && minecraft.level == level
                && minecraft.getConnection() == connection,
            minecraft::execute,
            Clock.systemUTC(),
            section.range);
        if (product != null) {
            this.session.select(product);
        }
        GameUtils.setScreen(new ItemInfoScreen(
            parent,
            this.market,
            this.session,
            section,
            this.save,
            this.orders::currentOrders,
            this.hints.get(),
            initialSearch,
            initialTab));
        return true;
    }

    @Override
    public void close() {
        var closing = this.session;
        if (closing != null) {
            closing.close();
            this.session = null;
        }
        var currentScreen = GameUtils.screen();
        if ((currentScreen instanceof ItemInfoScreen info && (closing == null || info.ownsSession(closing)))
            || (currentScreen instanceof ItemInfoScreen.ExternalLinkConfirmScreen dialog
                && (closing == null || dialog.ownsSession(closing)))) {
            GameUtils.setScreen(null);
        }
    }

    static boolean hookEligible(
        boolean enabled,
        boolean productAvailable,
        boolean playerInventorySlot,
        int slot,
        @Nullable BazaarMenuType menu
    ) {
        if (!enabled || !productAvailable || playerInventorySlot || slot != CONTROLLER_SLOT || menu == null) {
            return false;
        }
        for (var supported : SUPPORTED_MENUS) {
            if (supported == menu) {
                return true;
            }
        }
        return false;
    }

    private final class BazaarSlotHook implements DisplaySlotHook {
        private @Nullable ItemStack displayStack;

        @Override
        public Set<BazaarMenuType> displayMenus() {
            return Set.of(SUPPORTED_MENUS);
        }

        @Override
        public int displaySlotIndex() {
            return CONTROLLER_SLOT;
        }

        @Override
        public boolean matches(SlotView view) {
            return hookEligible(
                ItemInfoController.this.config.get().enabled,
                ItemInfoController.this.productContext.openedProduct() != null,
                view.playerInventorySlot(),
                view.slotIdx(),
                view.getCurrInfo().getMenuType().orElse(null));
        }

        @Override
        public ItemStack createDisplayStack(SlotRenderContext context) {
            if (this.displayStack == null) {
                this.displayStack = new ItemStack(Items.BOOK);
                this.displayStack.set(
                    DataComponents.CUSTOM_NAME,
                    Component.literal("Open Item Info").withStyle(style -> style.withItalic(false)));
            }
            return this.displayStack.copy();
        }

        @Override
        public SlotClickResult onClick(SlotClickContext context) {
            var product = ItemInfoController.this.productContext.openedProduct();
            if (product == null) {
                return SlotClickResult.Pass;
            }
            return ItemInfoController.this.open(context.view().getCurrInfo().getScreen(), product)
                ? SlotClickResult.Consume
                : SlotClickResult.Pass;
        }
    }
}
