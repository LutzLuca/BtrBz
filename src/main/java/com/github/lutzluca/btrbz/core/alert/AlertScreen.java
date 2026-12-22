package com.github.lutzluca.btrbz.core.alert;

import com.github.lutzluca.btrbz.core.alert.AlertCondition.Kind;
import com.github.lutzluca.btrbz.core.alert.AlertCondition.LiquiditySide;
import com.github.lutzluca.btrbz.core.alert.AlertType.Direction;
import com.github.lutzluca.btrbz.core.alert.AlertType.PriceSource;
import com.github.lutzluca.btrbz.core.runtime.FeatureRuntime;
import com.github.lutzluca.btrbz.core.ui.ProductSearchControls;
import com.github.lutzluca.btrbz.core.ui.ProductSearchRow;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.kit.UiAlign;
import com.github.lutzluca.btrbz.core.ui.kit.UiDivider;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiIconView;
import com.github.lutzluca.btrbz.core.ui.kit.UiInsets;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitButton;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitSegmentedControl;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitSegmentedControl.Segment;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitSurfaces;
import com.github.lutzluca.btrbz.core.ui.kit.UiLabel;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiScreen;
import com.github.lutzluca.btrbz.core.ui.kit.UiScrollView;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.kit.UiSurface;
import com.github.lutzluca.btrbz.core.ui.kit.UiTextBox;
import com.github.lutzluca.btrbz.core.ui.kit.UiWrappedLabel;
import com.github.lutzluca.btrbz.core.ui.style.UiIcons;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetTooltips;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.IndexedProduct;
import com.github.lutzluca.btrbz.data.ProductIdentity;
import com.github.lutzluca.btrbz.utils.GameUtils;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.jetbrains.annotations.Nullable;

/** Product picking and alert editing share a retained, live market view. */
public final class AlertScreen extends UiScreen {
    private static final DateTimeFormatter CAPTURE_TIME = DateTimeFormatter
        .ofPattern("dd MMM, HH:mm", Locale.ENGLISH).withZone(ZoneId.systemDefault());

    private final @Nullable Screen parent;
    private final BazaarData data;
    private final AlertManager manager;
    private final FeatureRuntime runtime;
    private final BiPredicate<Screen, IndexedProduct> openItemInfo;
    private final long sessionGeneration;
    private final @Nullable Object parentLevel;
    private final @Nullable Object parentConnection;
    private final AlertEditorState editor = new AlertEditorState();
    private final List<ActiveQuote> activeQuotes = new ArrayList<>();

    private Tab tab;
    private Tab returnTab;
    private int contentWidth;
    private int resultHeight;
    private String error = "";
    private long marketRevision;
    private long indexRevision;
    private long alertRevision;

    private UiFlow content;
    private UiScrollView scroller;
    private @Nullable UiFlow productPane;
    private @Nullable ProductSearchControls searchControls;
    private @Nullable UiFlow alertRows;
    private @Nullable UiLabel buyQuote;
    private @Nullable UiLabel sellQuote;
    private @Nullable UiWrappedLabel previewValue;
    private UiWrappedLabel feedback;
    private @Nullable UiKitSegmentedControl<Tab> tabControl;
    private @Nullable UiKitSegmentedControl<Kind> alertTypeControl;
    private @Nullable UiKitButton dismissAllButton;
    private @Nullable UiKitButton saveButton;

    public AlertScreen(
        @Nullable Screen parent,
        BazaarData data,
        AlertManager manager,
        FeatureRuntime runtime,
        BiPredicate<Screen, IndexedProduct> openItemInfo
    ) {
        super(Component.literal("BtrBz Alerts"));
        this.parent = parent;
        this.data = Objects.requireNonNull(data, "data");
        this.manager = Objects.requireNonNull(manager, "manager");
        this.runtime = Objects.requireNonNull(runtime, "runtime");
        this.openItemInfo = Objects.requireNonNull(openItemInfo, "openItemInfo");
        this.sessionGeneration = runtime.sessionGeneration();
        this.parentLevel = Minecraft.getInstance().level;
        this.parentConnection = Minecraft.getInstance().getConnection();
        this.tab = manager.pendingCount() > 0 ? Tab.Inbox : Tab.Active;
        this.returnTab = this.tab;
    }

    public void preselectProduct(IndexedProduct product) {
        if (this.tab != Tab.Editor) {
            this.returnTab = this.tab;
        }
        this.editor.select(this.data.refreshIndexedProduct(Objects.requireNonNull(product, "product")));
        this.tab = Tab.Editor;
    }

    public boolean showingInbox() {
        return this.tab == Tab.Inbox;
    }

    public void openInbox() {
        this.tab = Tab.Inbox;
        this.returnTab = Tab.Inbox;
    }

    public void openWatching() {
        this.tab = Tab.Active;
        this.returnTab = Tab.Active;
    }

    @Override
    protected void build(UiFlow root) {
        var colors = UiTokens.colors();
        int width = Math.max(200, Math.min(460, this.width - 24));
        int height = Math.max(140, Math.min(395, this.height - 48));
        this.contentWidth = width - 30;
        boolean columns = width >= 400;
        this.resultHeight = Math.max(48, Math.min(200, height - 150));

        root.surface(UiSurface.flat(colors.scrim()));
        root.alignment(UiAlign.Horizontal.CENTER, UiAlign.Vertical.CENTER);

        var panel = UiFlow.vertical(UiSizing.fixed(width), UiSizing.fixed(height))
            .padding(UiInsets.of(12))
            .gap(8);
        panel.surface(UiKitSurfaces.borderedCard(
            colors.surface(), colors.border(), UiTokens.density().panelRadius()));

        var title = new UiLabel(
            Component.literal(this.tab == Tab.Editor
                ? this.editor.editingId() == null ? "New alert" : "Edit alert"
                : "Alerts").withStyle(UiStyles.heading()),
            colors.textPrimary());
        var close = UiKitButton.subtleIcon(
            UiIcons.CLOSE, 9,
            Component.literal(this.tab == Tab.Editor ? "Close and discard this draft" : "Close alerts"),
            this::onClose);

        var heading = row();
        if (this.tab == Tab.Editor) {
            var cancel = UiKitButton.subtle("Cancel", () -> {
                this.editor.reset();
                this.switchTab(this.returnTab);
            });
            cancel.tooltip(Component.literal("Discard this draft and return to your alerts"));
            heading.child(cancel);
        }
        heading.child(title).child(UiFlow.spacer()).child(close);
        panel.child(heading);
        panel.child(new UiDivider());

        this.tabControl = null;
        this.dismissAllButton = null;
        if (this.tab != Tab.Editor) {
            this.tabControl = UiKitSegmentedControl.tabs(
                List.of(
                    Segment.of(Tab.Inbox, this.tabLabel(Tab.Inbox)),
                    Segment.of(Tab.Active, this.tabLabel(Tab.Active)),
                    Segment.of(Tab.History, this.tabLabel(Tab.History))),
                this.tab,
                this::switchTab);
            this.tabControl.horizontalSizing(UiSizing.expand(100));
            var create = UiKitButton.primary("New alert", () -> {
                this.editor.reset();
                this.returnTab = this.tab;
                this.switchTab(Tab.Editor);
                this.focusSearch();
            });
            panel.child(row(this.tabControl, create));
        }

        this.content = UiFlow.vertical(UiSizing.fill(100), UiSizing.content())
            .padding(UiInsets.of(0, 0, 0, 6))
            .gap(8);
        this.scroller = new UiScrollView(UiSizing.fill(100), UiSizing.expand(100), this.content)
            .scrollbarThickness(3);
        panel.child(this.scroller);

        if (this.tab == Tab.Inbox) {
            this.dismissAllButton = UiKitButton.text("Dismiss all", this::dismissAll);
            this.dismissAllButton.tooltip(WidgetTooltips.wrapped(
                "Move these alerts to History and stop their reminders. "
                    + "Repeating watches resume after dismissal."));
            panel.child(row(this.dismissAllButton));
        }

        this.feedback = new UiWrappedLabel(Component.literal(this.error), colors.error());
        this.feedback.visible(!this.error.isEmpty());
        panel.child(this.feedback);

        root.child(panel);
        this.buildContent(columns);
        this.refreshTabs();
        this.captureRevisions();
    }

    private void buildContent(boolean columns) {
        this.content.clearChildren();
        this.activeQuotes.clear();
        this.productPane = null;
        this.searchControls = null;
        this.alertRows = null;
        this.buyQuote = null;
        this.sellQuote = null;
        this.previewValue = null;
        this.alertTypeControl = null;
        this.saveButton = null;

        if (this.tab != Tab.Editor) {
            this.alertRows = UiFlow.vertical(UiSizing.fill(100), UiSizing.content()).gap(6);
            this.content.child(this.alertRows);
            this.refreshAlertRows();
        } else {
            this.productPane = card();
            this.content.child(this.productPane);
            if (!this.editor.searching()) {
                this.content.child(this.buildSettings(columns));
            }
            this.rebuildProductPane();
            this.refreshPreview();
        }
    }

    private UiFlow buildSettings(boolean columns) {
        var colors = UiTokens.colors();
        var settings = card();
        settings.child(label("Alert type", colors.textSecondary()));
        this.alertTypeControl = this.segmentedChoices(this.editor.mode(), this::switchMode, List.of(
            Segment.of(Kind.Price, "Price", Component.literal("Watch the instant buy or sell price.")),
            Segment.of(Kind.Liquidity, "Liquidity", Component.literal(
                "Watch quantities within your price limit. Hypixel provides the top 30 orders per side."))));
        settings.child(this.alertTypeControl);

        var trade = UiFlow.vertical(UiSizing.fill(100), UiSizing.content()).gap(5);
        var target = UiFlow.vertical(UiSizing.fill(100), UiSizing.content()).gap(5);
        var priceLimit = label("Target price", colors.textSecondary());

        if (this.editor.mode() == Kind.Price) {
            trade.child(label("Price to watch", colors.textSecondary()));
            trade.child(this.segmentedChoices(this.editor.source(), this.editor::source, List.of(
                Segment.of(PriceSource.Buy, "Buy price", Component.literal("Lowest sell offer")),
                Segment.of(PriceSource.Sell, "Sell price", Component.literal("Highest buy order")))));
            target.child(label("Alert when", colors.textSecondary()));
            target.child(this.segmentedChoices(this.editor.direction(), this.editor::direction, List.of(
                Segment.of(Direction.Below, Direction.Below.label(),
                    Component.literal("At or below your target, including equality")),
                Segment.of(Direction.Above, Direction.Above.label(),
                    Component.literal("At or above your target, including equality")))));
        } else {
            trade.child(label("I want to", colors.textSecondary()));
            Consumer<LiquiditySide> select = side -> {
                this.editor.liquiditySide(side);
                priceLimit.text(Component.literal(side == LiquiditySide.SellOffers
                    ? "Maximum price per item" : "Minimum price per item"));
            };
            select.accept(this.editor.liquiditySide());
            trade.child(this.segmentedChoices(this.editor.liquiditySide(), select, List.of(
                Segment.of(LiquiditySide.SellOffers, "Buy instantly",
                    Component.literal("Buy from sell offers at or below your maximum price.")),
                Segment.of(LiquiditySide.BuyOrders, "Sell instantly",
                    Component.literal("Sell to buy orders at or above your minimum price.")))));
            target.child(label("Item quantity", colors.textSecondary()));
            var quantity = new UiTextBox("e.g. 1,250")
                .maxLength(32)
                .value(this.editor.quantity())
                .onChanged(value -> {
                    this.editor.quantity(value);
                    this.setError("");
                    this.refreshPreview();
                });
            quantity.onBlur(() -> quantity.value(this.editor.formatQuantity()));
            target.child(quantity);
        }

        settings.child(columns
            ? splitRow(trade, target).gap(12)
            : UiFlow.vertical(UiSizing.fill(100), UiSizing.content()).gap(7).child(trade).child(target));

        var helpIcon = UiIconView.tinted(UiIcons.HELP, 10, 12, colors::textMuted);
        helpIcon.tooltip(WidgetTooltips.wrapped("""
            Expressions: Use +, -, *, / and parentheses ().
            Reference current prices with buy and sell.
            Examples: buy * 1.1, sell - 10k or 2.5m.
            Expressions resolve to a fixed target when saved."""));
        settings.child(row(priceLimit, helpIcon));

        var expression = new UiTextBox("e.g. 1,250 or buy * 1.1")
            .maxLength(256)
            .value(this.editor.expression())
            .onChanged(value -> {
                this.editor.expression(value);
                this.setError("");
                this.refreshPreview();
            });
        settings.child(expression);

        settings.child(label("Trigger again", colors.textSecondary()));
        if (this.contentWidth < 360) {
            var choices = this.choices(this.editor.lifecycle(), this.editor::lifecycle,
                new Choice<>(AlertLifecycle.Once, AlertLifecycle.Once.label(), AlertLifecycle.Once.description()),
                new Choice<>(AlertLifecycle.Repeat, AlertLifecycle.Repeat.label(),
                    AlertLifecycle.Repeat.description()));
            settings.child(UiFlow.vertical(UiSizing.fill(100), UiSizing.content()).gap(4)
                .child(choices[0].horizontalSizing(UiSizing.fill(100)))
                .child(choices[1].horizontalSizing(UiSizing.fill(100))));
        } else {
            settings.child(this.segmentedChoices(this.editor.lifecycle(), this.editor::lifecycle, List.of(
                Segment.of(AlertLifecycle.Once, AlertLifecycle.Once.label(),
                    Component.literal(AlertLifecycle.Once.description())),
                Segment.of(AlertLifecycle.Repeat, AlertLifecycle.Repeat.label(),
                    Component.literal(AlertLifecycle.Repeat.description())))));
        }

        this.previewValue = new UiWrappedLabel(Component.empty(), colors.textPrimary());
        this.previewValue.margins(UiInsets.both(0, 3));
        settings.child(this.previewValue);

        this.saveButton = UiKitButton.primary(
            this.editor.editingId() == null ? "Create alert" : "Save changes",
            this::save);
        this.saveButton.sizing(UiSizing.fill(100), UiSizing.fixed(22));
        settings.child(this.saveButton);
        return settings;
    }

    private <E> UiKitSegmentedControl<E> segmentedChoices(
        E selected,
        Consumer<E> select,
        List<Segment<E>> segments
    ) {
        return UiKitSegmentedControl.fill(segments, selected, value -> {
            select.accept(value);
            this.setError("");
            this.refreshPreview();
        });
    }

    @SafeVarargs
    private final <E> UiKitButton[] choices(E selected, Consumer<E> select, Choice<E>... choices) {
        var buttons = new UiKitButton[choices.length];
        for (int index = 0; index < choices.length; index++) {
            var choice = choices[index];
            buttons[index] = UiKitButton.text(choice.label(), () -> {
                select.accept(choice.value());
                for (int item = 0; item < choices.length; item++) {
                    buttons[item].selected(choices[item].value().equals(choice.value()));
                }
                this.setError("");
                this.refreshPreview();
            }).selected(choice.value().equals(selected));
            buttons[index].tooltip(WidgetTooltips.wrapped(choice.description()));
        }
        return buttons;
    }

    private void rebuildProductPane() {
        if (this.productPane == null) {
            return;
        }
        var colors = UiTokens.colors();
        this.productPane.clearChildren();
        this.searchControls = null;
        this.buyQuote = null;
        this.sellQuote = null;

        if (this.editor.searching()) {
            var heading = row(label("Search items", colors.textPrimary()), UiFlow.spacer());
            if (this.editor.product() != null) {
                heading.child(UiKitButton.subtle("Cancel", this::cancelSearch));
            }
            this.productPane.child(heading);
            this.searchControls = new ProductSearchControls(this.data,
                query -> ProductSearchControls.marketResults(this.data, query), this.contentWidth, this.resultHeight,
                this.editor.query(), this.editor::query, this::selectProduct);
            this.productPane.child(this.searchControls);
            return;
        }

        var changeItem = UiKitButton.text("Change item", this::beginSearch);
        var itemInfo = UiKitButton.text("Item info", this::openItemInfo);
        var actions = row(itemInfo, changeItem);
        actions.horizontalSizing(UiSizing.content());
        boolean inline = this.contentWidth >= 360;
        int nameWidth = this.contentWidth - (inline ? 180 : 16);
        var product = new ProductSearchRow(this.data, this.editor.product(), nameWidth, false, null);
        product.horizontalSizing(UiSizing.expand(100));
        if (inline) {
            this.productPane.child(row(product, actions));
        } else {
            this.productPane.child(product).child(actions);
        }

        int quoteWidth = this.contentWidth - 16;
        this.buyQuote = new UiLabel(Component.empty(), colors.textPrimary()).maxWidth(quoteWidth);
        this.sellQuote = new UiLabel(Component.empty(), colors.textPrimary()).maxWidth(quoteWidth);
        var quotes = UiFlow.vertical(UiSizing.fill(100), UiSizing.content()).gap(4);
        quotes.child(this.buyQuote).child(this.sellQuote);
        this.productPane.child(quotes);
        this.refreshQuotes();
    }

    private void openItemInfo() {
        var product = this.editor.product();
        if (product == null || !this.sameSession()) {
            return;
        }
        if (!this.openItemInfo.test(this, product)) {
            this.setError("Item Info is disabled in settings.");
        }
    }

    private void selectProduct(IndexedProduct product) {
        this.editor.select(this.data.refreshIndexedProduct(product));
        this.clearUiFocus();
        this.setError("");
        this.rebuild();
    }

    private void beginSearch() {
        this.editor.beginSearch();
        this.setError("");
        this.rebuild();
        this.focusSearch();
    }

    private void cancelSearch() {
        this.editor.cancelSearch();
        this.clearUiFocus();
        this.rebuild();
    }

    private void switchMode(Kind mode) {
        if (this.editor.mode() != mode) {
            var host = this.uiHost();
            boolean restoreFocus = host != null
                && this.alertTypeControl != null
                && host.focused() == this.alertTypeControl;
            boolean keepKeyboard = host != null && host.isKeyboardFocusVisible();
            double offset = this.scrollOffset();
            this.editor.mode(mode);
            this.error = "";
            this.rebuild();
            this.restoreScroll(offset);
            if (restoreFocus && this.alertTypeControl != null) {
                host.focus(this.alertTypeControl, keepKeyboard);
            }
        }
    }

    private void refreshQuotes() {
        if (this.buyQuote == null || this.editor.product() == null) {
            return;
        }
        var prices = this.data.getMarketPrices(ProductIdentity.fromIndex(this.editor.product()));
        this.buyQuote.text(priceLabel(PriceSource.Buy).append(Component.literal("   "))
            .append(PriceSource.Buy.price(prices).<Component>map(AlertNotice::coins)
                .orElse(Component.literal("unavailable").withStyle(UiStyles.muted()))));
        this.sellQuote.text(priceLabel(PriceSource.Sell).append(Component.literal("   "))
            .append(PriceSource.Sell.price(prices).<Component>map(AlertNotice::coins)
                .orElse(Component.literal("unavailable").withStyle(UiStyles.muted()))));
    }

    private AlertResult<AlertDefinition> resolveDraft() {
        if (!this.editor.hasSelection()) {
            return AlertResult.err("Choose an item to continue.");
        }
        if (this.editor.editingId() != null && this.manager.alerts().stream()
            .noneMatch(alert -> alert.id.equals(this.editor.editingId()))) {
            return AlertResult.err("This alert no longer exists. Cancel the edit to continue.");
        }
        return this.editor.resolve(
            this.data.getMarketPrices(ProductIdentity.fromIndex(this.editor.product())),
            System.currentTimeMillis());
    }

    private void refreshPreview() {
        if (this.previewValue == null || this.saveButton == null) {
            return;
        }
        var resolved = this.resolveDraft();
        this.saveButton.active(resolved.isOk());
        this.previewValue.color(UiTokens.colors().textPrimary());
        switch (resolved) {
            case AlertResult.Err<AlertDefinition>(var message) -> {
                boolean emptyPrompt = this.editor.mode() == Kind.Price
                    && this.editor.expression().isBlank()
                    && this.editor.hasSelection();
                this.previewValue.color(emptyPrompt ? UiTokens.colors().textMuted() : UiTokens.colors().warning());
                this.previewValue.text(Component.literal(emptyPrompt ? "Enter your target price" : message));
                this.saveButton.tooltip(Component.literal(message));
            }
            case AlertResult.Ok<AlertDefinition>(var definition) -> {
                var preview = AlertNotice.conditionText(definition.condition());
                if (definition.condition() instanceof AlertCondition.Price price
                    && price.type().source()
                        .price(this.data.getMarketPrices(ProductIdentity.fromIndex(definition.product())))
                        .isEmpty()) {
                    preview.append(Component.literal("\nWaiting for a current quote.")
                        .withStyle(UiStyles.primary()));
                }
                this.previewValue.text(preview);
                this.saveButton.tooltip((Component) null);
            }
        }
    }

    private void save() {
        try {
            var result = this.resolveDraft()
                .flatMap(definition -> this.manager.saveAlert(
                    this.editor.editingId(), definition, this.editor.lifecycle()));
            switch (result) {
                case AlertResult.Err<Alert>(var message) -> {
                    this.setError(message);
                    this.refreshPreview();
                }
                case AlertResult.Ok<Alert>(var alert) -> this.showSavedAlert(alert);
            }
        } catch (RuntimeException err) {
            this.setError(errorMessage(err));
            this.refreshPreview();
        }
    }

    private void showSavedAlert(Alert alert) {
        this.editor.reset();
        this.error = "";
        this.tab = this.manager.awaitingDismissal(alert) ? Tab.Inbox : Tab.Active;
        this.rebuild();
    }

    private void refreshAlertRows() {
        if (this.alertRows == null) {
            return;
        }
        double offset = this.scrollOffset();
        this.alertRows.clearChildren();
        this.activeQuotes.clear();
        if (this.tab == Tab.Active) {
            for (var alert : this.manager.alerts()) {
                this.alertRows.child(this.activeAlertRow(alert));
            }
        } else {
            for (var entry : this.tab == Tab.Inbox ? this.manager.inbox() : this.manager.history()) {
                this.alertRows.child(this.reachedAlertRow(entry));
            }
        }
        if (this.alertRows.children().isEmpty()) {
            this.alertRows.child(new UiLabel(Component.literal(switch (this.tab) {
                case Inbox -> "No pending alerts";
                case Active -> "No watches";
                default -> "No history";
            }), UiTokens.colors().textMuted()).maxWidth(this.contentWidth - 12));
        }
        this.refreshActiveQuotes();
        this.restoreScroll(offset);
    }

    private UiFlow activeAlertRow(Alert alert) {
        var product = this.data.refreshIndexedProduct(alert.product);
        var current = new UiLabel(Component.empty(), UiTokens.colors().textPrimary());
        this.activeQuotes.add(new ActiveQuote(alert, current, false));
        return this.alertRow(alert, product, Component.literal(alert.lifecycle.description()), current,
            UiKitButton.text("Edit", () -> this.edit(alert.id)),
            UiKitButton.text("Delete", () -> this.delete(alert.id, false)));
    }

    private UiFlow reachedAlertRow(ReachedAlert entry) {
        var alert = entry.alert();
        var product = this.data.refreshIndexedProduct(alert.product);
        var observed = AlertNotice.from(entry, product).observation();
        UiLabel current = null;
        var buttons = new ArrayList<UiKitButton>();
        if (entry.pending()) {
            current = new UiLabel(Component.empty(), UiTokens.colors().textPrimary());
            this.activeQuotes.add(new ActiveQuote(alert, current, true));
            buttons.add(UiKitButton.primary("Open Bazaar", () -> this.openBazaar(product)));
            var done = UiKitButton.text("Dismiss", () -> this.dismiss(entry.id()));
            done.tooltip(WidgetTooltips.wrapped(
                "Move to History and stop reminders. A repeating watch resumes."));
            buttons.add(done);
        } else if (this.manager.alerts().stream().noneMatch(active -> active.matches(alert))) {
            var again = UiKitButton.text("Watch again", () -> this.watchAgain(entry.id()));
            again.tooltip(Component.literal("Create a new alert with this saved condition."));
            buttons.add(again);
        }
        if (!entry.pending()) {
            buttons.add(UiKitButton.text("Delete", () -> this.delete(entry.id(), true)));
        }
        var details = Component.literal("Triggered " + captureTime(entry.reachedAt()) + "\n").append(observed);
        if (!entry.pending()) {
            details.append("\nDismissed " + captureTime(entry.dismissedAt()));
        }
        return this.alertRow(alert, product, details, current, buttons.toArray(UiKitButton[]::new));
    }

    private void openBazaar(IndexedProduct product) {
        if (this.sameSession()) {
            GameUtils.setScreen(null);
            GameUtils.runCommand("bz " + product.strippedName());
        }
    }

    private UiFlow alertRow(
        Alert alert,
        IndexedProduct product,
        @Nullable Component details,
        @Nullable UiLabel current,
        UiKitButton... buttons
    ) {
        var card = UiFlow.vertical(UiSizing.fill(100), UiSizing.content())
            .padding(UiInsets.of(7))
            .gap(4);
        card.surface(UiKitSurfaces.raisedCard());

        int detailsWidth = this.contentWidth - 18;
        int actionWidth = 0;
        for (var button : buttons) {
            actionWidth += Minecraft.getInstance().font.width(button.message()) + 16;
        }
        actionWidth += Math.max(0, buttons.length - 1) * 6;
        var conditionText = AlertNotice.conditionText(alert.condition);
        boolean inlineActions = detailsWidth >= Minecraft.getInstance().font.width(conditionText) + actionWidth + 6;
        int textWidth = inlineActions ? detailsWidth - actionWidth - 6 : detailsWidth;

        card.child(new ProductSearchRow(this.data, product, detailsWidth, false, null));

        var lines = UiFlow.vertical(UiSizing.expand(100), UiSizing.content()).gap(3);
        var condition = new UiLabel(conditionText, UiTokens.colors().textPrimary()).maxWidth(textWidth);
        lines.child(condition);
        if (details != null) {
            condition.tooltip(WidgetTooltips.wrapped(List.of(details)));
        }
        if (current != null) {
            lines.child(current.maxWidth(textWidth));
        }

        var actions = row(buttons);
        actions.horizontalSizing(UiSizing.content());
        if (inlineActions) {
            card.child(row(lines, actions));
        } else {
            lines.horizontalSizing(UiSizing.fill(100));
            card.child(lines).child(actions);
        }
        return card;
    }

    private void refreshActiveQuotes() {
        for (var quote : this.activeQuotes) {
            var alert = quote.alert();
            var observation = this.manager.currentObservation(alert);
            if (observation.isEmpty()) {
                quote.label().text(Component.literal("Waiting for fresh market data.").withStyle(UiStyles.muted()));
                quote.label().tooltip((Component) null);
                continue;
            }
            boolean reached = alert.condition.isReached(observation.get());
            String state = quote.event() ? reached ? "Still met" : "No longer met" : reached ? "Target met" : "Now";
            if (!quote.event() && this.manager.awaitingDismissal(alert)) {
                state = "Paused until dismissed";
            } else if (!quote.event() && alert.waitingForReset()) {
                state = "Waiting for a new crossing";
            }
            var value = Component.literal(state + ": ").withStyle(UiStyles.heading())
                .append(AlertNotice.valueText(observation.get()));
            MutableComponent tooltip;
            switch (observation.get()) {
                case AlertCondition.Observation.Price price -> {
                    double difference = price.value() - ((AlertCondition.Price) alert.condition).price();
                    tooltip = value.copy();
                    if (difference != 0) {
                        tooltip.append(Component.literal(" (").withStyle(UiStyles.primary()))
                            .append(AlertNotice.coins(Math.abs(difference)))
                            .append(Component.literal(difference > 0 ? " above)" : " below)")
                                .withStyle(UiStyles.primary()));
                    }
                }
                case AlertCondition.Observation.Liquidity liquidity -> {
                    long difference = liquidity.quantity() - ((AlertCondition.Liquidity) alert.condition).quantity();
                    tooltip = value.copy().append(Component.literal(" (" + AlertNotice.items(Math.abs(difference))
                        + (difference < 0 ? " short)" : " extra)"))
                        .withStyle(UiStyles.primary()));
                }
            }
            quote.label().text(value);
            quote.label().tooltip(tooltip);
        }
    }

    private void dismiss(UUID id) {
        this.manager.dismiss(id);
        this.rebuild();
    }

    private void dismissAll() {
        this.manager.dismissAll();
        this.rebuild();
    }

    private void edit(UUID id) {
        var alert = this.manager.alerts().stream().filter(candidate -> candidate.id.equals(id)).findFirst();
        if (alert.isEmpty()) {
            this.setError("That alert is no longer active.");
            this.refreshAlertRows();
            return;
        }
        var selected = alert.get();
        if (this.tab != Tab.Editor) {
            this.returnTab = this.tab;
        }
        this.editor.edit(id, this.data.refreshIndexedProduct(selected.product), selected.condition);
        this.editor.lifecycle(selected.lifecycle);
        this.error = "";
        this.tab = Tab.Editor;
        this.rebuild();
    }

    private void watchAgain(UUID id) {
        try {
            switch (this.manager.watchAgain(id)) {
                case AlertResult.Err<Alert>(var message) -> {
                    this.setError(message);
                    this.refreshAlertRows();
                }
                case AlertResult.Ok<Alert>(var alert) -> this.showSavedAlert(alert);
            }
        } catch (RuntimeException err) {
            this.setError(errorMessage(err));
            this.refreshAlertRows();
        }
    }

    private void delete(UUID id, boolean history) {
        try {
            if (history) {
                this.manager.removeHistoryEntry(id);
            } else {
                this.manager.removeAlert(id);
            }
        } catch (RuntimeException err) {
            this.setError(errorMessage(err));
        }
        this.refreshAlertRows();
        this.refreshTabs();
    }

    private void switchTab(Tab tab) {
        if (this.tab == tab) {
            return;
        }
        var host = this.uiHost();
        boolean restoreTabFocus = host != null
            && this.tabControl != null
            && host.focused() == this.tabControl
            && tab != Tab.Editor;
        boolean keepKeyboard = host != null && host.isKeyboardFocusVisible();
        this.tab = tab;
        if (tab != Tab.Editor) {
            this.returnTab = tab;
        }
        this.error = "";
        this.rebuild();
        if (restoreTabFocus && this.tabControl != null) {
            host.focus(this.tabControl, keepKeyboard);
        }
    }

    private void refreshTabs() {
        if (this.tab != Tab.Editor && this.tabControl != null) {
            this.tabControl.updateLabel(Tab.Inbox, this.tabLabel(Tab.Inbox));
            this.tabControl.updateLabel(Tab.Active, this.tabLabel(Tab.Active));
            this.tabControl.updateLabel(Tab.History, this.tabLabel(Tab.History));
            this.tabControl.select(this.tab);
            if (this.dismissAllButton != null) {
                this.dismissAllButton.active(this.manager.pendingCount() > 0);
            }
        }
    }

    private String tabLabel(Tab candidate) {
        return switch (candidate) {
            case Inbox -> "Inbox (" + this.manager.pendingCount() + ")";
            case Active -> "Watching (" + this.manager.alerts().size() + ")";
            case History -> "History (" + this.manager.history().size() + ")";
            case Editor -> "";
        };
    }

    private void captureRevisions() {
        this.marketRevision = this.data.marketChanges().revision();
        this.indexRevision = this.data.indexChanges().revision();
        this.alertRevision = this.manager.changes().revision();
    }

    @Override
    public void tick() {
        super.tick();
        boolean marketChanged = this.marketRevision != this.data.marketChanges().revision();
        boolean indexChanged = this.indexRevision != this.data.indexChanges().revision();
        boolean alertsChanged = this.alertRevision != this.manager.changes().revision();
        if (!marketChanged && !indexChanged && !alertsChanged) {
            return;
        }
        this.captureRevisions();
        if (indexChanged && this.editor.product() != null) {
            this.editor.refreshProduct(this.data.refreshIndexedProduct(this.editor.product()));
            if (this.tab == Tab.Editor && !this.editor.searching()) {
                this.rebuildProductPane();
            }
        }
        if (this.tab != Tab.Editor) {
            if (alertsChanged || indexChanged) {
                this.refreshAlertRows();
            } else if (marketChanged) {
                this.refreshActiveQuotes();
            }
        } else {
            if (marketChanged || indexChanged) {
                if (this.searchControls != null) {
                    this.searchControls.refresh(false);
                }
                this.refreshQuotes();
            }
            this.refreshPreview();
        }
        this.refreshTabs();
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (this.tab == Tab.Editor && this.editor.searching()) {
            if (event.isEscape() && this.editor.product() != null) {
                this.cancelSearch();
                return true;
            }
            var selection = this.searchControls == null ? null : this.searchControls.selectionFor(event);
            if (selection != null) {
                this.selectProduct(selection);
                return true;
            }
        }
        return super.keyPressed(event);
    }

    private void focusSearch() {
        if (this.searchControls != null) {
            this.searchControls.focusSearch();
        }
    }

    private void clearUiFocus() {
        var host = this.uiHost();
        if (host != null) {
            host.focus(null);
        }
    }

    private void rebuild() {
        var host = this.uiHost();
        if (host == null) {
            return;
        }
        this.clearUiFocus();
        host.root().clearChildren();
        this.build(host.root());
        host.ensureLayout();
    }

    @Override
    public void resize(int width, int height) {
        double offset = this.scrollOffset();
        var searchState = this.searchControls == null ? null : this.searchControls.saveViewState();
        super.resize(width, height);
        this.restoreScroll(offset);
        if (this.searchControls != null && searchState != null) {
            this.searchControls.restoreViewState(searchState);
        }
    }

    private double scrollOffset() {
        return this.scroller == null ? 0.0 : this.scroller.scrollOffset();
    }

    private void restoreScroll(double offset) {
        if (this.scroller != null) {
            this.scroller.restoreScrollOffset(offset);
        }
    }

    @Override
    public void onClose() {
        this.editor.reset();
        GameUtils.setScreen(this.returnScreen());
    }

    private @Nullable Screen returnScreen() {
        if (!this.sameSession() || this.parent instanceof ChatScreen) {
            return null;
        }
        if (this.parent instanceof AbstractContainerScreen<?> container
            && (Minecraft.getInstance().player == null
                || Minecraft.getInstance().player.containerMenu != container.getMenu())) {
            return null;
        }
        return this.parent;
    }

    private boolean sameSession() {
        return this.runtime.isRunning()
            && Minecraft.getInstance().level == this.parentLevel
            && Minecraft.getInstance().getConnection() == this.parentConnection
            && this.runtime.sessionGeneration() == this.sessionGeneration;
    }

    private void setError(String error) {
        this.error = error;
        this.feedback.text(Component.literal(error));
        this.feedback.visible(!error.isEmpty());
    }

    private static UiFlow card() {
        var card = UiFlow.vertical(UiSizing.fill(100), UiSizing.content())
            .padding(UiInsets.of(8))
            .gap(7);
        card.surface(UiKitSurfaces.raisedCard());
        return card;
    }

    private static UiFlow row(UiNode... children) {
        return UiFlow.row(children).gap(6);
    }

    private static UiFlow splitRow(UiNode first, UiNode second) {
        first.horizontalSizing(UiSizing.expand(50));
        second.horizontalSizing(UiSizing.expand(50));
        return UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
            .verticalAlignment(UiAlign.Vertical.CENTER)
            .gap(6)
            .child(first)
            .child(second);
    }

    private static UiLabel label(String value, int color) {
        return new UiLabel(Component.literal(value), color);
    }

    private static MutableComponent priceLabel(PriceSource source) {
        return Component.literal(source == PriceSource.Buy ? "Buy price" : "Sell price")
            .withStyle(UiStyles.primary());
    }

    private static String captureTime(long timestamp) {
        return CAPTURE_TIME.format(Instant.ofEpochMilli(timestamp));
    }

    private static String errorMessage(Throwable error) {
        return error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
    }

    private record Choice<E>(E value, String label, String description) {}

    private record ActiveQuote(Alert alert, UiLabel label, boolean event) {}

    private enum Tab {
        Editor,
        Active,
        Inbox,
        History
    }
}
