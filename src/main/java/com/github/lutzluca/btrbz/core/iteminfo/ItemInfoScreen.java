package com.github.lutzluca.btrbz.core.iteminfo;

import com.github.lutzluca.btrbz.compat.mc.InputCompat;
import com.github.lutzluca.btrbz.compat.mc.PlatformCompat;
import com.github.lutzluca.btrbz.core.orderbook.OrderBookHintConfig;
import com.github.lutzluca.btrbz.core.trackedorders.TrackedOrderManager.TrackedOrderSnapshot;
import com.github.lutzluca.btrbz.core.ui.ProductSearchControls;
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
import com.github.lutzluca.btrbz.data.LiveProductSnapshot;
import com.github.lutzluca.btrbz.data.ProductIdentity;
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
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Unified Item Info screen combining live Order Book inspection and Coflnet price history.
 *
 * <p>Keeps fixed header, live quotes, navigation bar, and footer mounted while swapping only
 * the body slot between Order Book, History, and inline Product Search.
 */
public final class ItemInfoScreen extends UiScreen {
    private static final int SEARCH_LIMIT = 14;

    private final @Nullable Screen parent;
    private final BazaarData market;
    private final ItemInfoSession session;
    private final ItemInfoConfig config;
    private final Runnable save;
    private final Supplier<List<TrackedOrderSnapshot>> trackedOrders;
    private final OrderBookHintConfig hints;
    private final boolean copyAndReturn;

    private final LiveQuoteStrip quotes = new LiveQuoteStrip();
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

    private @Nullable UiFlow headerTitleSlot;
    private @Nullable UiKitButton searchToggleButton;
    private @Nullable UiFlow navRow;
    private @Nullable UiKitSegmentedControl<Tab> tabControl;
    private @Nullable UiKitSegmentedControl<DepthMode> depthControl;
    private @Nullable UiKitButton ordersToggleButton;
    private @Nullable UiFlow bodySlot;
    private @Nullable UiFlow footerRow;
    private @Nullable UiScrollView bookScroll;
    private @Nullable ProductSearchControls searchControls;
    private @Nullable UiKitButton coflnetButton;

    private boolean headerRendered;
    private @Nullable ProductIdentity renderedHeaderProduct;
    private Optional<LiveProductSnapshot> renderedBookLive = Optional.empty();
    private List<TrackedOrderSnapshot> renderedBookOrders = List.of();
    private @Nullable DepthMode renderedDepthMode;
    private boolean renderedShowOrders;
    private int renderedBookHeight = -1;

    public ItemInfoScreen(
        @Nullable Screen parent,
        BazaarData market,
        ItemInfoSession session,
        ItemInfoConfig config,
        Runnable save,
        Supplier<List<TrackedOrderSnapshot>> trackedOrders,
        OrderBookHintConfig hints,
        String initialSearch,
        Tab initialTab
    ) {
        super(Component.literal("Item Info"));
        this.parent = parent;
        this.market = Objects.requireNonNull(market, "market");
        this.session = Objects.requireNonNull(session, "session");
        this.config = Objects.requireNonNull(config, "config");
        this.save = Objects.requireNonNull(save, "save");
        this.trackedOrders = Objects.requireNonNull(trackedOrders, "trackedOrders");
        this.hints = Objects.requireNonNull(hints, "hints");
        this.copyAndReturn = parent instanceof AbstractContainerScreen<?>;
        this.searchQuery = initialSearch == null ? "" : initialSearch;
        this.activeTab = initialTab == null ? Tab.OrderBook : initialTab;
        this.searching = session.data().product() == null;

        this.bookTable = new OrderBookDepthTable(this::onPriceClicked);
        this.historyView = new HistoryView(config, save, session::range, session::refreshHistory);
        this.session.historyVisible(!this.searching && this.activeTab == Tab.History);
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
        panel.surface(UiKitSurfaces.roundedPanel(palette.panelBackground(), 6));
        root.child(panel);

        // Fixed header row: product icon + name on left, primary-text Search + subtle Close on right.
        this.headerTitleSlot = UiFlow.horizontal(UiSizing.expand(), UiSizing.fixed(18))
            .gap(6)
            .verticalAlignment(UiAlign.Vertical.CENTER);
        this.searchToggleButton = UiKitButton.subtle("Search", this::toggleSearch);
        var closeButton = UiKitButton.subtleIcon(
            UiIcons.CLOSE, 9, Component.literal("Close Item Info"), this::onClose);
        panel.child(UiFlow.row(this.headerTitleSlot, this.searchToggleButton, closeButton).gap(6));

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
        this.ordersToggleButton = UiKitButton.subtle("", () -> {
            this.config.showOrders = !this.config.showOrders;
            this.save.run();
            this.updateOrdersToggleStyle();
            this.renderedShowOrders = !this.config.showOrders;
            this.dirty = true;
        });
        this.ordersToggleButton.tooltip(Component.literal("Toggle order count column"));
        this.updateOrdersToggleStyle();

        this.navRow = UiFlow.horizontal(UiSizing.fill(), UiSizing.fixed(UiTokens.density().controlHeight()))
            .verticalAlignment(UiAlign.Vertical.CENTER)
            .gap(6);
        panel.child(this.navRow);

        this.bodySlot = UiFlow.vertical(UiSizing.fill(), UiSizing.expand())
            .horizontalAlignment(UiAlign.Horizontal.CENTER);
        panel.child(this.bodySlot);

        this.statusLabel.horizontalSizing(UiSizing.expand());
        this.coflnetButton = UiKitButton.subtle("View on Coflnet", this::openCoflnetLink);
        this.coflnetButton.verticalSizing(UiSizing.fixed(14));
        this.footerRow = UiFlow.row(this.statusLabel, this.coflnetButton).gap(6);
        panel.child(this.footerRow);

        // Measure the fixed rows before sizing the search viewport or chart stack.
        Objects.requireNonNull(this.uiHost()).ensureLayout();
        this.bodyHeight = this.bodySlot.height();
        this.headerRendered = false;
        this.renderedHeaderProduct = null;
        this.renderedBookHeight = -1;
        this.renderedBookLive = Optional.empty();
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

    private void mountActiveBody() {
        var host = this.uiHost();
        if (host == null || this.bodySlot == null || this.navRow == null || this.searchToggleButton == null) {
            return;
        }
        boolean restoreTabFocus = !this.searching
            && this.session.data().product() != null
            && this.tabControl != null
            && host.focused() == this.tabControl;
        boolean keepKeyboardFocus = host.isKeyboardFocusVisible();
        host.focus(null);
        this.bodySlot.clearChildren();
        this.navRow.clearChildren();
        this.searchControls = null;
        this.bookScroll = null;

        var data = this.session.data();
        boolean hasProduct = data.product() != null;
        var palette = UiTokens.colors();
        this.quotes.visible(!this.searching && hasProduct);
        if (this.footerRow != null) {
            this.footerRow.visible(!this.searching && hasProduct);
        }
        host.ensureLayout();
        this.bodyHeight = this.bodySlot.height();
        this.searchToggleButton.message(Component.literal(this.searching && hasProduct ? "Back" : "Search")
            .withStyle(UiStyles.color(palette.textPrimary())));

        if (this.searching || !hasProduct) {
            this.navRow.child(new UiLabel(Component.literal("Find a Bazaar product"), palette.textSecondary()));
            int resultHeight = Math.max(60, this.bodyHeight - 36);
            this.searchControls = new ProductSearchControls(
                this.market,
                this::searchProducts,
                this.innerWidth,
                resultHeight,
                this.searchQuery,
                value -> this.searchQuery = value,
                product -> this.selectProduct(ProductIdentity.fromIndex(product)));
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

        this.navRow.child(this.tabControl).child(UiFlow.spacer());
        if (this.activeTab == Tab.OrderBook) {
            if (this.depthControl != null && this.ordersToggleButton != null) {
                if (this.innerWidth >= 430) {
                    this.navRow.child(this.depthControl).child(this.ordersToggleButton);
                } else {
                    var controlsRow = UiFlow.row(this.depthControl, this.ordersToggleButton)
                        .gap(6)
                        .margins(UiInsets.of(2, 4, 0, 0));
                    this.bodySlot.child(controlsRow);
                }
            }
            var bookWrap = UiFlow.vertical(UiSizing.fill(), UiSizing.content())
                .padding(UiInsets.of(4, 0, 0, 0))
                .horizontalAlignment(UiAlign.Horizontal.CENTER)
                .child(this.bookTable);
            this.bookScroll = new UiScrollView(UiSizing.fill(), UiSizing.expand(), bookWrap)
                .scrollbarThickness(UiTokens.density().scrollbarThickness());
            this.bodySlot.child(this.bookScroll);
            host.ensureLayout();
            this.renderedBookHeight = -1;
            this.renderedBookLive = Optional.empty();
        } else {
            var historyScroll = new UiScrollView(UiSizing.fill(), UiSizing.fill(), this.historyView)
                .scrollbarThickness(UiTokens.density().scrollbarThickness());
            this.bodySlot.child(historyScroll);
        }
        if (restoreTabFocus) {
            host.focus(this.tabControl, keepKeyboardFocus);
        }
    }

    private ProductSearchControls.Results searchProducts(String query) {
        var matches = this.market.searchIndexedProducts(query, SEARCH_LIMIT);
        String hint = matches.isEmpty() && !query.isBlank() ? "No matching Bazaar products" : "";
        return new ProductSearchControls.Results(matches, hint);
    }

    private void toggleSearch() {
        if (this.session.data().product() == null) {
            return;
        }
        this.searching = !this.searching;
        this.session.historyVisible(!this.searching && this.activeTab == Tab.History);
        this.mountActiveBody();
        this.dirty = true;
        this.refreshView();
    }

    private void selectTab(Tab next) {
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

    private void selectProduct(ProductIdentity product) {
        this.searching = false;
        this.copiedTicks = 0;
        this.bookTable.resetScroll();
        this.session.select(product);
        this.session.historyVisible(this.activeTab == Tab.History);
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

    private void openCoflnetLink() {
        var product = this.session.data().product();
        if (product == null || product.bazaarProductId().isEmpty() || !this.session.isCurrent()) {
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
        var palette = UiTokens.colors();
        this.ordersToggleButton.message(Component.literal("Order count")
            .withStyle(UiStyles.color(this.config.showOrders ? palette.textPrimary() : palette.textMuted())));
    }

    @Override
    public void tick() {
        if (!this.session.isCurrent()) {
            GameUtils.setScreen(null);
            return;
        }
        super.tick();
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
        this.refreshHeader(data.product());
        this.quotes.update(data.live().orElse(null), this.innerWidth < 460);
        if (this.coflnetButton != null) {
            this.coflnetButton.active(data.product() != null && data.product().bazaarProductId().isPresent());
        }
        if (this.searchControls != null) {
            this.searchControls.refresh(false);
        } else if (!this.searching && data.product() != null) {
            int availHeight = this.bodyHeight;
            if (this.activeTab == Tab.OrderBook) {
                int bookHeight = this.bookScroll != null && this.bookScroll.height() > 0
                    ? this.bookScroll.height()
                    : availHeight;
                this.refreshOrderBook(data, Math.max(60, bookHeight - 4));
            } else {
                this.historyView.update(data, this.innerWidth, availHeight);
            }
        }
        this.updateStatus(data);
        this.dirty = false;
    }

    private void refreshHeader(@Nullable ProductIdentity product) {
        if (this.headerTitleSlot == null
            || (this.headerRendered && Objects.equals(this.renderedHeaderProduct, product))) {
            return;
        }
        this.headerRendered = true;
        this.renderedHeaderProduct = product;
        this.headerTitleSlot.clearChildren();
        if (product != null) {
            this.market.productStack(product).ifPresent(stack -> this.headerTitleSlot.child(new UiItem(stack, 18)));
        }
        var name = product == null
            ? Component.literal("Item Info")
            : UiStyles.productName(product.visualName());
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
        var palette = UiTokens.colors();
        if (this.searching || data.product() == null) {
            this.statusLabel.text(Component.empty());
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
        if (InputCompat.isEscapeKey(event) && this.searching && this.session.data().product() != null) {
            this.toggleSearch();
            return true;
        }
        if (this.searchControls != null) {
            var selected = this.searchControls.selectionFor(event);
            if (selected != null) {
                this.selectProduct(ProductIdentity.fromIndex(selected));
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
        if (!this.openingExternalLink) {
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
