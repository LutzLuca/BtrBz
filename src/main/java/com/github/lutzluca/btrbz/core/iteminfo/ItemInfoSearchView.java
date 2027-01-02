package com.github.lutzluca.btrbz.core.iteminfo;

import com.github.lutzluca.btrbz.core.ui.ProductSearchRow;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiInsets;
import com.github.lutzluca.btrbz.core.ui.kit.UiLabel;
import com.github.lutzluca.btrbz.core.ui.kit.UiScrollView;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.kit.UiTextBox;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.ProductIdentity;
import com.github.lutzluca.btrbz.data.npc.NpcItemCatalog;
import com.github.lutzluca.btrbz.utils.Utils;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Inline search input and result list for Item Info carrying genuine {@link ItemInfoTarget}
 * identities and rebuilding only when the query or backing index/catalog revisions change.
 */
final class ItemInfoSearchView extends UiFlow {
    private static final int SEARCH_LIMIT = 14;

    private final BazaarData market;
    private final Supplier<NpcItemCatalog> npcCatalog;
    private final LongSupplier npcRevision;
    private final int productWidth;
    private final UiTextBox searchBox;
    private final UiFlow resultRows;
    private final UiScrollView scroller;
    private final Consumer<ItemInfoTarget> select;

    private List<ItemInfoTarget> matches = List.of();
    private String lastQuery = "";
    private long lastIndexRevision = -1L;
    private long lastNpcRevision = -1L;

    ItemInfoSearchView(
        BazaarData market,
        Supplier<NpcItemCatalog> npcCatalog,
        LongSupplier npcRevision,
        int productWidth,
        int resultHeight,
        String query,
        Consumer<String> queryChanged,
        Consumer<ItemInfoTarget> select
    ) {
        super(Axis.VERTICAL, UiSizing.fill(100), UiSizing.content());
        this.market = market;
        this.npcCatalog = npcCatalog;
        this.npcRevision = npcRevision;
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

    void refresh(boolean force) {
        String query = this.searchBox.value();
        long indexRev = this.market.indexChanges().revision();
        long npcRev = this.npcRevision.getAsLong();
        if (!force
            && query.equals(this.lastQuery)
            && indexRev == this.lastIndexRevision
            && npcRev == this.lastNpcRevision) {
            return;
        }
        this.lastQuery = query;
        this.lastIndexRevision = indexRev;
        this.lastNpcRevision = npcRev;

        var next = this.searchTargets(query);
        if (force) {
            this.scroller.restoreScrollOffset(0);
        }
        this.matches = next;
        this.resultRows.clearChildren();
        if (next.isEmpty()) {
            if (!query.isBlank()) {
                this.resultRows.child(new UiLabel(
                    Component.literal("No matching items"),
                    UiTokens.colors().textMuted()).maxWidth(this.productWidth - 24));
            }
            return;
        }
        for (var target : next) {
            String stripped = Utils.stripFormattingCodes(target.displayName());
            boolean duplicate = next.stream()
                .filter(other -> Utils.stripFormattingCodes(other.displayName()).equalsIgnoreCase(stripped))
                .count() > 1;
            Optional<ItemStack> icon = target.bazaarProduct() != null
                ? this.market.productStack(target.bazaarProduct())
                : Optional.ofNullable(target.fallbackStack());
            this.resultRows.child(new ProductSearchRow(
                icon,
                target.displayName(),
                duplicate ? target.skyBlockId() : null,
                this.productWidth - 20,
                () -> this.select.accept(target)));
        }
    }

    private List<ItemInfoTarget> searchTargets(String query) {
        var found = new ArrayList<ItemInfoTarget>();
        var seen = new LinkedHashSet<String>();
        for (var product : this.market.searchIndexedProducts(query, SEARCH_LIMIT)) {
            if (seen.add(product.productId())) {
                found.add(ItemInfoTarget.fromBazaar(ProductIdentity.fromIndex(product)));
            }
        }
        var catalog = this.npcCatalog.get();
        if (catalog != null && !catalog.isEmpty() && found.size() < SEARCH_LIMIT) {
            int remaining = SEARCH_LIMIT - found.size();
            for (var item : catalog.search(query, SEARCH_LIMIT)) {
                if (seen.add(item.id())) {
                    found.add(ItemInfoTarget.fromNpcItem(item, null));
                    if (--remaining <= 0) {
                        break;
                    }
                }
            }
        }
        return List.copyOf(found);
    }

    @Nullable
    ItemInfoTarget selectionFor(KeyEvent event) {
        if (this.searchBox.isFocused()
            && (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER)
            && !this.matches.isEmpty()) {
            return this.matches.getFirst();
        }
        return null;
    }

    void focusSearch() {
        var currentHost = this.host();
        if (currentHost != null) {
            currentHost.focus(this.searchBox);
        }
    }

    ViewState saveViewState() {
        return new ViewState(this.scroller.scrollOffset(), this.searchBox.isFocused());
    }

    void restoreViewState(ViewState state) {
        this.scroller.restoreScrollOffset(state.scrollOffset());
        if (state.searchFocused()) {
            this.focusSearch();
        }
    }

    record ViewState(double scrollOffset, boolean searchFocused) {}
}
