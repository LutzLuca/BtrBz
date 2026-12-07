package com.github.lutzluca.btrbz.core.ui;

import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.IndexedProduct;
import com.mojang.blaze3d.platform.InputConstants;
import io.wispforest.owo.ui.component.TextBoxComponent;
import io.wispforest.owo.ui.container.FlowLayout;
import io.wispforest.owo.ui.container.UIContainers;
import io.wispforest.owo.ui.core.Sizing;
import io.wispforest.owo.ui.core.UIComponent;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.client.input.KeyEvent;
import org.jetbrains.annotations.Nullable;

/** Mounted product search input and scrollable result list. */
public final class ProductSearchControls extends FlowLayout {
    private static final int SEARCH_LIMIT = 12;

    private final BazaarData data;
    private final Function<String, Results> lookup;
    private final int productWidth;
    private final TextBoxComponent searchBox;
    private final FlowLayout resultRows;
    private final RestorableVerticalScrollContainer<FlowLayout> scroller;
    private final Consumer<IndexedProduct> select;
    private Results results = new Results(List.of(), "");

    public ProductSearchControls(
        BazaarData data,
        Function<String, Results> lookup,
        int productWidth,
        int resultHeight,
        String query,
        Consumer<String> queryChanged,
        Consumer<IndexedProduct> select
    ) {
        super(Sizing.fill(100), Sizing.content(), Algorithm.VERTICAL);
        this.data = data;
        this.lookup = lookup;
        this.productWidth = productWidth;
        this.select = select;
        this.gap(7);
        this.searchBox = UiComponents.textBox("Search items by name");
        this.searchBox.setMaxLength(120);
        this.searchBox.text(query);
        this.searchBox.onChanged().subscribe(value -> {
            queryChanged.accept(value);
            this.refresh(true);
        });
        this.child(UiComponents.field(this.searchBox));
        this.resultRows = UIContainers.verticalFlow(Sizing.fill(100), Sizing.content());
        this.resultRows.gap(3);
        this.scroller = new RestorableVerticalScrollContainer<>(Sizing.fill(100), Sizing.fixed(resultHeight),
            this.resultRows);
        this.scroller.scrollbarThiccness(3);
        this.child(this.scroller);
        this.refresh(true);
    }

    public static Results marketResults(BazaarData data, String query) {
        var matches = data.searchProducts(query, SEARCH_LIMIT);
        String hint = !data.hasMarketData()
            ? "Market data unavailable"
            : matches.isEmpty() && !query.isBlank() ? "No matches" : "";
        return new Results(matches, hint);
    }

    public void refresh(boolean force) {
        var next = this.lookup.apply(this.searchBox.getValue());
        if (!force && next.equals(this.results)) {
            return;
        }
        if (force) {
            this.scroller.restoreScrollOffset(0);
        }
        this.results = next;
        this.resultRows.clearChildren();
        if (next.matches().isEmpty()) {
            if (!next.emptyHint().isEmpty()) {
                this.resultRows.child(UiComponents.label(next.emptyHint(), UiStyles.palette().textPrimary())
                    .maxWidth(this.productWidth - 24));
            }
            return;
        }
        for (var product : next.matches()) {
            boolean duplicate = next.matches().stream().filter(other -> other.strippedName()
                .equalsIgnoreCase(product.strippedName())).count() > 1;
            this.resultRows.child(new ProductSearchRow(this.data, product, this.productWidth - 20, duplicate,
                () -> this.select.accept(product)));
        }
    }

    public @Nullable IndexedProduct selectionFor(KeyEvent event) {
        if (this.searchFocused()
            && (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER)
            && !this.results.matches().isEmpty()) {
            return this.results.matches().getFirst();
        }
        return null;
    }

    public void focusSearch() {
        var handler = this.focusHandler();
        if (handler != null) {
            handler.focus(this.searchBox, UIComponent.FocusSource.MOUSE_CLICK);
        }
    }

    public ViewState saveViewState() {
        return new ViewState(this.scroller.savedScrollOffset(), this.searchFocused());
    }

    public void restoreViewState(ViewState state) {
        this.scroller.restoreScrollOffset(state.scrollOffset());
        if (state.searchFocused()) {
            this.focusSearch();
        }
    }

    private boolean searchFocused() {
        var handler = this.focusHandler();
        return handler != null && handler.focused() == this.searchBox;
    }

    public record ViewState(double scrollOffset, boolean searchFocused) {}

    public record Results(List<IndexedProduct> matches, String emptyHint) {
        public Results {
            matches = List.copyOf(matches);
            emptyHint = emptyHint == null ? "" : emptyHint;
        }
    }
}
