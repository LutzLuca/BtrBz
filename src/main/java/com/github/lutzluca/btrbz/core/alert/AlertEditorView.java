package com.github.lutzluca.btrbz.core.alert;

import com.github.lutzluca.btrbz.core.alert.AlertCondition.Kind;
import com.github.lutzluca.btrbz.core.alert.AlertCondition.LiquiditySide;
import com.github.lutzluca.btrbz.core.alert.AlertType.Direction;
import com.github.lutzluca.btrbz.core.alert.AlertType.PriceSource;
import com.github.lutzluca.btrbz.core.appearance.UiColor;
import com.github.lutzluca.btrbz.core.ui.ProductSearchControls;
import com.github.lutzluca.btrbz.core.ui.ProductSearchRow;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.kit.UiAlign;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiIconView;
import com.github.lutzluca.btrbz.core.ui.kit.UiInsets;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitButton;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitSegmentedControl;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitSegmentedControl.Segment;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitSurfaces;
import com.github.lutzluca.btrbz.core.ui.kit.UiLabel;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.kit.UiTextBox;
import com.github.lutzluca.btrbz.core.ui.kit.UiWrappedLabel;
import com.github.lutzluca.btrbz.core.ui.style.UiIcons;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetTooltips;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.IndexedProduct;
import com.github.lutzluca.btrbz.data.ProductIdentity;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.jetbrains.annotations.Nullable;

/** Builds and updates the AlertScreen editor tab (product picker, live quotes, and condition form). */
final class AlertEditorView {
    private final BazaarData data;
    private final AlertManager manager;
    private final AlertEditorState editor;
    private final BooleanSupplier showItemInfoAction;
    private final Callbacks callbacks;

    private int contentWidth;
    private int resultHeight;
    private @Nullable UiFlow productPane;
    private @Nullable ProductSearchControls searchControls;
    private @Nullable UiLabel buyQuote;
    private @Nullable UiLabel sellQuote;
    private @Nullable UiWrappedLabel previewValue;
    private @Nullable UiKitSegmentedControl<Kind> alertTypeControl;
    private @Nullable UiKitButton saveButton;

    AlertEditorView(
        BazaarData data,
        AlertManager manager,
        AlertEditorState editor,
        BooleanSupplier showItemInfoAction,
        Callbacks callbacks
    ) {
        this.data = data;
        this.manager = manager;
        this.editor = editor;
        this.showItemInfoAction = showItemInfoAction;
        this.callbacks = callbacks;
    }

    void resetControls() {
        this.productPane = null;
        this.searchControls = null;
        this.buyQuote = null;
        this.sellQuote = null;
        this.previewValue = null;
        this.alertTypeControl = null;
        this.saveButton = null;
    }

    void mount(UiFlow target, int contentWidth, int resultHeight, boolean columns) {
        this.resetControls();
        this.contentWidth = contentWidth;
        this.resultHeight = resultHeight;

        this.productPane = card();
        target.child(this.productPane);
        if (!this.editor.searching()) {
            target.child(this.buildSettings(columns));
        }
        this.rebuildProductPane();
        this.refreshPreview();
    }

    @Nullable
    UiKitSegmentedControl<Kind> alertTypeControl() {
        return this.alertTypeControl;
    }

    void focusSearch() {
        if (this.searchControls != null) {
            this.searchControls.focusSearch();
        }
    }

    @Nullable
    ProductSearchControls.ViewState saveSearchViewState() {
        return this.searchControls == null ? null : this.searchControls.saveViewState();
    }

    void restoreSearchViewState(@Nullable ProductSearchControls.ViewState state) {
        if (this.searchControls != null && state != null) {
            this.searchControls.restoreViewState(state);
        }
    }

    void refreshSearchResults() {
        if (this.searchControls != null) {
            this.searchControls.refresh(false);
        }
    }

    boolean handleKeyPressed(KeyEvent event) {
        if (!this.editor.searching()) {
            return false;
        }
        if (event.isEscape() && this.editor.product() != null) {
            this.callbacks.onCancelSearch().run();
            return true;
        }
        var selection = this.searchControls == null ? null : this.searchControls.selectionFor(event);
        if (selection != null) {
            this.callbacks.onSelectProduct().accept(selection);
            return true;
        }
        return false;
    }

    void rebuildProductPane() {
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
                heading.child(UiKitButton.subtle("Cancel", this.callbacks.onCancelSearch()));
            }
            this.productPane.child(heading);
            this.searchControls = new ProductSearchControls(
                this.data,
                query -> ProductSearchControls.marketResults(this.data, query),
                this.contentWidth,
                this.resultHeight,
                this.editor.query(),
                this.editor::query,
                this.callbacks.onSelectProduct());
            this.productPane.child(this.searchControls);
            return;
        }

        var changeItem = UiKitButton.text("Change item", this.callbacks.onBeginSearch());
        var actions = this.showItemInfoAction.getAsBoolean()
            ? row(UiKitButton.text("Item info", this.callbacks.onOpenItemInfo()), changeItem)
            : row(changeItem);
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

    void refreshQuotes() {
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

    AlertResult<AlertDefinition> resolveDraft() {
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

    void refreshPreview() {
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

    private UiFlow buildSettings(boolean columns) {
        var colors = UiTokens.colors();
        var settings = card();
        settings.child(label("Alert type", colors.textSecondary()));
        this.alertTypeControl = this.segmentedChoices(
            this.editor.mode(),
            this.callbacks.onSwitchMode(),
            List.of(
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
                Segment.of(PriceSource.Buy, "Instant buy", Component.literal("Lowest sell offer")),
                Segment.of(PriceSource.Sell, "Instant sell", Component.literal("Highest buy order")))));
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
                    this.callbacks.onClearError().run();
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
                this.callbacks.onClearError().run();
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
            this.callbacks.onSave());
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
            this.callbacks.onClearError().run();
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
                this.callbacks.onClearError().run();
                this.refreshPreview();
            }).selected(choice.value().equals(selected));
            buttons[index].tooltip(WidgetTooltips.wrapped(choice.description()));
        }
        return buttons;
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
        return Component.literal(source == PriceSource.Buy ? "Instant buy" : "Instant sell")
            .withStyle(UiStyles.color(source == PriceSource.Buy ? UiColor.Buy : UiColor.Sell));
    }

    record Callbacks(
        Consumer<Kind> onSwitchMode,
        Consumer<IndexedProduct> onSelectProduct,
        Runnable onBeginSearch,
        Runnable onCancelSearch,
        Runnable onOpenItemInfo,
        Runnable onSave,
        Runnable onClearError
    ) {}

    private record Choice<E>(E value, String label, String description) {}
}
