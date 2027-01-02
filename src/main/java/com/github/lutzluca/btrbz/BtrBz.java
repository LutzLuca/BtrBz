package com.github.lutzluca.btrbz;

import com.github.lutzluca.btrbz.core.appearance.UiColor;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.utils.Utils;
import com.github.lutzluca.btrbz.core.alert.AlertManager;
import com.github.lutzluca.btrbz.core.alert.AlertDelivery;
import com.github.lutzluca.btrbz.core.widgets.alerts.AlertsWidgetDefinition;
import com.github.lutzluca.btrbz.core.alert.AlertScreen;
import com.github.lutzluca.btrbz.core.alert.AlertNotifications;
import com.github.lutzluca.btrbz.core.alert.AlertShortcut;
import com.github.lutzluca.btrbz.core.runtime.Activation;
import com.github.lutzluca.btrbz.core.runtime.BazaarTaxDetector;
import com.github.lutzluca.btrbz.core.runtime.BoosterCookieTracker;
import com.github.lutzluca.btrbz.core.runtime.FeatureRuntime;
import com.github.lutzluca.btrbz.core.runtime.ProfileMode;
import com.github.lutzluca.btrbz.core.runtime.SkyBlockDetector;
import com.github.lutzluca.btrbz.core.runtime.ProfileTracker;
import com.github.lutzluca.btrbz.core.orderactions.BazaarOrderActions;
import com.github.lutzluca.btrbz.core.chat.BazaarChatManager;
import com.github.lutzluca.btrbz.core.orderdisplay.OrderHighlightManager;
import com.github.lutzluca.btrbz.core.orderdisplay.OrderTooltipProvider;
import com.github.lutzluca.btrbz.core.orderprotection.OrderProtectionManager;
import com.github.lutzluca.btrbz.core.orderdisplay.ClaimableOrderIndicator;
import com.github.lutzluca.btrbz.core.productinfo.ProductInformation;
import com.github.lutzluca.btrbz.data.conversions.ConversionIndexService;
import com.github.lutzluca.btrbz.data.neu.NeuIndexService;
import com.github.lutzluca.btrbz.data.neu.NeuRepositoryClient;
import com.github.lutzluca.btrbz.data.npc.NpcPricingService;
import com.github.lutzluca.btrbz.screen.BazaarProductContext;
import com.github.lutzluca.btrbz.core.commands.Commands;
import com.github.lutzluca.btrbz.core.commands.ProfileCommand;
import com.github.lutzluca.btrbz.core.config.Config;
import com.github.lutzluca.btrbz.core.config.ConfigStore;
import com.github.lutzluca.btrbz.core.config.ConfigScreen;
import com.github.lutzluca.btrbz.core.config.ProfileConfig;
import com.github.lutzluca.btrbz.core.config.ProfileManagementScreen;
import com.github.lutzluca.btrbz.core.fliphelper.FlipHelper;
import com.github.lutzluca.btrbz.core.fliphelper.FlipProductContext;
import com.github.lutzluca.btrbz.core.fliphelper.FlipSubmissionTracker;
import com.github.lutzluca.btrbz.core.iteminfo.ItemInfoController;
import com.github.lutzluca.btrbz.core.iteminfo.ItemInfoScreen;
import com.github.lutzluca.btrbz.core.orderbook.NativeOrderBookHint;
import com.github.lutzluca.btrbz.data.coflnet.CoflnetHistoryClient;
import com.github.lutzluca.btrbz.core.trackedorders.TrackedOrderManager;
import com.github.lutzluca.btrbz.core.widgets.bookmarks.BookmarksWidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.dailylimit.DailyLimitWidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.orderbook.OrderBookWidgetData;
import com.github.lutzluca.btrbz.core.widgets.orderbook.OrderBookPriceWidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.ordervalue.OrderValueWidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.presets.OrderPresetsWidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.presets.PresetSetsScreen;
import com.github.lutzluca.btrbz.core.widgets.manager.WidgetManagementScreen;
import com.github.lutzluca.btrbz.core.widgets.productcontext.ProductContextWidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.trackedorders.TrackedOrdersWidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.data.OrdersWidgetData;
import com.github.lutzluca.btrbz.core.widgets.hud.BazaarOrdersWidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.hud.BazaarHudHintController;
import com.github.lutzluca.btrbz.core.widgets.hud.BtrBzWidgetKeybinds;
import com.github.lutzluca.btrbz.core.widgets.bookmarks.BookmarkComponent;
import com.github.lutzluca.btrbz.core.widgets.dailylimit.DailyLimitComponent;
import com.github.lutzluca.btrbz.core.widgets.orderbook.OrderBookPriceComponent;
import com.github.lutzluca.btrbz.core.widgets.ordervalue.OrderValueComponent;
import com.github.lutzluca.btrbz.core.widgets.presets.OrderPresetsComponent;
import com.github.lutzluca.btrbz.core.widgets.session.DefaultWidgetSessionProvider;
import com.github.lutzluca.btrbz.core.widgets.cache.ClipboardTracker;
import com.github.lutzluca.btrbz.core.widgets.cache.MemoizedWidgetDataSource;
import com.github.lutzluca.btrbz.core.widgets.cache.PurseTracker;
import com.github.lutzluca.btrbz.core.widgets.cache.UtcDayTracker;
import com.github.lutzluca.btrbz.core.ui.TextRenderRevision;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.BazaarMessageDispatcher;
import com.github.lutzluca.btrbz.data.BazaarMessageDispatcher.BazaarMessage;
import com.github.lutzluca.btrbz.data.BazaarPoller;
import com.github.lutzluca.btrbz.data.BoundedHttpClient;
import com.github.lutzluca.btrbz.data.ConversionEvent;
import com.github.lutzluca.btrbz.data.OrderInfoParser;
import com.github.lutzluca.btrbz.data.OrderModels.OutstandingOrderInfo;
import com.github.lutzluca.btrbz.utils.GameUtils;
import com.github.lutzluca.btrbz.utils.ClientTickDispatcher;
import com.github.lutzluca.btrbz.utils.MessageQueue;
import com.github.lutzluca.btrbz.utils.Notifier;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ClickEvent.RunCommand;
import net.minecraft.network.chat.HoverEvent.ShowText;
import com.github.lutzluca.btrbz.utils.SoundUtil;
import com.github.lutzluca.btrbz.utils.ToastNotifications;
import com.github.lutzluca.btrbz.utils.MessageQueue.Level;
import com.github.lutzluca.btrbz.screen.ScreenTracker;
import com.github.lutzluca.btrbz.screen.ScreenTracker.BazaarMenuType;
import com.github.lutzluca.btrbz.screen.slot.SlotClickContext;
import com.mojang.serialization.Codec;
import java.util.ArrayList;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.fabricmc.fabric.api.resource.v1.reloader.ResourceReloaderKeys;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.SignEditScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.network.codec.ByteBufCodecs;
import org.jetbrains.annotations.Nullable;
import com.github.lutzluca.btrbz.core.widgets.WidgetRegistry;
import com.github.lutzluca.btrbz.core.widgets.WidgetRuntime;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetStateStore;
import com.github.lutzluca.btrbz.core.widgets.hud.HudWidgetBridge;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.PreparableReloadListener;

@Slf4j
public class BtrBz implements ClientModInitializer {

    public static final String MOD_ID = "btrbz";
    public static DataComponentType<Boolean> BOOKMARKED;
    public static DataComponentType<Boolean> CLAIMABLE;

    private static BtrBz instance;

    private final BazaarMessageDispatcher messageDispatcher = new BazaarMessageDispatcher();
    private final AtomicBoolean disconnectCleanupPending = new AtomicBoolean(false);
    private Activation activation;
    private FeatureRuntime runtime;
    private ProfileConfig profileConfig;
    private ProfileTracker profileTracker;
    private BoosterCookieTracker boosterCookieTracker;
    private BoundedHttpClient httpClient;
    private NeuRepositoryClient neuRepositoryClient;
    private NeuIndexService neuIndex;
    private BazaarData bazaarData;
    private NpcPricingService npcPricing;
    private TrackedOrderManager orderManager;
    private OrderHighlightManager highlightManager;
    private AlertManager alertManager;
    private AlertDelivery alertDelivery;
    private CoflnetHistoryClient coflnetClient;
    private ItemInfoController itemInfoController;
    private ToastNotifications toastNotifications;
    private OrderTooltipProvider tooltipProvider;
    private OrderProtectionManager orderProtectionManager;
    private WidgetRuntime widgetRuntime;
    private BazaarPoller bazaarPoller;
    private BazaarOrderActions orderActions;
    private OrderPresetsComponent orderPresets;
    private OrderValueComponent orderValue;
    private BookmarkComponent bookmarks;
    private DailyLimitComponent dailyLimit;
    private UtcDayTracker utcDayTracker;
    private ClipboardTracker clipboardTracker;
    private PurseTracker purseTracker;
    private FlipHelper flipHelper;
    private FlipSubmissionTracker flipSubmissionTracker;
    private BazaarProductContext bazaarProductContext;
    private ConfigScreen configScreen;
    private boolean automaticConversionRefreshStarted;
    private boolean marketHibernationAnnounced;
    private @Nullable UUID lastLegacyPromptProfileId;

    public static boolean isMarketActive() {
        return instance != null && instance.runtime != null && instance.runtime.isMarketActive();
    }

    public static boolean isRunning() {
        return instance != null && instance.runtime != null && instance.runtime.isRunning();
    }

    public static void onSystemChat(Component message) {
        var msg = Utils.stripFormattingCodes(message.getString());
        instance.messageDispatcher.handleChatMessage(msg);
    }

    public static void onTabListFooter(@Nullable Component footer) {
        if (instance != null && instance.boosterCookieTracker != null) {
            instance.boosterCookieTracker.onTabFooter(footer);
        }
    }

    public static long sessionGeneration() {
        return instance.runtime.sessionGeneration();
    }

    public static boolean handleItemInfoKey(AbstractContainerScreen<?> parent, KeyEvent event) {
        return instance != null
            && instance.itemInfoController != null
            && instance.itemInfoController.handleKey(parent, event);
    }

    public static boolean handleItemInfoMouse(AbstractContainerScreen<?> parent, MouseButtonEvent event) {
        return instance != null
            && instance.itemInfoController != null
            && instance.itemInfoController.handleMouse(parent, event);
    }

    private String setEnabled(boolean enabled) {
        ConfigStore.get().updateIfChanged(config -> {
            if (config.enabled == enabled) {
                return false;
            }
            config.enabled = enabled;
            return true;
        });
        this.activation.refresh();
        return this.activation.description();
    }

    public static ConfigScreen configScreen() {
        return instance.configScreen;
    }

    public static OrderProtectionManager orderProtectionManager() {
        return instance.orderProtectionManager;
    }

    public static void observeAcceptedClick(SlotClickContext context) {
        instance.orderProtectionManager.observeAcceptedConfirmation(context);

        var view = context.view();
        if (view.playerInventorySlot()) {
            return;
        }

        if (view.getCurrInfo().inMenu(BazaarMenuType.OrderOptions)
            && view.getPrevInfo().inMenu(BazaarMenuType.Orders)) {
            int slotIdx = view.slotIdx();
            if ((slotIdx == BazaarOrderActions.CANCEL_ORDER_SLOT || slotIdx == BazaarOrderActions.CANCEL_OFFER_SLOT)
                && "Cancel Order".equals(view.getRawStack().getHoverName().getString())) {
                instance.orderManager.observeCancelOrderClick();
            }
            return;
        }

        if (!view.getCurrInfo().inMenu(BazaarMenuType.Orders)) {
            return;
        }

        var raw = view.getRawStack();
        OrderInfoParser.parseOrderInfo(raw, view.slotIdx(), instance.bazaarData)
            .ifPresentOrElse(
                info -> {
                    instance.orderManager.observeOrderClick(info);
                    instance.orderActions.observeAcceptedOrderClick(info, raw);
                    instance.flipHelper.observeAcceptedOrderClick(info);
                },
                () -> {
                    instance.orderManager.clearActiveOrderSelection();
                    instance.flipHelper.observeOrderClickParseFailure();
                });
    }

    public static OrderHighlightManager highlightManager() {
        return instance.highlightManager;
    }

    public static WidgetRuntime widgetRuntime() {
        return instance.widgetRuntime;
    }

    @Override
    public void onInitializeClient() {
        this.initializeDataComponents();

        instance = this;
        var configStore = ConfigStore.get();
        configStore.load();

        var flipProductContext = this.initializeCoreServices(configStore);
        this.initializeBazaarFeatures(configStore);
        var dailyLimit = this.initializeWidgetsAndUi(configStore, flipProductContext);
        this.registerLifecycleAndEventWiring(configStore, flipProductContext, dailyLimit);
    }

    private FlipProductContext initializeCoreServices(ConfigStore configStore) {
        this.activation = new Activation(
            () -> configStore.config().enabled,
            () -> configStore.config().alwaysActive,
            this::onActivationChanged);
        var modConfigDir = FabricLoader.getInstance().getConfigDir().resolve(MOD_ID);
        this.httpClient = new BoundedHttpClient();
        this.neuRepositoryClient = new NeuRepositoryClient(this.httpClient);
        this.neuIndex = new NeuIndexService(
            modConfigDir,
            this.neuRepositoryClient,
            Minecraft.getInstance()::execute,
            () -> this.runtime != null && this.runtime.isRunning());
        this.bazaarData = new BazaarData(new ConversionIndexService(this.neuRepositoryClient, this.httpClient));
        this.npcPricing = new NpcPricingService(
            modConfigDir,
            this.httpClient,
            Minecraft.getInstance()::execute,
            () -> this.runtime != null && this.runtime.isRunning());
        this.utcDayTracker = new UtcDayTracker();
        this.clipboardTracker = new ClipboardTracker(
            () -> Minecraft.getInstance().keyboardHandler.getClipboard(),
            () -> {
                var presets = configStore.config().widgets.orderPresets;
                return presets.frame.enabled
                    && presets.clipboard
                    && this.inClipboardPresetContext(ScreenTracker.get().getCurrInfo());
            });
        this.purseTracker = new PurseTracker(
            GameUtils::getPurse,
            () -> configStore.config().widgets.orderPresets.frame.enabled
                && (ScreenTracker.inBazaar()
                    || (this.activation.isActive()
                        && GameUtils.screen() instanceof SignEditScreen)));
        ScreenTracker.registerOnSwitch(info -> {
            if (this.inClipboardPresetContext(info)) {
                this.clipboardTracker.pollIfRunning();
            }
            if (info.inBazaar() || GameUtils.screen() instanceof SignEditScreen) {
                this.purseTracker.pollIfRunning();
            }
        });
        this.bazaarPoller = new BazaarPoller(reply -> {
            this.runtime.onMarketReply(reply);
            if (this.marketHibernationAnnounced && this.runtime.isMarketActive()) {
                this.marketHibernationAnnounced = false;
                Notifier.notifyPlayer(Notifier.prefix().append(Component.literal(
                    "Bazaar market data is usable again, and market features have resumed.")
                    .withStyle(UiStyles.color(UiColor.Success))));
            }
        },
            this::hibernateMarket,
            () -> this
                .warnBazaarUnavailable(
                    "Bazaar API requests are still failing after five minutes, retrying automatically."),
            () -> this
                .warnBazaarUnavailable(
                    "Bazaar API data still has not advanced after five minutes, retrying automatically."),
            this.httpClient);
        var flipProductContext = new FlipProductContext();
        this.flipSubmissionTracker = new FlipSubmissionTracker();

        this.highlightManager = new OrderHighlightManager();
        this.tooltipProvider = new OrderTooltipProvider(this.bazaarData, this.highlightManager);
        this.profileConfig = new ProfileConfig(configStore::config, configStore::save);
        this.boosterCookieTracker = new BoosterCookieTracker(
            this.activation::isEnabled,
            GameUtils::getTabListLines,
            this::onBoosterCookieStateChanged);
        this.orderManager = new TrackedOrderManager(
            this.bazaarData,
            this.boosterCookieTracker::allowsRemoteAccess);
        this.profileTracker = new ProfileTracker(
            this.activation::isEnabled,
            (ticks, task) -> ClientTickDispatcher.scheduleAfter(_ -> task.run(), ticks),
            () -> GameUtils.runCommand("profileid"),
            () -> {
                if (this.runtime != null) {
                    this.runtime.resetSession();
                }
            },
            this::notifyProfileNotice,
            GameUtils::getTabListLines,
            GameUtils::getScoreboardLines,
            this.profileConfig::effectiveProfileMode,
            this::onProfileModeChanged,
            (scope, name) -> this.profileConfig.updateScope(scope, name.orElse(null)));
        this.profileConfig.addScopeChangeListener(this::onProfileScopeChanged);
        this.profileConfig.addNewProfileListener(this::onNewProfileDiscovered);
        this.runtime = new FeatureRuntime(
            this.activation,
            this.bazaarData,
            this::startSession,
            this::suspendMarketFeatures,
            this::endSession,
            this::resetSessionState);
        this.orderManager.addOnOrdersResetListener(() -> this.tooltipProvider.clearCache());
        this.orderManager.addOnOrderUpdatedListener(order -> this.tooltipProvider.clearCache());
        this.toastNotifications = new ToastNotifications(this.runtime::isRunning);
        this.alertManager = new AlertManager(this.bazaarData, () -> configStore.config().alert, configStore::save,
            reached -> this.alertDelivery.reached(reached));
        this.alertDelivery = new AlertDelivery(this.alertManager, () -> configStore.config().alert.remindPending,
            reached -> AlertNotifications.notifyReached(
                reached,
                this.bazaarData,
                this.toastNotifications,
                this.profileTracker.effectiveMode().canTradeOnBazaar(reached.alert().product.productId())
                    && this.boosterCookieTracker.allowsRemoteAccess()),
            pending -> AlertNotifications.notifyInbox(pending, this.toastNotifications));
        ClientTickDispatcher.scheduleEvery(20, client -> {
            this.neuIndex.drainPendingClientWork();
            this.npcPricing.drainPendingClientWork();
            this.bazaarData.drainPendingConversionWork();
            this.alertDelivery.tick(
                this.activation.isActive() && client.player != null,
                GameUtils.screen() instanceof AlertScreen alerts && alerts.showingInbox());
        });
        ClientTickDispatcher.scheduleEvery(40, _ -> {
            this.profileTracker.pollProfileMode();
            this.boosterCookieTracker.pollTabWidget();
        });
        return flipProductContext;
    }

    private void initializeBazaarFeatures(ConfigStore configStore) {
        new BazaarChatManager(this.boosterCookieTracker::allowsRemoteAccess);
        new ClaimableOrderIndicator(this.orderManager);
        this.orderProtectionManager = new OrderProtectionManager(this.bazaarData);
        this.bazaarProductContext = new BazaarProductContext(this.bazaarData);
        new ProductInformation(this.bazaarData, this.bazaarProductContext, this.npcPricing, this.profileTracker,
            () -> configStore.config().productInfo);
        new NativeOrderBookHint(this.bazaarProductContext, this.orderManager,
            () -> configStore.config().orderBookHints);
        this.orderActions = new BazaarOrderActions(this.bazaarData, this.boosterCookieTracker::allowsRemoteAccess);
    }

    private DailyLimitComponent initializeWidgetsAndUi(
        ConfigStore configStore,
        FlipProductContext flipProductContext
    ) {
        this.bookmarks = new BookmarkComponent(
            this.bazaarData,
            this.bazaarProductContext,
            this.orderManager,
            () -> configStore.config().widgets.bookmarks,
            this.profileConfig,
            productId -> this.profileTracker.effectiveMode().canTradeOnBazaar(productId),
            this.boosterCookieTracker::allowsRemoteAccess);
        this.orderValue = new OrderValueComponent();
        var dailyLimit = new DailyLimitComponent(this.profileConfig, this.utcDayTracker);
        this.dailyLimit = dailyLimit;
        this.orderPresets = new OrderPresetsComponent(
            this.bazaarData, this.bazaarProductContext, this.clipboardTracker, this.purseTracker,
            this.profileConfig);
        var orderBookPrice = new OrderBookPriceComponent(
            this.bazaarProductContext,
            flipProductContext,
            this.flipSubmissionTracker);

        var sessionProvider = new DefaultWidgetSessionProvider(
            this.bazaarData,
            this.bazaarProductContext,
            orderBookPrice);
        var ordersWidgetData = new MemoizedWidgetDataSource<>(new OrdersWidgetData(
            this.bazaarData, this.orderManager, this.tooltipProvider));
        var orderBookWidgetData = new MemoizedWidgetDataSource<>(
            new OrderBookWidgetData(this.bazaarData, this.orderManager));
        var toggleHudKey = BtrBzWidgetKeybinds.registerMapping();
        var bazaarOrdersWidgetDefinition = BazaarOrdersWidgetDefinition.create(
            ordersWidgetData, toggleHudKey::getTranslatedKeyMessage,
            () -> configStore.config().widgets.bazaarOrders);
        var trackedOrdersWidgetDefinition = TrackedOrdersWidgetDefinition.create(
            ordersWidgetData, this.orderManager, () -> configStore.config().widgets.trackedOrders);
        var orderValueWidgetDefinition = OrderValueWidgetDefinition.create(
            this.orderValue, () -> configStore.config().widgets.orderValue);
        var orderBookPriceWidgetDefinition = OrderBookPriceWidgetDefinition.create(
            orderBookWidgetData, orderBookPrice, () -> configStore.config().widgets.orderBookPrice,
            () -> configStore.config().orderBookHints);
        var bookmarksWidgetDefinition = BookmarksWidgetDefinition.create(
            this.bookmarks, () -> configStore.config().widgets.bookmarks);
        var orderPresetsWidgetDefinition = OrderPresetsWidgetDefinition.create(
            this.orderPresets,
            () -> configStore.config().widgets.orderPresets,
            this.profileConfig,
            this::openPresetSetsFromWidgetManager);
        var dailyLimitWidgetDefinition = DailyLimitWidgetDefinition.create(
            dailyLimit, () -> configStore.config().widgets.orderLimit, this.profileConfig);
        var productContextWidgetDefinition = ProductContextWidgetDefinition.create(
            this.bazaarData, () -> configStore.config().widgets.productContext);
        var alertsWidgetDefinition = AlertsWidgetDefinition.create(
            this.alertManager,
            this.bazaarData,
            () -> configStore.config().widgets.alerts,
            () -> this.scheduleAlertScreen(AlertScreen::openInbox),
            productId -> this.profileTracker.effectiveMode().canTradeOnBazaar(productId),
            this.boosterCookieTracker::allowsRemoteAccess,
            this.profileTracker.modeChanges(),
            this.boosterCookieTracker.changes());
        var widgetRegistry = WidgetRegistry.of(
            bazaarOrdersWidgetDefinition,
            trackedOrdersWidgetDefinition,
            orderValueWidgetDefinition,
            orderBookPriceWidgetDefinition,
            bookmarksWidgetDefinition,
            orderPresetsWidgetDefinition,
            dailyLimitWidgetDefinition,
            productContextWidgetDefinition,
            alertsWidgetDefinition);
        var widgetStateStore = new WidgetStateStore(() -> configStore.config().widgets, configStore::save);
        this.widgetRuntime = new WidgetRuntime(widgetRegistry, widgetStateStore, sessionProvider, this.runtime);

        this.coflnetClient = new CoflnetHistoryClient();
        this.itemInfoController = new ItemInfoController(
            this.bazaarData,
            this.npcPricing,
            this.profileTracker,
            this.coflnetClient,
            this.runtime,
            this.bazaarProductContext,
            () -> configStore.config().itemInfo,
            configStore::save,
            this.orderManager,
            () -> configStore.config().orderBookHints,
            this.profileConfig::effectiveTax,
            this.boosterCookieTracker::allowsRemoteAccess,
            () -> this.boosterCookieTracker.changes().revision(),
            this.activation::isSkyBlockConfirmed);
        this.itemInfoController.onOpenAlert((parent, product) -> {
            var screen = this.createAlertScreen(parent);
            if (parent instanceof ItemInfoScreen info) {
                screen.attachParentLifecycle(info::isSessionCurrent, info::closeOwnedSession);
            }
            screen.preselectProduct(product, true);
            GameUtils.setScreen(screen);
        });
        new AlertShortcut(
            this.bazaarProductContext,
            productId -> this.profileTracker.effectiveMode().canTradeOnBazaar(productId),
            (parent, product) -> {
                var screen = this.createAlertScreen(parent);
                screen.preselectProduct(product);
                return screen;
            });

        this.configScreen = new ConfigScreen(this.widgetRuntime, this.activation, this.profileConfig,
            this.profileTracker,
            this.tooltipProvider,
            () -> orderBookPriceWidgetDefinition.getConfigHandle().invalidate("order-book hints changed"),
            this::createAlertScreen,
            parent -> this.createPresetSetsScreen(() -> parent, false));
        var hudHint = new BazaarHudHintController(
            bazaarOrdersWidgetDefinition.getConfigHandle(),
            toggleHudKey::getTranslatedKeyMessage,
            configStore::save);
        HudWidgetBridge.register(
            Identifier.fromNamespaceAndPath(MOD_ID, "widgets_hud"),
            this.widgetRuntime.createHudHost(),
            hudHint::onWidgetRendered);
        Commands.registerAll(this.bazaarData, this.neuIndex, this.npcPricing, this.widgetRuntime,
            this.orderManager, this.profileConfig,
            this.profileTracker,
            this.alertManager,
            () -> this.scheduleAlertScreen(_ -> {}),
            this::scheduleProfileManagementScreen,
            this::schedulePresetSetsScreen,
            this.itemInfoController::openFromCommand,
            this.configScreen::open,
            this::setEnabled);
        BtrBzWidgetKeybinds.registerHandler(
            toggleHudKey, bazaarOrdersWidgetDefinition, widgetStateStore, hudHint::dismiss);
        return dailyLimit;
    }

    private void registerLifecycleAndEventWiring(
        ConfigStore configStore,
        FlipProductContext flipProductContext,
        DailyLimitComponent dailyLimit
    ) {
        this.orderManager.afterOrderSync(snapshot -> {
            var trackedOrders = this.orderManager.getTrackedOrders();
            this.highlightManager.sync(trackedOrders, snapshot);
            this.orderValue.sync(snapshot);
        });

        Consumer<OutstandingOrderInfo> addOutstanding = setOrderInfo -> {
            this.orderManager.addOutstandingOrder(setOrderInfo);
            log.trace(
                "Stored outstanding order for {}x {}", setOrderInfo.volume(),
                setOrderInfo.productName());
        };

        this.orderProtectionManager.onSetOrder((stack, pendingOrderData) -> {
            this.orderActions.observeAcceptedConfirmation();
            pendingOrderData.ifPresentOrElse(
                data -> addOutstanding.accept(data.orderInfo()),
                () -> {
                    OutstandingOrderInfo parsed;
                    try {
                        parsed = OrderInfoParser.parseSetOrderItem(stack, this.bazaarData);
                    } catch (RuntimeException err) {
                        log.warn("Failed to parse confirm item", err);
                        return;
                    }
                    addOutstanding.accept(parsed);
                });
        });

        this.bazaarData.addListener(this.alertManager::onBazaarUpdate);
        this.bazaarData.addListener(this.orderManager::onBazaarUpdate);

        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            log.info(
                "BtrBz client shutdown started (active={}, generation={})",
                this.activation.isActive(),
                this.runtime.sessionGeneration());
            this.drainPendingDisconnectCleanup(configStore);
            this.profileTracker.onLocation(Optional.empty());
            this.boosterCookieTracker.onLocation(Optional.empty());
            this.runtime.deactivate();
            configStore.save();
            configStore.flushSync();
            closeQuietly("bazaarPoller", this.bazaarPoller);
            closeQuietly("bazaarData", this.bazaarData);
            closeQuietly("coflnetClient", this.coflnetClient);
            closeQuietly("npcPricing", this.npcPricing);
            closeQuietly("neuIndex", this.neuIndex);
            closeQuietly("neuRepositoryClient", this.neuRepositoryClient);
            closeQuietly("httpClient", this.httpClient);
        });
        ClientPlayConnectionEvents.DISCONNECT.register(
            (handler, client) -> this.scheduleDisconnectCleanup(client, configStore));
        ClientTickDispatcher.scheduleEvery(1, _ -> {
            this.drainPendingDisconnectCleanup(configStore);
            this.boosterCookieTracker.drainPendingDisconnect();
        });

        this.flipHelper = new FlipHelper(
            this.bazaarData,
            flipProductContext,
            this.flipSubmissionTracker,
            this.orderManager);

        this.messageDispatcher.on(BazaarMessage.OrderFlipped.class, this.flipHelper::handleFlipped);
        this.messageDispatcher.on(BazaarMessage.OrderFilled.class, this.orderManager::handleOrderFilled);
        this.messageDispatcher.on(BazaarMessage.OrderSetup.class, this.orderManager::confirmOutstanding);

        this.messageDispatcher.on(
            BazaarMessage.InstaBuy.class,
            info -> dailyLimit.onTransaction(info.total()));
        this.messageDispatcher.on(
            BazaarMessage.InstaSell.class, info -> dailyLimit
                .onTransaction(info.total() * (1 - this.profileConfig.effectiveTax() / 100)));
        this.messageDispatcher.on(
            BazaarMessage.OrderSetup.class,
            info -> dailyLimit.onTransaction(info.total()));

        this.bazaarData.addConversionEventListener(this::handleConversionEvent);
        ClientLifecycleEvents.CLIENT_STARTED.register(client -> {
            this.bazaarData.loadConversions();
            this.bazaarData.prewarmStackFixer();
            this.npcPricing.loadCachedAsync();
            this.neuIndex.loadCachedAsync();
        });

        var textRevisionId = Identifier.fromNamespaceAndPath(MOD_ID, "text_render_revision");
        var clientResources = ResourceLoader.get(PackType.CLIENT_RESOURCES);

        clientResources.registerReloadListener(textRevisionId, new PreparableReloadListener() {
            @Override
            public CompletableFuture<Void> reload(
                SharedState sharedState,
                Executor backgroundExecutor,
                PreparationBarrier barrier,
                Executor gameExecutor
            ) {
                return barrier.wait(null)
                    .thenRunAsync(TextRenderRevision::invalidate, gameExecutor);
            }
        });

        clientResources.addListenerOrdering(
            ResourceReloaderKeys.AFTER_VANILLA, textRevisionId);

        ScreenTracker.registerOnClose(
            info -> info.inMenu(BazaarMenuType.OrderOptions),
            _ -> this.orderManager.clearActiveOrderSelection());

        ScreenTracker.registerOnLoaded(
            info -> info.inMenu(BazaarMenuType.Item),
            (_, inv) -> {
                var sellInstantly = inv.items.get(BazaarTaxDetector.SELL_INSTANTLY_SLOT);
                if (sellInstantly == null || sellInstantly.isEmpty()) {
                    return;
                }
                BazaarTaxDetector.observe(
                    sellInstantly.getHoverName().getString(),
                    GameUtils.getLore(sellInstantly),
                    this.profileConfig);
            });

        ScreenTracker.registerOnLoaded(
            info -> info.inMenu(BazaarMenuType.Orders),
            (info, inv) -> {
                var parsed = inv.items
                    .entrySet()
                    .stream()
                    .filter(entry -> GameUtils.orderScreenNonOrderItemsFilter(entry.getValue()))
                    .map(entry -> OrderInfoParser
                        .parseOrderInfo(entry.getValue(), entry.getKey(), this.bazaarData))
                    .flatMap(Optional::stream)
                    .toList();

                this.orderManager.syncOrders(parsed);
            });

        this.profileTracker.register();
        this.boosterCookieTracker.register();
        new SkyBlockDetector(this.activation, server -> {
            this.profileTracker.onLocation(server);
            this.boosterCookieTracker.onLocation(server);
            if (server.isEmpty() && this.runtime.isRunning()) {
                // Normal deactivation already cleared facts. Always-active sessions survive context loss.
                this.runtime.resetSession();
            }
        }).register();
        this.activation.refresh();
    }

    private AlertScreen createAlertScreen(@Nullable Screen parent) {
        return new AlertScreen(
            parent,
            this.bazaarData,
            this.alertManager,
            this.runtime,
            this.itemInfoController::open,
            productId -> this.profileTracker.effectiveMode().canTradeOnBazaar(productId),
            this.boosterCookieTracker::allowsRemoteAccess,
            this.profileTracker.modeChanges(),
            this.boosterCookieTracker.changes());
    }

    private void scheduleAlertScreen(Consumer<AlertScreen> configure) {
        Minecraft.getInstance().schedule(() -> {
            var screen = this.createAlertScreen(GameUtils.screen());
            configure.accept(screen);
            GameUtils.setScreen(screen);
        });
    }

    private void scheduleProfileManagementScreen() {
        Minecraft.getInstance().schedule(() -> GameUtils.setScreen(new ProfileManagementScreen(
            null,
            this.profileConfig,
            this.profileTracker,
            mutatedDomain -> {
                if (mutatedDomain == null || mutatedDomain == ProfileConfig.Domain.ProfileMode) {
                    this.profileTracker.refreshModePreference();
                }
            })));
    }

    private PresetSetsScreen createPresetSetsScreen(Supplier<@Nullable Screen> returnScreenFactory, boolean isolated) {
        var config = isolated ? ProfileConfig.isolated() : this.profileConfig;
        Runnable onMutated = isolated
            ? () -> {}
            : () -> this.widgetRuntime.invalidateWidgetContent(
                OrderPresetsWidgetDefinition.ID,
                "preset groups updated in editor");
        return new PresetSetsScreen(returnScreenFactory, this.bazaarData, config, onMutated);
    }

    private void openPresetSetsFromWidgetManager(boolean isolated) {
        var current = GameUtils.screen();
        Supplier<@Nullable Screen> returnFactory = current instanceof WidgetManagementScreen manager
            ? () -> this.widgetRuntime.recreateManagementScreenForWidget(manager, OrderPresetsWidgetDefinition.ID)
            : () -> containerReturnScreen(current);
        GameUtils.setScreen(this.createPresetSetsScreen(returnFactory, isolated));
    }

    private static @Nullable Screen containerReturnScreen(@Nullable Screen screen) {
        if (!(screen instanceof AbstractContainerScreen<?> container)) {
            return null;
        }
        var player = Minecraft.getInstance().player;
        return player != null && player.containerMenu == container.getMenu() ? container : null;
    }

    private void schedulePresetSetsScreen() {
        Minecraft.getInstance().schedule(() -> GameUtils.setScreen(
            this.createPresetSetsScreen(() -> null, false)));
    }

    private void initializeDataComponents() {
        BOOKMARKED = Registry.register(
            BuiltInRegistries.DATA_COMPONENT_TYPE,
            Identifier.fromNamespaceAndPath(BtrBz.MOD_ID, "bookmarked"),
            DataComponentType.<Boolean>builder().persistent(Codec.BOOL).build());
        CLAIMABLE = Registry.register(
            BuiltInRegistries.DATA_COMPONENT_TYPE,
            Identifier.fromNamespaceAndPath(BtrBz.MOD_ID, "claimable"),
            DataComponentType.<Boolean>builder().networkSynchronized(ByteBufCodecs.BOOL).build());
    }

    private void onActivationChanged(boolean active) {
        if (active) {
            this.runtime.activate();
        } else {
            this.runtime.deactivate();
        }
        this.profileTracker.refreshEnabled();
        this.boosterCookieTracker.refreshEnabled();
    }

    private void scheduleDisconnectCleanup(Minecraft client, ConfigStore configStore) {
        this.disconnectCleanupPending.set(true);
        client.execute(() -> this.drainPendingDisconnectCleanup(configStore));
    }

    private void drainPendingDisconnectCleanup(ConfigStore configStore) {
        if (!this.disconnectCleanupPending.get() || !this.disconnectCleanupPending.compareAndSet(true, false)) {
            return;
        }
        this.boosterCookieTracker.drainPendingDisconnect();
        this.neuIndex.drainPendingClientWork();
        this.npcPricing.drainPendingClientWork();
        this.bazaarData.drainPendingConversionWork();
        this.lastLegacyPromptProfileId = null;
        this.alertDelivery.disconnect();
        this.toastNotifications.invalidate();
        SoundUtil.invalidatePending();
        configStore.flushSync();
    }

    private void startSession() {
        this.drainPendingDisconnectCleanup(ConfigStore.get());
        this.marketHibernationAnnounced = false;
        log.info("BtrBz features activated (generation={})", this.runtime.sessionGeneration());
        this.utcDayTracker.start();
        this.clipboardTracker.initialize();
        this.clipboardTracker.start();
        this.purseTracker.start();
        this.npcPricing.onSessionStarted();
        this.neuIndex.onSessionStarted();
        this.bazaarData.drainPendingConversionWork();
        this.bazaarPoller.start();
        log.debug(
            "Activation lifecycle started: trackers active, profileMode={}, marketDataAvailable={}",
            this.profileTracker.effectiveMode(),
            this.bazaarData.hasMarketData());
        if (!this.automaticConversionRefreshStarted) {
            this.automaticConversionRefreshStarted = true;
            this.bazaarData.refreshConversions(false);
        }
        this.prewarmSessionProductStacks();
    }

    private void onProfileModeChanged(ProfileMode mode) {
        if (this.bookmarks != null) {
            this.bookmarks.onProfileModeChanged();
        }
    }

    private void onBoosterCookieStateChanged(BoosterCookieTracker.State state) {
        boolean remoteAllowed = state != BoosterCookieTracker.State.Inactive;
        if (this.orderActions != null) {
            this.orderActions.onRemoteAccessChanged(remoteAllowed);
        }
        if (this.bookmarks != null) {
            this.bookmarks.onRemoteAccessChanged();
        }
    }

    private void onProfileScopeChanged(ProfileConfig.Scope scope) {
        this.drainPendingDisconnectCleanup(ConfigStore.get());
        if (scope instanceof ProfileConfig.Scope.OutsideSkyBlock) {
            this.lastLegacyPromptProfileId = null;
        }
        if (this.profileTracker != null) {
            this.profileTracker.refreshModePreference();
        }
        if (this.bookmarks != null) {
            this.bookmarks.onProfileScopeChanged();
        }
        if (this.dailyLimit != null) {
            this.dailyLimit.onProfileScopeChanged();
        }
        if (this.orderPresets != null) {
            this.orderPresets.onProfileScopeChanged();
        }
        if (this.runtime != null && this.runtime.isRunning()) {
            this.prewarmSessionProductStacks();
        }
        if (scope instanceof ProfileConfig.Scope.Verified verified) {
            this.maybePromptLegacyImport(verified.profileId());
        }
    }

    private void maybePromptLegacyImport(UUID profileId) {
        if (!this.profileConfig.shouldPromptLegacyImport()) {
            this.lastLegacyPromptProfileId = null;
            return;
        }
        if (profileId.equals(this.lastLegacyPromptProfileId) || Minecraft.getInstance().player == null) {
            return;
        }
        this.lastLegacyPromptProfileId = profileId;
        String profileLabel = this.profileConfig.displayLabel(profileId);
        String summary = this.profileConfig.legacySummary();

        var message = Notifier.prefix()
            .append(Component.literal("Previous settings found"
                + (summary.isBlank() ? "." : " (" + summary + ")."))
                .withStyle(UiStyles.label()))
            .append(Component.literal("\n  "))
            .append(Component.literal("[Apply to " + profileLabel + "]")
                .withStyle(UiStyles.action())
                .withStyle(style -> style
                    .withClickEvent(new RunCommand("/btrbz profile legacy apply " + profileId))
                    .withHoverEvent(new ShowText(Component.literal(
                        "Apply these settings to " + profileLabel
                            + " right away. Your backup stays available in /btrbz profile.")))))
            .append(Component.literal("  "))
            .append(Component.literal("[Dismiss]")
                .withStyle(UiStyles.muted())
                .withStyle(style -> style
                    .withClickEvent(new RunCommand("/btrbz profile legacy dismiss"))
                    .withHoverEvent(new ShowText(Component.literal(
                        "Dismiss this reminder. Your backup stays available in /btrbz profile.")))))
            .append(Component.literal("  "))
            .append(Component.literal("[Review]")
                .withStyle(UiStyles.heading())
                .withStyle(style -> style
                    .withClickEvent(new RunCommand("/btrbz profile"))
                    .withHoverEvent(new ShowText(Component.literal(
                        "Open SkyBlock Profiles to inspect and copy settings.")))));
        Notifier.notifyPlayer(message);
    }

    private void onNewProfileDiscovered(ProfileConfig.NewProfileEvent event) {
        if (Minecraft.getInstance().player == null) {
            return;
        }
        String label = this.profileConfig.displayLabel(event.profileId());

        var message = Notifier.prefix()
            .append(Component.literal("New SkyBlock profile detected: " + label + " (following shared defaults).")
                .withStyle(UiStyles.label()))
            .append(Component.literal(" "))
            .append(Component.literal("[Open Profiles]")
                .withStyle(UiStyles.action())
                .withStyle(style -> style
                    .withClickEvent(new RunCommand("/btrbz profile"))
                    .withHoverEvent(new ShowText(Component.literal(
                        "Open SkyBlock Profiles to copy settings from another profile.")))));
        Notifier.notifyPlayer(message);
    }

    private void prewarmSessionProductStacks() {
        var cfg = ConfigStore.get().config();
        var ids = new ArrayList<String>();
        for (var bookmark : this.profileConfig.effectiveBookmarks()) {
            if (bookmark != null) {
                ids.add(bookmark.product().productId());
            }
        }
        for (var alert : cfg.alert.alerts) {
            if (alert != null && alert.product != null) {
                ids.add(alert.product.productId());
            }
        }
        for (var reached : cfg.alert.reachedAlerts) {
            if (reached != null && reached.alert() != null && reached.alert().product != null) {
                ids.add(reached.alert().product.productId());
            }
        }
        this.bazaarData.prewarmProductStacks(ids);
    }

    private void warnBazaarUnavailable(String message) {
        Notifier.notifyPlayer(Notifier.prefix()
            .append(Component.literal(message).withStyle(UiStyles.color(UiColor.Warning))));
    }

    private void hibernateMarket() {
        this.runtime.hibernate();
        if (!this.marketHibernationAnnounced) {
            this.marketHibernationAnnounced = true;
            this.warnBazaarUnavailable(
                "Bazaar API data is unavailable or outdated, market features are paused. Retrying automatically.");
        }
    }

    private void suspendMarketFeatures() {
        this.orderActions.cancelPendingReopen();
        this.orderPresets.cancelPendingPreset();
        this.flipHelper.cancelPendingFlip();
        this.widgetRuntime.disposeRuntimeWidgets();
    }

    private void endSession() {
        this.marketHibernationAnnounced = false;
        log.info("BtrBz features deactivated (generation={})", this.runtime.sessionGeneration());
        this.bazaarPoller.stop();
        this.npcPricing.onSessionEnded();
        this.neuIndex.onSessionEnded();
        this.utcDayTracker.close();
        this.clipboardTracker.close();
        this.resetSessionState();
        ConfigStore.get().flushSync();
        log.debug("Deactivation cleanup completed: trackers stopped and session UI cleared");
    }

    private void resetSessionState() {
        this.alertDelivery.disconnect();
        this.toastNotifications.invalidate();
        SoundUtil.invalidatePending();
        this.suspendMarketFeatures();
        this.purseTracker.close();
        this.orderActions.resetSession();
        this.orderManager.cancelOutstandingOrders();
        this.orderManager.resetTrackedOrders();
        this.orderPresets.cancelTransaction();
        this.flipHelper.resetWorkflow();
        this.flipSubmissionTracker.clear();
        this.bazaarProductContext.clear();
        this.bazaarData.clearProductStackCache();
        this.highlightManager.clear();
        this.orderValue.clear();
        ScreenTracker.get().discard();
        if (this.itemInfoController != null) {
            this.itemInfoController.close();
        }
        if (this.runtime.isRunning()) {
            this.purseTracker.start();
        }
        log.debug("Session state reset: generation={}", this.runtime.sessionGeneration());
    }

    private void notifyProfileNotice(ProfileTracker.Notice notice) {
        var message = Notifier.prefix().append(Component.literal(notice.message())
            .withStyle(switch (notice.action()) {
                case OfferReset -> UiStyles.color(UiColor.Warning);
                case SwitchToNormal -> UiStyles.label();
                case None -> UiStyles.color(UiColor.Success);
            }));
        if (notice.action() == ProfileTracker.Notice.Action.OfferReset) {
            message.append(Component.literal(" "))
                .append(Component.literal("[Reset session]").withStyle(style -> style
                    .withColor(UiStyles.palette().warning() & 0xFFFFFF)
                    .withUnderlined(true)
                    .withClickEvent(new RunCommand("/btrbz profile reset"))
                    .withHoverEvent(new ShowText(Component.literal("Clear tracked orders and pending actions")))));
        } else if (notice.action() == ProfileTracker.Notice.Action.SwitchToNormal) {
            String scopeToken = this.profileConfig.verifiedProfileId()
                .map(UUID::toString)
                .orElse(ProfileCommand.DETECTED_IRONMAN_SCOPE_TOKEN);
            message.append(Component.literal(" "))
                .append(Component.literal("[Use Normal mode]").withStyle(style -> style
                    .withColor(UiStyles.palette().accent() & 0xFFFFFF)
                    .withUnderlined(true)
                    .withClickEvent(new RunCommand("/btrbz profile mode normal " + scopeToken))
                    .withHoverEvent(new ShowText(Component.literal(
                        "Switch BtrBz to Normal mode to show all Bazaar features")))));
        }
        Notifier.notifyPlayer(message);
    }

    private boolean inClipboardPresetContext(ScreenTracker.ScreenInfo current) {
        return isClipboardPresetContext(
            this.runtime != null && this.runtime.isMarketActive(),
            current.inMenu(BazaarMenuType.BuyOrderSetupVolume),
            current.getScreen() instanceof SignEditScreen || GameUtils.screen() instanceof SignEditScreen,
            this.orderPresets != null && this.orderPresets.inTransaction(),
            ScreenTracker.get().getPrevInfo().inMenu(BazaarMenuType.BuyOrderSetupVolume));
    }

    static boolean isClipboardPresetContext(
        boolean active,
        boolean inBuyOrderSetupVolume,
        boolean inSignScreen,
        boolean inPresetTransaction,
        boolean previousBuyOrderSetupVolume
    ) {
        if (!active) {
            return false;
        }
        if (inBuyOrderSetupVolume) {
            return true;
        }
        return inSignScreen && (inPresetTransaction || previousBuyOrderSetupVolume);
    }

    static Optional<ConversionNotice> manualRefreshSuccessNotice(ConversionEvent event) {
        if (event.kind() != ConversionEvent.Kind.RefreshSuccess || !event.manual()) {
            return Optional.empty();
        }
        if (!event.message().isBlank()) {
            return Optional.of(new ConversionNotice(event.message(), Level.Warn));
        }
        return Optional.of(new ConversionNotice(
            event.changed()
                ? "Updated Bazaar conversion index"
                : "Bazaar conversion index is already up to date",
            Level.Info));
    }

    record ConversionNotice(String message, Level level) {}

    private void handleConversionEvent(ConversionEvent event) {
        if (!event.manual() && !BtrBz.isRunning()) {
            return;
        }
        switch (event.kind()) {
            case LoadFailure -> MessageQueue.sendOrQueue(
                "Failed to load Bazaar catalog, some features may not work as expected. "
                    + "Try /btrbz data refresh.",
                Level.Error);
            case RefreshAlreadyRunning -> {
                if (event.manual()) {
                    MessageQueue.sendOrQueue("Bazaar conversion refresh is already running", Level.Info);
                }
            }
            case RefreshSuccess -> manualRefreshSuccessNotice(event)
                .ifPresent(notice -> MessageQueue.sendOrQueue(notice.message(), notice.level()));
            case PersistFailure -> {
                if (event.manual()) {
                    MessageQueue.sendOrQueue("Updated Bazaar conversions, but failed to cache them locally",
                        Level.Warn);
                }
            }
            case RefreshFailure -> {
                if (event.manual()) {
                    MessageQueue.sendOrQueue(
                        "Failed to refresh Bazaar conversions: " + event.message(),
                        Level.Warn);
                    return;
                }

                MessageQueue.sendOrQueue(
                    "BtrBz could not refresh Bazaar catalog, using bundled/cache data. "
                        + "Run /btrbz data status for details.",
                    Level.Warn);
            }
        }
    }

    private static void closeQuietly(String name, @Nullable AutoCloseable resource) {
        if (resource == null) {
            return;
        }
        try {
            resource.close();
        } catch (Exception err) {
            log.warn("Failed to close {} during client shutdown", name, err);
        }
    }
}
