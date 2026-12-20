package com.github.lutzluca.btrbz.core.ui;

import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiInsets;
import com.github.lutzluca.btrbz.core.ui.kit.UiLabel;
import com.github.lutzluca.btrbz.core.ui.kit.UiScrollView;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.kit.UiTextBox;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.IndexedProduct;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/** Mounted product search input and scrollable result list. */
public final class ProductSearchControls extends UiFlow {
    private static final int SEARCH_LIMIT = 12;

    private final BazaarData data;
    private final Function<String, Results> lookup;
    private final int productWidth;
    private final UiTextBox searchBox;
    private final UiFlow resultRows;
    private final UiScrollView scroller;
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
        super(Axis.VERTICAL, UiSizing.fill(100), UiSizing.content());
        this.data = data;
        this.lookup = lookup;
        this.productWidth = productWidth;
        this.select = select;
        this.gap(7);

        this.searchBox = new UiTextBox("Search items by name")
            .maxLength(120)
            .value(query)
            .onChanged(value -> {
                queryChanged.accept(value);
                this.refresh(true);
            });
        this.child(this.searchBox);

        this.resultRows = UiFlow.vertical(UiSizing.fill(100), UiSizing.content())
            .padding(UiInsets.of(0, 0, 0, 5))
            .gap(3);
        this.scroller = new UiScrollView(UiSizing.fill(100), UiSizing.fixed(resultHeight), this.resultRows)
            .scrollbarThickness(3);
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
        var next = this.lookup.apply(this.searchBox.value());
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
                this.resultRows.child(new UiLabel(
                    Component.literal(next.emptyHint()),
                    UiTokens.colors().textMuted()).maxWidth(this.productWidth - 24));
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
        var currentHost = this.host();
        if (currentHost != null) {
            currentHost.focus(this.searchBox);
        }
    }

    public ViewState saveViewState() {
        return new ViewState(this.scroller.scrollOffset(), this.searchFocused());
    }

    public void restoreViewState(ViewState state) {
        this.scroller.restoreScrollOffset(state.scrollOffset());
        if (state.searchFocused()) {
            this.focusSearch();
        }
    }

    private boolean searchFocused() {
        return this.searchBox.isFocused();
    }

    public record ViewState(double scrollOffset, boolean searchFocused) {}

    public record Results(List<IndexedProduct> matches, String emptyHint) {
        public Results {
            matches = List.copyOf(matches);
            emptyHint = emptyHint == null ? "" : emptyHint;
        }
    }
}
