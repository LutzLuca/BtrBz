package com.github.lutzluca.btrbz.core.iteminfo;

import com.github.lutzluca.btrbz.compat.mc.InputCompat;
import com.github.lutzluca.btrbz.compat.mc.PlatformCompat;
import com.github.lutzluca.btrbz.core.orderbook.OrderBookHintConfig;
import com.github.lutzluca.btrbz.core.runtime.ProfileMode;
import com.github.lutzluca.btrbz.core.trackedorders.TrackedOrderManager.TrackedOrderSnapshot;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.kit.UiAlign;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiInsets;
import com.github.lutzluca.btrbz.core.ui.kit.UiItem;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitButton;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitSegmentedControl;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitSegmentedControl.Segment;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitSurfaces;
import com.github.lutzluca.btrbz.core.ui.kit.UiLabel;
import com.github.lutzluca.btrbz.core.ui.kit.UiScreen;
import com.github.lutzluca.btrbz.core.ui.kit.UiScrollView;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.kit.UiSurface;
import com.github.lutzluca.btrbz.core.ui.style.UiIcons;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.orderbook.OrderBookDepthTable;
import com.github.lutzluca.btrbz.core.widgets.orderbook.OrderBookDepthTable.DepthMode;
import com.github.lutzluca.btrbz.core.widgets.orderbook.OrderBookWidgetData;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.IndexedProduct;
import com.github.lutzluca.btrbz.data.LiveProductSnapshot;
import com.github.lutzluca.btrbz.data.npc.NpcItemCatalog;
import com.github.lutzluca.btrbz.utils.GameUtils;
import com.github.lutzluca.btrbz.utils.Notifier;
import com.github.lutzluca.btrbz.utils.Utils;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Unified Item Info screen combining live Order Book inspection, quantity depth quotes,
 * NPC valuation, and Coflnet price history.
 *
 * <p>Keeps fixed header, live quotes, navigation bar, and footer mounted while swapping only
 * the body slot between Order Book, History, NPC Valuation, and inline Product Search.
 */
public final class ItemInfoScreen extends UiScreen {
    private final @Nullable Screen parent;
    private final BazaarData market;
    private final Supplier<NpcItemCatalog> npcCatalog;
    private final LongSupplier npcCatalogRevision;
    private final Supplier<ProfileMode> profileMode;
    private final LongSupplier profileModeRevision;
    private final ItemInfoSession session;
    private final ItemInfoConfig config;
    private final Runnable save;
    private final Supplier<List<TrackedOrderSnapshot>> trackedOrders;
    private final OrderBookHintConfig hints;
    private final DoubleSupplier sellTaxPercent;
    private final boolean copyAndReturn;
    private final @Nullable BiConsumer<Screen, IndexedProduct> openAlert;
    private final BooleanSupplier remoteBazaarAccess;
    private final LongSupplier remoteBazaarAccessRevision;
    private final BooleanSupplier inSkyBlock;
    private final boolean openedFromBazaar;
    private final @Nullable String openedBazaarProductId;

    private final LiveQuoteStrip quotes = new LiveQuoteStrip();
    private final DepthQuotePanel quotePanel;
    private final OrderBookDepthTable bookTable;
    private final HistoryView historyView;
    private final UiLabel statusLabel = new UiLabel(Component.empty(), UiTokens.colors().textMuted());

    private Tab activeTab;
    private boolean searching;
    private String searchQuery;
    private int innerWidth;
    private int bodyHeight;
    private int copiedTicks;
    private String copiedPriceText = "";
    private int ageTicks;
    private boolean dirty = true;
    private boolean openingExternalLink;
    private boolean openingChildScreen;

    private @Nullable UiFlow headerTitleSlot;
    private @Nullable UiKitButton openBazaarButton;
    private @Nullable UiKitButton alertShortcutButton;
    private @Nullable UiKitButton searchToggleButton;
    private @Nullable UiFlow navRow;
    private @Nullable UiKitSegmentedControl<Tab> tabControl;
    private @Nullable UiKitSegmentedControl<DepthMode> depthControl;
    private @Nullable UiKitButton ordersToggleButton;
    private @Nullable UiKitButton quoteToggleButton;
    private @Nullable UiFlow bodySlot;
    private @Nullable UiFlow footerRow;
    private @Nullable UiScrollView bookScroll;
    private @Nullable ItemInfoSearchView searchControls;
    private @Nullable UiKitButton coflnetButton;

    private boolean headerRendered;
    private @Nullable ItemInfoTarget renderedHeaderTarget;
    private long renderedHeaderIndexRevision = -1L;
    private Optional<LiveProductSnapshot> renderedBookLive = Optional.empty();
    private List<TrackedOrderSnapshot> renderedBookOrders = List.of();
    private @Nullable DepthMode renderedDepthMode;
    private boolean renderedShowOrders;
    private int renderedBookHeight = -1;
    private boolean mountedBazaarBody;
    private long renderedNpcRevision = -1L;
    private long renderedProfileRevision = -1L;
    private long renderedRemoteAccessRevision = -1L;
    private int renderedQuoteQuantity = -1;
    private double renderedSellTax = Double.NaN;
    private boolean renderedQuoteBazaar;
    private boolean renderedQuoteAllowSell;
    private @Nullable ItemInfoTarget renderedQuoteTarget;
    private Optional<LiveProductSnapshot> renderedQuoteLive = Optional.empty();

    public ItemInfoScreen(
        @Nullable Screen parent,
        BazaarData market,
        Supplier<NpcItemCatalog> npcCatalog,
        LongSupplier npcCatalogRevision,
        Supplier<ProfileMode> profileMode,
        LongSupplier profileModeRevision,
        ItemInfoSession session,
        ItemInfoConfig config,
        Runnable save,
        Supplier<List<TrackedOrderSnapshot>> trackedOrders,
        OrderBookHintConfig hints,
        DoubleSupplier sellTaxPercent,
        String initialSearch,
        Tab initialTab,
        @Nullable BiConsumer<Screen, IndexedProduct> openAlert
    ) {
        this(
            parent,
            market,
            npcCatalog,
            npcCatalogRevision,
            profileMode,
            profileModeRevision,
            session,
            config,
            save,
            trackedOrders,
            hints,
            sellTaxPercent,
            initialSearch,
            initialTab,
            openAlert,
            () -> true,
            () -> 0L,
            () -> true,
            false,
            null);
    }

    public ItemInfoScreen(
        @Nullable Screen parent,
        BazaarData market,
        Supplier<NpcItemCatalog> npcCatalog,
        LongSupplier npcCatalogRevision,
        Supplier<ProfileMode> profileMode,
        LongSupplier profileModeRevision,
        ItemInfoSession session,
        ItemInfoConfig config,
        Runnable save,
        Supplier<List<TrackedOrderSnapshot>> trackedOrders,
        OrderBookHintConfig hints,
        DoubleSupplier sellTaxPercent,
        String initialSearch,
        Tab initialTab,
        @Nullable BiConsumer<Screen, IndexedProduct> openAlert,
        BooleanSupplier remoteBazaarAccess,
        LongSupplier remoteBazaarAccessRevision,
        BooleanSupplier inSkyBlock,
        boolean openedFromBazaar,
        @Nullable String openedBazaarProductId
    ) {
        super(Component.literal("Item Info"));
        this.parent = parent;
        this.market = Objects.requireNonNull(market, "market");
        this.npcCatalog = Objects.requireNonNull(npcCatalog, "npcCatalog");
        this.npcCatalogRevision = Objects.requireNonNull(npcCatalogRevision, "npcCatalogRevision");
        this.profileMode = Objects.requireNonNull(profileMode, "profileMode");
        this.profileModeRevision = Objects.requireNonNull(profileModeRevision, "profileModeRevision");
        this.session = Objects.requireNonNull(session, "session");
        this.config = Objects.requireNonNull(config, "config");
        this.save = Objects.requireNonNull(save, "save");
        this.trackedOrders = Objects.requireNonNull(trackedOrders, "trackedOrders");
        this.hints = Objects.requireNonNull(hints, "hints");
        this.sellTaxPercent = Objects.requireNonNull(sellTaxPercent, "sellTaxPercent");
        this.copyAndReturn = parent instanceof AbstractContainerScreen<?>;
        this.openAlert = openAlert;
        this.remoteBazaarAccess = Objects.requireNonNull(remoteBazaarAccess, "remoteBazaarAccess");
        this.remoteBazaarAccessRevision = Objects.requireNonNull(
            remoteBazaarAccessRevision, "remoteBazaarAccessRevision");
        this.inSkyBlock = Objects.requireNonNull(inSkyBlock, "inSkyBlock");
        this.openedFromBazaar = openedFromBazaar;
        this.openedBazaarProductId = openedBazaarProductId;
        this.searchQuery = initialSearch == null ? "" : initialSearch;
        this.activeTab = initialTab == null ? Tab.OrderBook : initialTab;
        this.searching = session.data().target() == null;
        this.renderedProfileRevision = this.profileModeRevision.getAsLong();
        this.renderedRemoteAccessRevision = this.remoteBazaarAccessRevision.getAsLong();

        this.quotePanel = new DepthQuotePanel(
            Math.max(1, config.quoteQuantity),
            qty -> {
                this.config.quoteQuantity = qty;
                this.save.run();
                this.dirty = true;
            },
            () -> {
                this.renderedQuoteTarget = null;
                this.dirty = true;
            });
        this.bookTable = new OrderBookDepthTable(this::onPriceClicked);
        this.historyView = new HistoryView(config, save, session::range, session::refreshHistory);
        this.session.historyVisible(this.canShowHistoryTab() && !this.searching && this.activeTab == Tab.History);
        this.session.onChanged(() -> this.dirty = true);
    }

    @Override
    protected void build(UiFlow root) {
        var palette = UiTokens.colors();
        root.surface(UiSurface.flat(palette.scrim()));
        root.alignment(UiAlign.Horizontal.CENTER, UiAlign.Vertical.CENTER);

        int panelWidth = Math.min(620, Math.max(240, this.width - 20));
        int panelHeight = Math.min(440, Math.max(220, this.height - 20));
        int padX = panelWidth < 400 ? 8 : 12;
        int padY = panelWidth < 400 ? 6 : 8;
        this.innerWidth = panelWidth - padX * 2;

        var panel = UiFlow.vertical(UiSizing.fixed(panelWidth), UiSizing.fixed(panelHeight));
        panel.padding(UiInsets.both(padX, padY));
        panel.gap(6);
        panel.surface(UiKitSurfaces.defaultPanel());
        root.child(panel);

        // Fixed header row: framed item icon + name on left, Open Bazaar + Alert bell + Search + Close on right.
        this.headerTitleSlot = UiFlow.horizontal(UiSizing.expand(), UiSizing.fixed(22))
            .gap(6)
            .verticalAlignment(UiAlign.Vertical.CENTER);
        this.openBazaarButton = UiKitButton.subtleIcon(
            UiIcons.BAZAAR, 9, Component.literal("Open in Bazaar (/bz)"), this::openInBazaar);
        this.openBazaarButton.visible(false);
        this.alertShortcutButton = UiKitButton.subtleIcon(
            UiIcons.BELL, 9, Component.literal("Create price or liquidity alert for this item"), this::openAlertEditor);
        this.alertShortcutButton.visible(false);
        this.searchToggleButton = UiKitButton.subtleWithIcon(UiIcons.SEARCH, 9, "Search", this::toggleSearch);
        var closeButton = UiKitButton.close(Component.literal("Close Item Info"), this::onClose);
        panel.child(UiFlow.row(
            this.headerTitleSlot,
            this.openBazaarButton,
            this.alertShortcutButton,
            this.searchToggleButton,
            closeButton).gap(6));

        // Compact single-band live quote strip.
        panel.child(this.quotes);

        // Navigation row: flat underline tabs on left, inline Order Book depth controls on right.
        this.tabControl = UiKitSegmentedControl.tabs(
            List.of(
                Segment.of(Tab.OrderBook, "Order book"),
                Segment.of(Tab.History, "History")),
            this.activeTab,
            this::selectTab);
        this.depthControl = UiKitSegmentedControl.content(
            List.of(
                Segment.of(DepthMode.Cumulative, "Depth", Component.literal("Cumulative depth bars")),
                Segment.of(DepthMode.Relative, "Bars", Component.literal("Per-level quantity bars")),
                Segment.of(DepthMode.Hidden, "Plain", Component.literal("Prices and quantities only"))),
            this.config.depth,
            mode -> {
                this.config.depth = mode;
                this.save.run();
                this.renderedDepthMode = null;
                this.dirty = true;
            });
        this.ordersToggleButton = UiKitButton.toggle("Order count", this.config.showOrders, () -> {
            this.config.showOrders = !this.config.showOrders;
            this.save.run();
            this.updateOrdersToggleStyle();
            this.renderedShowOrders = !this.config.showOrders;
            this.dirty = true;
        });
        this.ordersToggleButton.tooltip(Component.literal("Toggle order count column"));
        this.updateOrdersToggleStyle();

        this.quoteToggleButton = UiKitButton.toggle("Quote", this.config.showDepthQuote, () -> {
            this.config.showDepthQuote = !this.config.showDepthQuote;
            this.save.run();
            this.updateQuoteToggleStyle();
            this.mountActiveBody();
            this.dirty = true;
            this.refreshView();
        });
        this.quoteToggleButton.tooltip(Component.literal("Toggle quantity depth quote panel"));
        this.updateQuoteToggleStyle();

        this.navRow = UiFlow.horizontal(UiSizing.fill(), UiSizing.fixed(UiTokens.density().controlHeight()))
            .verticalAlignment(UiAlign.Vertical.CENTER)
            .gap(6);
        panel.child(this.navRow);

        this.bodySlot = UiFlow.vertical(UiSizing.fill(), UiSizing.expand())
            .horizontalAlignment(UiAlign.Horizontal.CENTER);
        panel.child(this.bodySlot);

        this.statusLabel.horizontalSizing(UiSizing.expand());
        this.coflnetButton = UiKitButton.subtleWithIcon(
            UiIcons.EXTERNAL_LINK, 7, "View on Coflnet", this::openCoflnetLink);
        this.coflnetButton.verticalSizing(UiSizing.fixed(16));
        this.footerRow = UiFlow.row(this.statusLabel, this.coflnetButton).gap(6);
        panel.child(this.footerRow);

        // Measure the fixed rows before sizing the search viewport or chart stack.
        Objects.requireNonNull(this.uiHost()).ensureLayout();
        this.bodyHeight = this.bodySlot.height();
        this.headerRendered = false;
        this.renderedHeaderTarget = null;
        this.renderedHeaderIndexRevision = -1L;
        this.renderedBookHeight = -1;
        this.renderedBookLive = Optional.empty();
        this.renderedQuoteTarget = null;
        this.mountActiveBody();
        this.refreshView();
    }

    @Override
    public void resize(int width, int height) {
        double bookOffset = this.bookScroll == null ? 0.0 : this.bookScroll.scrollOffset();
        var searchState = this.searchControls == null ? null : this.searchControls.saveViewState();
        super.resize(width, height);
        if (this.bookScroll != null) {
            this.bookScroll.restoreScrollOffset(bookOffset);
        }
        if (this.searchControls != null && searchState != null) {
            var host = this.uiHost();
            if (!searchState.searchFocused() && host != null) {
                host.focus(null);
            }
            this.searchControls.restoreViewState(searchState);
        }
    }

    private boolean canShowBazaarViews() {
        return this.session.bazaarAllowedForTarget();
    }

    private boolean canShowHistoryTab() {
        return this.canShowBazaarViews();
    }

    private void mountActiveBody() {
        var host = this.uiHost();
        if (host == null || this.bodySlot == null || this.navRow == null || this.searchToggleButton == null) {
            return;
        }
        var data = this.session.data();
        boolean hasTarget = data.target() != null;
        boolean showBazaar = this.canShowBazaarViews();
        this.mountedBazaarBody = showBazaar;

        boolean restoreTabFocus = !this.searching
            && showBazaar
            && this.tabControl != null
            && host.focused() == this.tabControl;
        boolean keepKeyboardFocus = host.isKeyboardFocusVisible();
        host.focus(null);
        this.bodySlot.clearChildren();
        this.navRow.clearChildren();
        this.searchControls = null;
        this.bookScroll = null;

        var palette = UiTokens.colors();
        this.quotes.visible(!this.searching && showBazaar);
        if (this.footerRow != null) {
            this.footerRow.visible(!this.searching && hasTarget);
        }
        if (this.coflnetButton != null) {
            this.coflnetButton.visible(showBazaar);
        }
        if (this.alertShortcutButton != null) {
            this.updateHeaderActions(data.target(), showBazaar);
        }
        host.ensureLayout();
        this.bodyHeight = this.bodySlot.height();
        this.searchToggleButton.message(Component.literal(this.searching && hasTarget ? "Back" : "Search")
            .withStyle(UiStyles.color(palette.textPrimary())));

        if (this.searching || !hasTarget) {
            this.navRow.child(new UiLabel(
                Component.literal("Find a Bazaar or SkyBlock item"), palette.textSecondary()));
            int resultHeight = Math.max(60, this.bodyHeight - 36);
            this.searchControls = new ItemInfoSearchView(
                this.market,
                this.npcCatalog,
                this.npcCatalogRevision,
                this.innerWidth,
                resultHeight,
                this.searchQuery,
                value -> this.searchQuery = value,
                this::selectTarget);
            var controls = this.searchControls;
            this.bodySlot.child(controls);
            if (host.isCapturingMouse()) {
                // Mouse dispatch focuses the Search button after its action returns.
                Minecraft.getInstance().schedule(() -> {
                    if (this.searchControls == controls && GameUtils.screen() == this) {
                        controls.focusSearch();
                    }
                });
            } else {
                controls.focusSearch();
            }
            return;
        }

        if (!showBazaar) {
            this.navRow.child(new UiLabel(Component.literal("Item Details"), palette.textPrimary()));
            var npcWrap = UiFlow.vertical(UiSizing.fill(), UiSizing.content())
                .padding(UiInsets.of(4, 0, 0, 0))
                .gap(6)
                .child(this.quotePanel);
            this.bookScroll = new UiScrollView(UiSizing.fill(), UiSizing.expand(), npcWrap)
                .scrollbarThickness(UiTokens.density().scrollbarThickness());
            this.bodySlot.child(this.bookScroll);
            host.ensureLayout();
            this.renderedQuoteTarget = null;
            return;
        }

        this.navRow.child(this.tabControl).child(UiFlow.spacer());
        if (this.activeTab == Tab.OrderBook) {
            if (this.depthControl != null && this.ordersToggleButton != null && this.quoteToggleButton != null) {
                if (this.innerWidth >= 460) {
                    this.navRow.child(this.depthControl)
                        .child(this.ordersToggleButton)
                        .child(this.quoteToggleButton);
                } else {
                    var controlsRow = UiFlow.row(
                        this.depthControl, this.ordersToggleButton, this.quoteToggleButton)
                        .gap(6)
                        .margins(UiInsets.of(2, 4, 0, 0));
                    this.bodySlot.child(controlsRow);
                }
            }
            var bookWrap = UiFlow.vertical(UiSizing.fill(), UiSizing.content())
                .padding(UiInsets.of(4, 0, 0, 0))
                .gap(6)
                .horizontalAlignment(UiAlign.Horizontal.CENTER);
            if (this.config.showDepthQuote) {
                bookWrap.child(this.quotePanel);
            }
            bookWrap.child(this.bookTable);
            this.bookScroll = new UiScrollView(UiSizing.fill(), UiSizing.expand(), bookWrap)
                .scrollbarThickness(UiTokens.density().scrollbarThickness());
            this.bodySlot.child(this.bookScroll);
            host.ensureLayout();
            this.renderedBookHeight = -1;
            this.renderedBookLive = Optional.empty();
            this.renderedQuoteTarget = null;
        } else {
            var historyScroll = new UiScrollView(UiSizing.fill(), UiSizing.fill(), this.historyView)
                .scrollbarThickness(UiTokens.density().scrollbarThickness());
            this.bodySlot.child(historyScroll);
        }
        if (restoreTabFocus) {
            host.focus(this.tabControl, keepKeyboardFocus);
        }
    }

    private void toggleSearch() {
        if (this.session.data().target() == null) {
            return;
        }
        this.searching = !this.searching;
        this.session.historyVisible(this.canShowHistoryTab() && !this.searching && this.activeTab == Tab.History);
        this.mountActiveBody();
        this.dirty = true;
        this.refreshView();
    }

    private void selectTab(Tab next) {
        if (!this.canShowBazaarViews()) {
            return;
        }
        if (this.activeTab == next && !this.searching) {
            return;
        }
        this.activeTab = next;
        this.searching = false;
        this.session.historyVisible(next == Tab.History);
        this.mountActiveBody();
        this.dirty = true;
        this.refreshView();
    }

    private void selectTarget(ItemInfoTarget target) {
        this.searching = false;
        this.copiedTicks = 0;
        this.bookTable.resetScroll();
        this.session.selectTarget(target);
        this.session.historyVisible(this.canShowHistoryTab() && this.activeTab == Tab.History);
        this.mountActiveBody();
        this.dirty = true;
        this.refreshView();
    }

    private void onPriceClicked(double price) {
        if (!this.session.isCurrent()) {
            return;
        }
        String formatted = Utils.formatDecimal(price, 1, false);
        Minecraft.getInstance().keyboardHandler.setClipboard(formatted);
        if (this.copyAndReturn) {
            this.onClose();
            return;
        }
        this.copiedPriceText = formatted;
        this.copiedTicks = 40;
        this.updateStatus(this.session.data());
    }

    private void openInBazaar() {
        var target = this.session.data().target();
        if (!this.session.isCurrent()
            || !this.canShowBazaarViews()
            || !this.inSkyBlock.getAsBoolean()
            || !this.remoteBazaarAccess.getAsBoolean()
            || target == null
            || target.bazaarProduct() == null) {
            return;
        }
        var indexed = this.market.resolveIndexedProduct(target.bazaarProduct());
        if (indexed.isEmpty()) {
            return;
        }
        var product = indexed.orElseThrow();
        if (this.openedFromBazaar && product.productId().equals(this.openedBazaarProductId)) {
            return;
        }
        var player = Minecraft.getInstance().player;
        if (this.parent instanceof AbstractContainerScreen<?> container
            && player != null
            && player.containerMenu == container.getMenu()
            && player.containerMenu != player.inventoryMenu) {
            player.closeContainer();
        }
        if (GameUtils.screen() == this) {
            GameUtils.setScreen(null);
        }
        GameUtils.runCommand("bz " + product.strippedName());
    }

    private void openAlertEditor() {
        var target = this.session.data().target();
        if (this.openAlert == null || target == null || target.bazaarProduct() == null || !this.session.isCurrent()) {
            return;
        }
        var indexed = this.market.resolveIndexedProduct(target.bazaarProduct());
        if (indexed.isEmpty()) {
            return;
        }
        this.openingChildScreen = true;
        try {
            this.openAlert.accept(this, indexed.orElseThrow());
        } finally {
            this.openingChildScreen = false;
        }
    }

    private void openCoflnetLink() {
        var product = this.session.data().product();
        if (!this.canShowBazaarViews()
            || product == null
            || product.bazaarProductId().isEmpty()
            || !this.session.isCurrent()) {
            return;
        }
        String id = product.bazaarProductId().orElseThrow();
        String url = "https://sky.coflnet.com/item/" + URLEncoder.encode(id, StandardCharsets.UTF_8);
        this.openingExternalLink = true;
        GameUtils.setScreen(new ExternalLinkConfirmScreen(this, this.session, url));
    }

    private void updateOrdersToggleStyle() {
        if (this.ordersToggleButton == null) {
            return;
        }
        this.ordersToggleButton.selected(this.config.showOrders);
    }

    private void updateQuoteToggleStyle() {
        if (this.quoteToggleButton == null) {
            return;
        }
        this.quoteToggleButton.selected(this.config.showDepthQuote);
    }

    @Override
    public void tick() {
        if (!this.session.isCurrent()) {
            GameUtils.setScreen(null);
            return;
        }
        super.tick();
        long profileRev = this.profileModeRevision.getAsLong();
        if (profileRev != this.renderedProfileRevision) {
            this.renderedProfileRevision = profileRev;
            this.session.refreshAccess();
            this.dirty = true;
        }
        long remoteRev = this.remoteBazaarAccessRevision.getAsLong();
        if (remoteRev != this.renderedRemoteAccessRevision) {
            this.renderedRemoteAccessRevision = remoteRev;
            this.dirty = true;
        }
        if (this.renderedHeaderIndexRevision != this.market.indexChanges().revision()) {
            this.dirty = true;
        }
        boolean copiedExpired = this.copiedTicks > 0 && --this.copiedTicks == 0;
        boolean periodic = ++this.ageTicks >= 20;
        if (periodic) {
            this.ageTicks = 0;
        }
        if (this.dirty || copiedExpired || periodic) {
            this.refreshView();
        }
    }

    private void refreshView() {
        var data = this.session.data();
        boolean showBazaar = this.canShowBazaarViews();
        if (showBazaar != this.mountedBazaarBody) {
            this.session.historyVisible(showBazaar && !this.searching && this.activeTab == Tab.History);
            this.mountActiveBody();
        }

        this.refreshHeader(data.target());
        this.updateHeaderActions(data.target(), showBazaar);
        if (showBazaar) {
            this.quotes.update(data.live().orElse(null), this.session.sellAllowedForTarget(), this.innerWidth < 460);
        }
        if (this.coflnetButton != null) {
            this.coflnetButton
                .active(showBazaar && data.product() != null && data.product().bazaarProductId().isPresent());
        }
        if (this.searchControls != null) {
            this.searchControls.refresh(false);
        } else if (!this.searching && data.target() != null) {
            int availHeight = this.bodyHeight;
            if (!showBazaar || (this.activeTab == Tab.OrderBook && this.config.showDepthQuote)) {
                this.refreshQuotePanel(data, showBazaar);
            }
            if (showBazaar && this.activeTab == Tab.OrderBook) {
                int bookHeight = this.bookScroll != null && this.bookScroll.height() > 0
                    ? this.bookScroll.height()
                    : availHeight;
                this.refreshOrderBook(data, Math.max(60, bookHeight - 4));
            } else if (showBazaar) {
                this.historyView.update(data, this.innerWidth, availHeight);
            }
        }
        this.updateStatus(data, showBazaar);
        this.dirty = false;
    }

    private void refreshQuotePanel(ItemInfoSession.Data data, boolean showBazaar) {
        long npcRev = this.npcCatalogRevision.getAsLong();
        int qty = this.quotePanel.quantity();
        double tax = this.sellTaxPercent.getAsDouble();
        boolean allowSell = this.session.sellAllowedForTarget();
        if (Objects.equals(this.renderedQuoteTarget, data.target())
            && Objects.equals(this.renderedQuoteLive, data.live())
            && this.renderedNpcRevision == npcRev
            && this.renderedQuoteQuantity == qty
            && this.renderedQuoteBazaar == showBazaar
            && this.renderedQuoteAllowSell == allowSell
            && Double.compare(this.renderedSellTax, tax) == 0) {
            return;
        }
        this.renderedQuoteTarget = data.target();
        this.renderedQuoteLive = data.live();
        this.renderedNpcRevision = npcRev;
        this.renderedQuoteQuantity = qty;
        this.renderedQuoteBazaar = showBazaar;
        this.renderedQuoteAllowSell = allowSell;
        this.renderedSellTax = tax;
        var catalog = this.npcCatalog.get();
        boolean catalogLoaded = catalog != null && !catalog.isEmpty();
        var metadata = catalogLoaded && data.target() != null
            ? catalog.itemById(data.target().skyBlockId())
            : Optional.<com.github.lutzluca.btrbz.data.npc.NpcItemMetadata>empty();
        this.quotePanel.update(
            data.target(), showBazaar, allowSell, catalogLoaded, data.live().orElse(null),
            metadata, tax, this.innerWidth);
    }

    enum OpenBazaarState {
        Hidden,
        DisabledNoCookie,
        Enabled
    }

    static OpenBazaarState openBazaarState(
        boolean searching,
        boolean showBazaar,
        boolean inSkyBlock,
        @Nullable String resolvedProductId,
        boolean openedFromBazaar,
        @Nullable String openedBazaarProductId,
        boolean remoteBazaarAccess
    ) {
        if (searching
            || !showBazaar
            || !inSkyBlock
            || resolvedProductId == null
            || (openedFromBazaar && resolvedProductId.equals(openedBazaarProductId))) {
            return OpenBazaarState.Hidden;
        }
        return remoteBazaarAccess ? OpenBazaarState.Enabled : OpenBazaarState.DisabledNoCookie;
    }

    private void updateHeaderActions(@Nullable ItemInfoTarget target, boolean showBazaar) {
        Optional<IndexedProduct> resolved = target != null && target.bazaarProduct() != null
            ? this.market.resolveIndexedProduct(target.bazaarProduct())
            : Optional.empty();
        if (this.alertShortcutButton != null) {
            this.alertShortcutButton.visible(!this.searching
                && showBazaar
                && this.openAlert != null
                && resolved.isPresent());
        }
        if (this.openBazaarButton != null) {
            var state = openBazaarState(
                this.searching,
                showBazaar,
                this.inSkyBlock.getAsBoolean(),
                resolved.map(IndexedProduct::productId).orElse(null),
                this.openedFromBazaar,
                this.openedBazaarProductId,
                this.remoteBazaarAccess.getAsBoolean());
            this.openBazaarButton.visible(state != OpenBazaarState.Hidden);
            this.openBazaarButton.active(state == OpenBazaarState.Enabled);
            this.openBazaarButton.tooltip(Component.literal(state == OpenBazaarState.DisabledNoCookie
                ? "Requires an active Booster Cookie to open via /bz."
                : "Open in Bazaar (/bz)"));
        }
    }

    private void refreshHeader(@Nullable ItemInfoTarget target) {
        long indexRev = this.market.indexChanges().revision();
        if (this.headerTitleSlot == null
            || (this.headerRendered
                && Objects.equals(this.renderedHeaderTarget, target)
                && this.renderedHeaderIndexRevision == indexRev)) {
            return;
        }
        this.headerRendered = true;
        this.renderedHeaderTarget = target;
        this.renderedHeaderIndexRevision = indexRev;
        this.headerTitleSlot.clearChildren();
        if (target != null) {
            Optional<ItemStack> iconStack = target.bazaarProduct() != null
                ? this.market.productStack(target.bazaarProduct()).or(() -> Optional.ofNullable(target.fallbackStack()))
                : Optional.ofNullable(target.fallbackStack());
            iconStack.ifPresent(stack -> {
                var badge = UiFlow.horizontal(UiSizing.fixed(22), UiSizing.fixed(22))
                    .alignment(UiAlign.Horizontal.CENTER, UiAlign.Vertical.CENTER)
                    .child(new UiItem(stack, 16));
                badge.surface(UiKitSurfaces.itemBadge());
                this.headerTitleSlot.child(badge);
            });
        }
        String resolvedDisplayName = target == null
            ? null
            : target.bazaarProduct() != null
                ? this.market.resolveIndexedProduct(target.bazaarProduct())
                    .map(IndexedProduct::formattedName)
                    .orElse(target.displayName())
                : target.displayName();
        var name = resolvedDisplayName == null
            ? Component.literal("Item Info")
            : UiStyles.productName(resolvedDisplayName);
        var title = new UiLabel(
            name.copy().withStyle(style -> style.withBold(true)), UiTokens.colors().textPrimary());
        this.headerTitleSlot.child(title.horizontalSizing(UiSizing.expand()));
    }

    private void refreshOrderBook(ItemInfoSession.Data data, int availHeight) {
        var orders = this.trackedOrders.get();
        if (availHeight == this.renderedBookHeight
            && Objects.equals(this.renderedBookLive, data.live())
            && this.renderedBookOrders.equals(orders)
            && this.renderedDepthMode == this.config.depth
            && this.renderedShowOrders == this.config.showOrders) {
            return;
        }
        this.renderedBookHeight = availHeight;
        this.renderedBookLive = data.live();
        this.renderedBookOrders = orders;
        this.renderedDepthMode = this.config.depth;
        this.renderedShowOrders = this.config.showOrders;
        this.bookTable.update(
            OrderBookWidgetData.fromLive(data.live(), orders),
            this.hints,
            this.config.depth,
            this.config.showOrders,
            this.innerWidth,
            availHeight);
    }

    private void updateStatus(ItemInfoSession.Data data) {
        this.updateStatus(data, this.canShowBazaarViews());
    }

    private void updateStatus(ItemInfoSession.Data data, boolean showBazaar) {
        var palette = UiTokens.colors();
        if (this.searching || data.target() == null) {
            this.statusLabel.text(Component.empty());
            return;
        }
        if (!showBazaar) {
            var mode = this.profileMode.get();
            String message = data.target().isBazaarProduct() && mode.isRestricted()
                ? "Bazaar data hidden in " + mode.label() + " mode"
                : "Hypixel item metadata";
            this.statusLabel.text(Component.literal(message).withColor(palette.textMuted()));
            return;
        }
        if (this.activeTab == Tab.History) {
            this.statusLabel.text(Component.literal(historyStatus(data.history())).withColor(palette.textMuted()));
            return;
        }
        if (this.copiedTicks > 0) {
            this.statusLabel.text(Component.literal("Copied " + this.copiedPriceText).withColor(palette.success()));
            return;
        }
        String actionHint = this.copyAndReturn ? "click a price to copy and return" : "click a price to copy";
        String standaloneHint = this.copyAndReturn ? "Click a price to copy and return" : "Click a price to copy";
        String text = data.live().flatMap(LiveProductSnapshot::sourceUpdatedAt)
            .map(updated -> "Hypixel updated " + ageText(updated)
                + (this.innerWidth < 400 ? "" : ", " + actionHint))
            .orElse(data.live().isEmpty() ? "Live order book unavailable" : standaloneHint);
        this.statusLabel.text(Component.literal(text).withColor(palette.textMuted()));
    }

    private static String historyStatus(ItemInfoSession.HistoryState history) {
        if (history.updating()) {
            return history.value() == null ? "Loading Coflnet history..." : "Refreshing Coflnet history...";
        }
        if (history.failure() != null) {
            return history.value() == null
                ? "Coflnet history unavailable"
                : "Refresh failed, showing cached samples";
        }
        if (history.value() == null || history.value().points().isEmpty()) {
            return "No Coflnet samples in this range";
        }
        return "Coflnet updated " + ageText(history.value().checkedAt());
    }

    private static String ageText(Instant time) {
        var duration = Duration.between(time, Instant.now());
        long minutes = duration.toMinutes();
        if (minutes < 1) {
            return Math.max(0, duration.toSeconds()) + "s ago";
        }
        if (minutes < 60) {
            return minutes + "m ago";
        }
        return duration.toHours() + "h ago";
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (InputCompat.isEscapeKey(event) && this.searching && this.session.data().target() != null) {
            this.toggleSearch();
            return true;
        }
        if (this.searchControls != null) {
            var selected = this.searchControls.selectionFor(event);
            if (selected != null) {
                this.selectTarget(selected);
                return true;
            }
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        var target = this.session.isCurrent()
            && !(this.parent instanceof ChatScreen)
            && !(this.parent instanceof ItemInfoScreen)
                ? this.parent
                : null;
        if (target instanceof AbstractContainerScreen<?> container
            && (Minecraft.getInstance().player == null
                || Minecraft.getInstance().player.containerMenu != container.getMenu())) {
            target = null;
        }
        GameUtils.setScreen(target);
    }

    @Override
    public void removed() {
        if (!this.openingExternalLink && !this.openingChildScreen) {
            this.session.close();
        }
        super.removed();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    boolean ownsSession(ItemInfoSession candidate) {
        return this.session == candidate;
    }

    public boolean isSessionCurrent() {
        return this.session.isCurrent();
    }

    public void closeOwnedSession() {
        this.session.close();
    }

    public enum Tab {
        OrderBook,
        History
    }

    /** Confirmation dialog that closes the Item Info session if dismissed externally without returning. */
    static final class ExternalLinkConfirmScreen extends PlatformCompat.CrossVersionConfirmLinkScreen {
        private final ItemInfoScreen owner;
        private final ItemInfoSession session;
        private boolean returningToOwner;

        private ExternalLinkConfirmScreen(ItemInfoScreen owner, ItemInfoSession session, String url) {
            super(confirmed -> {
                if (confirmed && session.isCurrent()) {
                    try {
                        PlatformCompat.openUri(URI.create(url));
                    } catch (RuntimeException _) {
                        Notifier.notifyPlayer(Component.literal("Could not open link ")
                            .withStyle(UiStyles.color(UiTokens.colors().error()))
                            .append(Component.literal(url).withStyle(UiStyles.action())));
                    }
                }
                owner.openingExternalLink = false;
                if (session.isCurrent()) {
                    if (GameUtils.screen() instanceof ExternalLinkConfirmScreen active) {
                        active.returningToOwner = true;
                    }
                    GameUtils.setScreen(owner);
                } else {
                    GameUtils.setScreen(null);
                }
            }, URI.create(url), true);
            this.owner = owner;
            this.session = session;
        }

        boolean ownsSession(ItemInfoSession candidate) {
            return this.session == candidate;
        }

        @Override
        public void removed() {
            if (!this.returningToOwner) {
                this.owner.openingExternalLink = false;
                this.session.close();
            }
            super.removed();
        }
    }
}
