package com.github.lutzluca.btrbz.screen;

import com.github.lutzluca.btrbz.BtrBz;
import com.github.lutzluca.btrbz.utils.GameUtils;
import com.github.lutzluca.btrbz.cache.CacheToken;
import com.github.lutzluca.btrbz.screen.ScreenInventoryTracker.Inventory;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import lombok.experimental.Accessors;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

@Slf4j
public final class ScreenTracker {

    private static final ScreenTracker INSTANCE = new ScreenTracker();
    private final ScreenInventoryTracker inventoryWatcher = new ScreenInventoryTracker();
    private final List<Consumer<ScreenInfo>> switchListeners = new CopyOnWriteArrayList<>();
    private final List<ScreenLoadListenerEntry> screenLoadListenerEntries = new CopyOnWriteArrayList<>();
    private final List<ScreenCloseListenerEntry> screenCloseListenerEntries = new CopyOnWriteArrayList<>();
    private final List<BiConsumer<ScreenInfo, Inventory>> contentListeners = new CopyOnWriteArrayList<>();
    private @Nullable ScreenInfo inventoryOwnerInfo;
    private boolean awaitingContainerOpen = true;
    private long screenTransitionVersion = 0;
    private long dispatchedScreenTransitionVersion = 0;
    @Getter
    @Accessors(fluent = true)
    private final CacheToken screenTransitions = CacheToken.named("screen.transition");

    @Getter
    @Accessors(fluent = true)
    private final CacheToken inventoryChanges = CacheToken.named("screen.inventory");

    @Getter
    @Accessors(fluent = true)
    private final CacheToken ordersScreenChanges = CacheToken.named("screen.orders");

    @Getter
    private volatile @NotNull ScreenInfo currInfo = new ScreenInfo(null);
    @Getter
    private volatile @NotNull ScreenInfo prevInfo = new ScreenInfo(null);

    ScreenTracker() {
        this.setupInventoryWatcher();
    }

    public static ScreenTracker get() {
        return INSTANCE;
    }

    public static boolean inMenu(BazaarMenuType menu) {
        return BtrBz.isMarketActive() && INSTANCE.currInfo.inMenu(menu);
    }

    public static boolean inMenu(BazaarMenuType... menus) {
        return BtrBz.isMarketActive() && INSTANCE.currInfo.inMenu(menus);
    }

    public static boolean inBazaar() {
        return BtrBz.isMarketActive() && INSTANCE.currInfo.inBazaar();
    }

    /** Only the widget renderer and HUD may use provisional Bazaar membership. */
    public static boolean showBazaarWidgets() {
        var current = INSTANCE.currInfo;
        return BtrBz.isMarketActive() && (current.inBazaar() || current.pendingBazaarWidgets());
    }

    /** Notifies product context when a slot-dependent menu resolves or its product arrives. */
    static void registerOnMenuContent(BiConsumer<ScreenInfo, Inventory> listener) {
        INSTANCE.contentListeners.add(listener);
    }

    public static void registerOnSwitch(Consumer<ScreenInfo> listener) {
        INSTANCE.switchListeners.add(listener);
    }

    public static void registerOnLoaded(
        Predicate<ScreenInfo> matcher,
        BiConsumer<ScreenInfo, Inventory> listener
    ) {
        var info = new ScreenLoadListenerEntry(matcher, listener);
        INSTANCE.screenLoadListenerEntries.add(info);
    }

    public static void registerOnClose(
        Predicate<ScreenInfo> matcher,
        Consumer<ScreenInfo> listener
    ) {
        var info = new ScreenCloseListenerEntry(matcher, listener);
        INSTANCE.screenCloseListenerEntries.add(info);
    }

    public boolean isContainerActive(int containerId) {
        var player = Minecraft.getInstance().player;
        return BtrBz.isRunning() && player != null && player.containerMenu.containerId == containerId;
    }

    public void onOpenScreen(ClientboundOpenScreenPacket packet) {
        if (!this.isContainerActive(packet.getContainerId())) {
            return;
        }
        if (this.awaitingContainerOpen) {
            this.awaitingContainerOpen = false;
            this.setScreen(GameUtils.screen());
        }
        this.inventoryWatcher.onOpenScreen(packet);
        this.fireScreenSwitchCallbacks();
    }

    public void onSlotUpdate(ClientboundContainerSetSlotPacket packet) {
        boolean updated = this.inventoryWatcher.onSlotUpdate(packet);
        if (updated && this.isContainerActive(packet.getContainerId())) {
            this.onInventorySlotUpdated(
                menuType(this.inventoryOwnerInfo),
                menuType(this.currInfo));
        }
    }

    /** Forget ownership without invoking close handlers, which can send commands or submit input. */
    public void discard() {
        boolean wasOrders = menuType(this.currInfo) == BazaarMenuType.Orders
            || menuType(this.inventoryOwnerInfo) == BazaarMenuType.Orders;
        this.awaitingContainerOpen = true;
        this.inventoryOwnerInfo = null;
        this.inventoryWatcher.discard();
        this.currInfo = new ScreenInfo(null);
        this.prevInfo = new ScreenInfo(null);
        this.screenTransitionVersion++;
        this.dispatchedScreenTransitionVersion = this.screenTransitionVersion;
        this.screenTransitions.invalidate("screen ownership discarded");
        this.inventoryChanges.invalidate("inventory ownership discarded");
        if (wasOrders) {
            this.ordersScreenChanges.invalidate("orders screen ownership discarded");
        }
    }

    private void notifyMenuContent(ScreenInfo info, Inventory inventory) {
        for (var listener : this.contentListeners) {
            try {
                listener.accept(info, inventory);
            } catch (RuntimeException err) {
                log.error("Menu content listener failed for '{}'", inventory.title, err);
            }
        }
    }

    private void setupInventoryWatcher() {
        this.inventoryWatcher.setOnOpen(_ -> this.inventoryOwnerInfo = this.currInfo);
        this.inventoryWatcher.setOnInitialSlot((inventory, packet) -> {
            var owner = this.inventoryOwnerInfo;
            if (owner == null || owner.state == null) {
                return;
            }
            int index = packet.getSlot();
            boolean recognized = owner.state.observe(index, packet.getItem());
            boolean productUpdated = index == BazaarProductContext.PRODUCT_SLOT && owner.inMenu(BazaarMenuType.Item);
            if (recognized || productUpdated) {
                this.notifyMenuContent(owner, inventory);
            }
        });

        this.inventoryWatcher.setOnLoaded(inventory -> {
            var screenInfo = this.inventoryOwnerInfo;
            if (screenInfo == null) {
                return;
            }
            if (screenInfo.state != null && screenInfo.state.finish(inventory)) {
                this.notifyMenuContent(screenInfo, inventory);
            }
            this.onInventoryLoaded(menuType(screenInfo));
            log.trace("Inventory loaded: '{}'", inventory.title);

            for (var entry : this.screenLoadListenerEntries) {
                try {
                    if (entry.matcher.test(screenInfo)) {
                        entry.listener.accept(screenInfo, inventory);
                    }
                } catch (RuntimeException err) {
                    log.error(
                        "Screen load listener failed for screen '{}' and listener '{}'",
                        screenInfo.containerName().orElse("<unknown>"),
                        entry.listener.getClass().getName(),
                        err);
                }
            }
        });

        this.inventoryWatcher.setOnClose(title -> {
            var screenInfo = this.inventoryOwnerInfo;
            this.inventoryOwnerInfo = null;
            if (screenInfo == null) {
                return;
            }

            log.trace("Inventory closed: '{}'", title);

            for (var entry : this.screenCloseListenerEntries) {
                try {
                    if (entry.matcher.test(screenInfo)) {
                        entry.listener.accept(screenInfo);
                    }
                } catch (RuntimeException err) {
                    log.error(
                        "Screen close listener failed for screen '{}' and listener '{}'",
                        screenInfo.containerName().orElse("<unknown>"),
                        entry.listener.getClass().getName(),
                        err);
                }
            }
        });
    }

    public void setScreen(@Nullable Screen screen) {
        if (!BtrBz.isRunning() || this.awaitingContainerOpen) {
            return;
        }
        if (this.currInfo.getScreen() == screen) {
            return;
        }

        this.closeInventoryForTransition(screen);

        // A client overlay can temporarily replace the same still-open inventory, even several layers deep.
        this.prevInfo = this.currInfo;
        this.currInfo = this.inventoryOwnerInfo != null && this.inventoryOwnerInfo.screen == screen
            ? this.inventoryOwnerInfo
            : new ScreenInfo(screen, this.prevInfo.getMenuType().orElse(null));
        this.screenTransitionVersion++;
        this.onScreenTransitioned(menuType(this.prevInfo), menuType(this.currInfo));
    }

    void onScreenTransitioned(@Nullable BazaarMenuType previous, @Nullable BazaarMenuType current) {
        this.screenTransitions.invalidate("screen transitioned");
        if (previous == BazaarMenuType.Orders || current == BazaarMenuType.Orders) {
            this.ordersScreenChanges.invalidate("orders screen transitioned");
        }
    }

    void onInventorySlotUpdated(@Nullable BazaarMenuType owner, @Nullable BazaarMenuType current) {
        this.inventoryChanges.invalidate("screen inventory slot updated");
        if (owner == BazaarMenuType.Orders || current == BazaarMenuType.Orders) {
            this.ordersScreenChanges.invalidate("orders screen inventory slot updated");
        }
    }

    void onInventoryLoaded(@Nullable BazaarMenuType owner) {
        this.inventoryChanges.invalidate("screen inventory loaded");
        if (owner == BazaarMenuType.Orders) {
            this.ordersScreenChanges.invalidate("orders screen inventory loaded");
        }
    }

    private static @Nullable BazaarMenuType menuType(@Nullable ScreenInfo info) {
        return info == null ? null : info.getMenuType().orElse(null);
    }

    private void closeInventoryForTransition(@Nullable Screen nextScreen) {
        if (this.inventoryWatcher.getCurrInv() == null) {
            return;
        }

        var player = Minecraft.getInstance().player;
        if (nextScreen != null
            && player != null
            && this.inventoryWatcher.isTrackingContainer(player.containerMenu.containerId)) {
            return;
        }

        this.inventoryWatcher.close();
    }

    public void fireScreenSwitchCallbacks() {
        if (!BtrBz.isRunning() || this.awaitingContainerOpen) {
            return;
        }
        if (this.dispatchedScreenTransitionVersion == this.screenTransitionVersion) {
            return;
        }

        this.dispatchedScreenTransitionVersion = this.screenTransitionVersion;
        var screenInfo = this.currInfo;

        for (var listener : this.switchListeners) {
            try {
                listener.accept(screenInfo);
            } catch (RuntimeException err) {
                log.error(
                    "Screen switch listener failed for screen '{}' and listener '{}'",
                    screenInfo.containerName().orElse("<unknown>"),
                    listener.getClass().getName(),
                    err);
            }
        }
    }

    public enum BazaarMenuType {
        Main, // Bazaar ➜ <category> / "<search>"
        Orders, // Your Bazaar Orders or Co-op Bazaar Orders
        InstaBuy, // <product name> ➜ Instant Buy
        InstaSellConfirmation, // Confirm Sell Offer
        InstaBuyConfirmation, // Confirm Buy Order
        BuyOrderSetupPrice,  // How much do you want to pay?
        BuyOrderSetupVolume, // How many do you want?
        BuyOrderConfirmation, // Confirm Buy Order
        SellOfferSetupVolume, // How many are you selling?
        SellOfferSetup, // At what price are you selling?
        SellOfferConfirmation, // Confirm Sell Offer
        Item, // <group> ➜ <product name>
        ItemGroup, // 'Optional: (page / max page)' <category / subcategory> ➜ <group>
        InstaSellIgnoreList, // Instasell Ignore List
        InventorySellConfirmation, // Are you sure?
        OrderOptions, // Order options
        Graphs, // <product name> ➜ Graphs
        Settings,  // Bazaar ➜ Settings
        Confirm; // Confirm

        public boolean matches(@NotNull ScreenInfo info) {
            return info.inMenu(this);
        }
    }

    public static class ScreenInfo {
        @Getter
        private final @Nullable Screen screen;
        private final @Nullable ContainerScreen containerScreen;
        private final @Nullable String containerTitle;
        private final @Nullable BazaarMenuClassifier state;

        public ScreenInfo(@Nullable Screen screen) {
            this(screen, null);
        }

        private ScreenInfo(@Nullable Screen screen, @Nullable BazaarMenuType previous) {
            this.screen = screen;
            if (screen instanceof ContainerScreen container) {
                this.containerScreen = container;
                this.containerTitle = container.getTitle().getString();
                var size = container.getMenu().getContainer().getContainerSize();
                this.state = new BazaarMenuClassifier(this.containerTitle, size, previous);
            } else {
                this.containerScreen = null;
                this.containerTitle = null;
                this.state = null;
            }
        }

        public boolean pendingBazaarWidgets() {
            return this.state != null && this.state.pendingWidgets();
        }

        public boolean inBazaar() {
            return this.getMenuType().isPresent();
        }

        public boolean inMenu(BazaarMenuType menu) {
            return this.getMenuType().orElse(null) == menu;
        }

        public boolean inMenu(BazaarMenuType... menus) {
            for (var type : menus) {
                if (this.inMenu(type)) {
                    return true;
                }
            }
            return false;
        }

        public Optional<BazaarMenuType> getMenuType() {
            return this.state == null ? Optional.empty() : this.state.menu();
        }

        public Optional<ItemStack> getItemStack(int idx) {
            return this.getGenericContainerScreen().flatMap(gcs -> {
                var handler = gcs.getMenu();
                var inventory = handler.getContainer();
                if (!ScreenTracker.isValidContainerIndex(idx, inventory.getContainerSize())) {
                    return Optional.empty();
                }
                var slot = inventory.getItem(idx);
                return slot.isEmpty() ? Optional.empty() : Optional.of(slot);
            });
        }

        public Optional<ContainerScreen> getGenericContainerScreen() {
            return Optional.ofNullable(this.containerScreen);
        }

        public Optional<String> containerName() {
            if (this.containerTitle != null) {
                return Optional.of(this.containerTitle);
            }
            return Optional.ofNullable(this.screen).map(Screen::getTitle).map(Component::getString);
        }
    }

    static boolean isValidContainerIndex(int index, int containerSize) {
        return index >= 0 && index < containerSize;
    }

    private record ScreenLoadListenerEntry(
        Predicate<ScreenInfo> matcher,
        BiConsumer<ScreenInfo, Inventory> listener
    ) {}

    private record ScreenCloseListenerEntry(
        Predicate<ScreenInfo> matcher, Consumer<ScreenInfo> listener
    ) {}
}
