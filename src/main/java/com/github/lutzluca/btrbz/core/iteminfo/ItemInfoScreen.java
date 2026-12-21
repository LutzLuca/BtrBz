package com.github.lutzluca.btrbz.core.iteminfo;

import com.github.lutzluca.btrbz.core.appearance.UiColor;
import com.github.lutzluca.btrbz.core.orderbook.OrderBookHintConfig;
import com.github.lutzluca.btrbz.core.trackedorders.TrackedOrderManager.TrackedOrderSnapshot;
import com.github.lutzluca.btrbz.core.ui.ProductSearchControls;
import com.github.lutzluca.btrbz.core.ui.RestorableVerticalScrollContainer;
import com.github.lutzluca.btrbz.core.ui.UiButton;
import com.github.lutzluca.btrbz.core.ui.UiComponents;
import com.github.lutzluca.btrbz.core.ui.UiSegmentedControl;
import com.github.lutzluca.btrbz.core.ui.UiSegmentedControl.Segment;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.UiSurfaces;
import com.github.lutzluca.btrbz.core.widgets.orderbook.OrderBookDepthTable;
import com.github.lutzluca.btrbz.core.widgets.orderbook.OrderBookDepthTable.DepthMode;
import com.github.lutzluca.btrbz.core.widgets.orderbook.OrderBookWidgetData;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.LiveProductSnapshot;
import com.github.lutzluca.btrbz.data.ProductIdentity;
import com.github.lutzluca.btrbz.utils.GameUtils;
import com.github.lutzluca.btrbz.utils.Notifier;
import com.github.lutzluca.btrbz.utils.Utils;
import io.vavr.control.Try;
import io.wispforest.owo.ui.base.BaseOwoScreen;
import io.wispforest.owo.ui.component.LabelComponent;
import io.wispforest.owo.ui.container.FlowLayout;
import io.wispforest.owo.ui.container.UIContainers;
import io.wispforest.owo.ui.core.HorizontalAlignment;
import io.wispforest.owo.ui.core.Insets;
import io.wispforest.owo.ui.core.OwoUIAdapter;
import io.wispforest.owo.ui.core.Sizing;
import io.wispforest.owo.ui.core.Surface;
import io.wispforest.owo.ui.core.UIComponent;
import io.wispforest.owo.ui.core.VerticalAlignment;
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
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Unified Item Info screen combining live Order Book inspection and Coflnet price history.
 *
 * <p>Keeps fixed header, live quotes, navigation bar, and footer mounted while swapping only
 * the body slot between Order Book, History, and inline Product Search.
 */
public final class ItemInfoScreen extends BaseOwoScreen<FlowLayout> {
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
    private final LabelComponent statusLabel = UiComponents.label("", UiStyles.palette().textMuted());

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

    private @Nullable FlowLayout headerTitleSlot;
    private @Nullable UiButton searchToggleButton;
    private @Nullable FlowLayout navRow;
    private @Nullable UiSegmentedControl<Tab> tabControl;
    private @Nullable UiSegmentedControl<DepthMode> depthControl;
    private @Nullable UiButton ordersToggleButton;
    private @Nullable FlowLayout bodySlot;
    private @Nullable RestorableVerticalScrollContainer<FlowLayout> bookScroll;
    private @Nullable ProductSearchControls searchControls;
    private @Nullable UiButton coflnetButton;

    private boolean headerRendered;
    private @Nullable ProductIdentity renderedHeaderProduct;
    private @Nullable Optional<LiveProductSnapshot> renderedBookLive;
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
    protected @NotNull OwoUIAdapter<FlowLayout> createAdapter() {
        return OwoUIAdapter.create(this, UIContainers::verticalFlow);
    }

    @Override
    protected void build(FlowLayout root) {
        var palette = UiStyles.palette();
        root.surface(Surface.flat(palette.screenBackdrop()));
        root.alignment(HorizontalAlignment.CENTER, VerticalAlignment.CENTER);

        int panelWidth = Math.min(620, Math.max(240, this.width - 20));
        int panelHeight = Math.min(440, Math.max(220, this.height - 20));
        int pad = panelWidth < 400 ? 8 : 12;
        this.innerWidth = panelWidth - pad * 2;

        var panel = UIContainers.verticalFlow(Sizing.fixed(panelWidth), Sizing.fixed(panelHeight));
        panel.padding(Insets.of(pad));
        panel.gap(7);
        panel.surface(UiSurfaces.roundedPanel(palette.panelBackground(), 6));
        root.child(panel);

        // Fixed header row: product icon + name on left, primary-text Search + subtle Close on right.
        this.headerTitleSlot = UIContainers.horizontalFlow(Sizing.expand(100), Sizing.fixed(20));
        this.headerTitleSlot.gap(6);
        this.headerTitleSlot.verticalAlignment(VerticalAlignment.CENTER);

        this.searchToggleButton = UiButton.subtle(
            Component.literal("Search").withStyle(UiStyles.color(palette.textPrimary())),
            this::toggleSearch);
        var closeButton = UiButton.subtle("×", this::onClose);
        closeButton.horizontalSizing(Sizing.fixed(20));
        closeButton.tooltip(Component.literal("Close Item Info"));

        var header = UiComponents.row(6, this.headerTitleSlot, this.searchToggleButton, closeButton);
        panel.child(header);

        // Compact single-band live quote strip.
        panel.child(this.quotes);

        // Navigation row: flat underline tabs on left, inline Order Book depth controls on right.
        this.tabControl = UiSegmentedControl.tabs(
            List.of(
                Segment.of(Tab.OrderBook, "Order book"),
                Segment.of(Tab.History, "History")),
            this.activeTab,
            this::selectTab);
        this.depthControl = UiSegmentedControl.content(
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
        this.ordersToggleButton = UiButton.subtle("", () -> {
            this.config.showOrders = !this.config.showOrders;
            this.save.run();
            this.updateOrdersToggleStyle();
            this.renderedShowOrders = !this.config.showOrders;
            this.dirty = true;
        });
        this.ordersToggleButton.tooltip(Component.literal("Toggle order count column"));
        this.updateOrdersToggleStyle();

        this.navRow = UiComponents.row(6);
        panel.child(this.navRow);

        // Body slot fills all remaining vertical space.
        this.bodySlot = UIContainers.verticalFlow(Sizing.fill(100), Sizing.expand(100));
        this.bodySlot.horizontalAlignment(HorizontalAlignment.CENTER);
        panel.child(this.bodySlot);

        // Quiet footer row.
        this.statusLabel.horizontalSizing(Sizing.expand(100));
        this.statusLabel.maxWidth(Math.max(40, this.innerWidth - 110));
        this.coflnetButton = UiButton.subtle("View on Coflnet", this::openCoflnetLink);
        panel.child(UiComponents.row(6, this.statusLabel, this.coflnetButton));

        // Estimate stable body height for immediate initial layout before first mount pass.
        // Header (20) + Quotes (30) + Nav (20) + Footer (20) + 4 gaps (28) + padding.
        this.bodyHeight = Math.max(100, panelHeight - pad * 2 - 20 - 30 - 20 - 20 - 28);

        this.headerRendered = false;
        this.renderedHeaderProduct = null;
        this.renderedBookLive = null;
        this.mountActiveBody();
        this.refreshView();
    }

    @Override
    public void resize(int width, int height) {
        double bookOffset = this.bookScroll == null ? 0.0 : this.bookScroll.savedScrollOffset();
        var searchState = this.searchControls == null ? null : this.searchControls.saveViewState();
        super.resize(width, height);
        if (this.uiAdapter != null) {
            this.rebuildScreen();
            if (this.bookScroll != null) {
                this.bookScroll.restoreScrollOffset(bookOffset);
            }
            if (this.searchControls != null && searchState != null) {
                this.searchControls.restoreViewState(searchState);
            }
        }
    }

    private void rebuildScreen() {
        var root = this.uiAdapter.rootComponent;
        this.clearUiFocus();
        root.clearChildren();
        this.build(root);
    }

    private void clearUiFocus() {
        if (this.uiAdapter != null && this.uiAdapter.rootComponent.focusHandler() != null) {
            this.uiAdapter.rootComponent.focusHandler().focus(null, UIComponent.FocusSource.MOUSE_CLICK);
        }
    }

    private void mountActiveBody() {
        if (this.bodySlot == null || this.navRow == null || this.searchToggleButton == null) {
            return;
        }
        this.clearUiFocus();
        this.bodySlot.clearChildren();
        this.navRow.clearChildren();
        this.searchControls = null;
        this.bookScroll = null;

        var data = this.session.data();
        boolean hasProduct = data.product() != null;
        var palette = UiStyles.palette();
        this.searchToggleButton.setMessage(Component.literal(this.searching && hasProduct ? "Back" : "Search")
            .withStyle(UiStyles.color(palette.textPrimary())));

        if (this.searching || !hasProduct) {
            this.navRow.child(UiComponents.label("Find a Bazaar product", palette.textSecondary()));
            int resultHeight = Math.max(60, this.currentBodyHeight() - 36);
            this.searchControls = new ProductSearchControls(
                this.market,
                this::searchProducts,
                this.innerWidth,
                resultHeight,
                this.searchQuery,
                value -> this.searchQuery = value,
                product -> this.selectProduct(ProductIdentity.fromIndex(product)));
            this.bodySlot.child(this.searchControls);
            var controls = this.searchControls;
            Minecraft.getInstance().schedule(() -> {
                if (this.searchControls == controls && GameUtils.screen() == this) {
                    controls.focusSearch();
                }
            });
            return;
        }

        this.navRow.child(this.tabControl).child(UiComponents.spacer());
        if (this.activeTab == Tab.OrderBook) {
            if (this.innerWidth >= 430 && this.depthControl != null && this.ordersToggleButton != null) {
                this.navRow.child(this.depthControl).child(this.ordersToggleButton);
            }
            var bookWrap = UIContainers.verticalFlow(Sizing.fill(100), Sizing.content());
            bookWrap.padding(Insets.top(4));
            bookWrap.horizontalAlignment(HorizontalAlignment.CENTER);
            bookWrap.child(this.bookTable);
            this.bookScroll = new RestorableVerticalScrollContainer<>(Sizing.fill(100), Sizing.fill(100), bookWrap);
            this.bookScroll.scrollbarThiccness(3);
            this.bodySlot.child(this.bookScroll);
            this.renderedBookLive = null;
        } else {
            this.bodySlot.child(this.historyView);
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
        var palette = UiStyles.palette();
        this.ordersToggleButton.setMessage(Component.literal("Order count")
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
            int availHeight = this.currentBodyHeight();
            if (this.activeTab == Tab.OrderBook) {
                this.refreshOrderBook(data, Math.max(60, availHeight - 4));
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
        if (product == null) {
            this.headerTitleSlot.child(UiComponents.boldLabel("Item Info", UiStyles.palette().textPrimary()));
            return;
        }
        this.market.productStack(product).ifPresent(stack -> this.headerTitleSlot.child(UiComponents.item(stack, 18)));
        var title = UiComponents.boldLabel("", UiStyles.palette().textPrimary())
            .maxWidth(Math.max(60, this.innerWidth - 130));
        title.text(UiStyles.productName(product.visualName()).copy().withStyle(style -> style.withBold(true)));
        this.headerTitleSlot.child(title);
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
        var palette = UiStyles.palette();
        if (this.searching || data.product() == null) {
            this.statusLabel.text(Component.literal("Type to filter Bazaar products, Enter selects first match")
                .withColor(palette.textMuted()));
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

    private int currentBodyHeight() {
        if (this.bodySlot != null && this.bodySlot.height() > 20) {
            return this.bodySlot.height();
        }
        return this.bodyHeight;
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
        if (event.isEscape() && this.searching && this.session.data().product() != null) {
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
    static final class ExternalLinkConfirmScreen extends ConfirmLinkScreen {
        private final ItemInfoScreen owner;
        private final ItemInfoSession session;
        private boolean returningToOwner;

        private ExternalLinkConfirmScreen(ItemInfoScreen owner, ItemInfoSession session, String url) {
            super(confirmed -> {
                if (confirmed && session.isCurrent()) {
                    Try.run(() -> {
                        //? if >=26.3 {
                        com.mojang.blaze3d.Blaze3D.openUri(URI.create(url));
                        //?} else {
                        /*net.minecraft.util.Util.getPlatform().openUri(url);
                        *///?}
                    })
                        .onFailure(_ -> Notifier.notifyPlayer(Component.literal("Could not open link: ")
                            .withStyle(UiStyles.color(UiColor.Error))
                            .append(Component.literal(url).withStyle(UiStyles.action()))));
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
            }, Component.translatable("chat.link.confirmTrusted"),
                Component.literal(url), URI.create(url),
                net.minecraft.network.chat.CommonComponents.GUI_CANCEL, true);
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
