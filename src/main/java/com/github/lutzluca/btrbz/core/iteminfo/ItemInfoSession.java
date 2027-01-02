package com.github.lutzluca.btrbz.core.iteminfo;

import com.github.lutzluca.btrbz.core.runtime.ProfileMode;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.BazaarData.MarketSnapshot;
import com.github.lutzluca.btrbz.data.LiveProductSnapshot;
import com.github.lutzluca.btrbz.data.ProductIdentity;
import com.github.lutzluca.btrbz.data.coflnet.CoflnetHistoryClient;
import com.github.lutzluca.btrbz.data.coflnet.CoflnetRequest;
import com.github.lutzluca.btrbz.data.coflnet.HistoryQuery;
import com.github.lutzluca.btrbz.data.coflnet.HistoryResponse;
import java.time.Clock;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletionException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * Owns one logical Item Info opening across screen resizes and tab switches.
 *
 * <p>Live market data updates through {@link BazaarData}; Coflnet history is fetched lazily
 * only when the History tab is visible for an accessible Bazaar product.
 */
public final class ItemInfoSession implements AutoCloseable {
    private final BazaarData market;
    private final @Nullable CoflnetHistoryClient client;
    private final BooleanSupplier current;
    private final Supplier<ProfileMode> profileMode;
    private final Consumer<Runnable> dispatch;
    private final Clock clock;
    private final Consumer<MarketSnapshot> marketListener = this::marketChanged;

    private @Nullable ItemInfoTarget target;
    private Optional<LiveProductSnapshot> live = Optional.empty();
    private HistoryRange range;
    private HistoryQuery query;
    private boolean historyVisible;
    private boolean closed;
    private long revision;
    private Runnable changed = () -> {};

    private @Nullable HistoryResponse historyValue;
    private @Nullable HistoryQuery historyValueQuery;
    private boolean historyUpdating;
    private @Nullable Throwable historyFailure;
    private @Nullable CoflnetRequest<HistoryResponse> activeRequest;
    private @Nullable HistoryQuery requestQuery;
    private long requestTicket;

    public ItemInfoSession(
        BazaarData market,
        @Nullable CoflnetHistoryClient client,
        BooleanSupplier current,
        Consumer<Runnable> dispatch,
        Clock clock,
        HistoryRange initialRange
    ) {
        this(market, client, current, () -> ProfileMode.Normal, dispatch, clock, initialRange);
    }

    public ItemInfoSession(
        BazaarData market,
        @Nullable CoflnetHistoryClient client,
        BooleanSupplier current,
        Supplier<ProfileMode> profileMode,
        Consumer<Runnable> dispatch,
        Clock clock,
        HistoryRange initialRange
    ) {
        this.market = Objects.requireNonNull(market, "market");
        this.client = client;
        this.current = Objects.requireNonNull(current, "current");
        this.profileMode = Objects.requireNonNull(profileMode, "profileMode");
        this.dispatch = Objects.requireNonNull(dispatch, "dispatch");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.range = initialRange == null ? HistoryRange.Week : initialRange;
        this.query = this.range.query(this.clock.instant());
        this.market.addListener(this.marketListener);
    }

    /** Creates an offline preview session pre-populated with static market and history data. */
    public static ItemInfoSession preview(
        BazaarData market,
        ProductIdentity product,
        Optional<LiveProductSnapshot> live,
        HistoryRange range,
        HistoryQuery query,
        @Nullable HistoryResponse history,
        boolean updating,
        @Nullable Throwable failure
    ) {
        var session = new ItemInfoSession(market, null, () -> true, Runnable::run, Clock.systemUTC(), range);
        session.target = ItemInfoTarget.fromBazaar(product);
        session.live = live;
        session.query = query;
        session.historyValue = history;
        session.historyValueQuery = history == null ? null : query;
        session.historyUpdating = updating;
        session.historyFailure = failure;
        return session;
    }

    public void onChanged(Runnable changed) {
        this.changed = Objects.requireNonNull(changed, "changed");
    }

    public boolean isCurrent() {
        return !this.closed && this.current.getAsBoolean();
    }

    public boolean bazaarAllowedForTarget() {
        if (this.target == null || !this.target.isBazaarProduct()) {
            return false;
        }
        var id = this.target.bazaarProduct().bazaarProductId().orElse(null);
        return this.profileMode.get().canTradeOnBazaar(id);
    }

    public boolean sellAllowedForTarget() {
        if (this.target == null || !this.target.isBazaarProduct()) {
            return false;
        }
        var id = this.target.bazaarProduct().bazaarProductId().orElse(null);
        return this.profileMode.get().canSellOnBazaar(id);
    }

    /** Re-evaluates Bazaar visibility after a profile mode change while the screen stays open. */
    public void refreshAccess() {
        if (!this.isCurrent()) {
            return;
        }
        if (!this.bazaarAllowedForTarget()) {
            this.live = Optional.empty();
            this.resetHistory();
        } else if (this.target != null && this.target.bazaarProduct() != null) {
            this.live = this.market.liveProduct(this.target.bazaarProduct());
            this.requestHistoryIfNeeded(false);
        }
        this.emit();
    }

    public Data data() {
        return new Data(
            this.target,
            this.live,
            this.range,
            this.query,
            new HistoryState(this.historyValue, this.historyValueQuery, this.historyUpdating, this.historyFailure),
            this.revision);
    }

    public void select(ProductIdentity selected) {
        this.selectTarget(ItemInfoTarget.fromBazaar(selected));
    }

    public void selectTarget(ItemInfoTarget selected) {
        if (!this.isCurrent()) {
            return;
        }
        boolean same = this.target != null && this.target.sameTarget(selected);
        this.target = selected;
        if (!same) {
            this.resetHistory();
            this.query = this.range.query(this.clock.instant());
        }
        this.live = this.bazaarAllowedForTarget() && selected.bazaarProduct() != null
            ? this.market.liveProduct(selected.bazaarProduct())
            : Optional.empty();
        this.requestHistoryIfNeeded(false);
        this.emit();
    }

    public void range(HistoryRange next) {
        if (!this.isCurrent() || next == null) {
            return;
        }
        if (this.range == next && this.historyValue != null) {
            return;
        }
        this.range = next;
        this.query = next.query(this.clock.instant());
        this.resetHistory();
        this.requestHistoryIfNeeded(false);
        this.emit();
    }

    public void historyVisible(boolean visible) {
        if (!this.isCurrent() || this.historyVisible == visible) {
            return;
        }
        this.historyVisible = visible;
        if (visible) {
            if (this.historyValue == null) {
                this.query = this.range.query(this.clock.instant());
            }
            this.requestHistoryIfNeeded(false);
        } else {
            this.cancelRequest();
        }
        this.emit();
    }

    public void refreshHistory() {
        if (!this.isCurrent() || !this.historyVisible) {
            return;
        }
        this.query = this.range.query(this.clock.instant());
        this.requestHistoryIfNeeded(true);
    }

    private void requestHistoryIfNeeded(boolean refresh) {
        var bazaarProduct = this.target == null ? null : this.target.bazaarProduct();
        if (!this.isCurrent()
            || !this.historyVisible
            || !this.bazaarAllowedForTarget()
            || this.client == null
            || bazaarProduct == null
            || bazaarProduct.bazaarProductId().isEmpty()) {
            return;
        }
        var targetQuery = this.query;
        if (!refresh && this.historyValue != null && targetQuery.equals(this.historyValueQuery)) {
            return;
        }
        if (this.historyUpdating) {
            if (!refresh && targetQuery.equals(this.requestQuery)) {
                return;
            }
            this.cancelRequest();
        }

        String productId = bazaarProduct.bazaarProductId().orElseThrow();
        long ticket = ++this.requestTicket;
        this.requestQuery = targetQuery;
        this.historyUpdating = true;
        this.historyFailure = null;

        CoflnetRequest<HistoryResponse> request;
        try {
            request = this.client.history(productId, targetQuery, refresh);
        } catch (RuntimeException err) {
            this.historyUpdating = false;
            this.requestQuery = null;
            this.historyFailure = err;
            this.emit();
            return;
        }

        this.activeRequest = request;
        request.completion().whenComplete((value, failure) -> this.dispatch.accept(() -> {
            request.close();
            if (!this.isCurrent() || this.requestTicket != ticket || this.activeRequest != request) {
                return;
            }
            this.activeRequest = null;
            this.requestQuery = null;
            this.historyUpdating = false;
            if (failure == null) {
                this.historyValue = value;
                this.historyValueQuery = targetQuery;
                this.historyFailure = null;
            } else {
                this.historyFailure = failure instanceof CompletionException && failure.getCause() != null
                    ? failure.getCause()
                    : failure;
            }
            this.emit();
        }));
        this.emit();
    }

    private void cancelRequest() {
        this.requestTicket++;
        if (this.activeRequest != null) {
            this.activeRequest.close();
            this.activeRequest = null;
        }
        this.historyUpdating = false;
        this.requestQuery = null;
    }

    private void resetHistory() {
        this.cancelRequest();
        this.historyValue = null;
        this.historyValueQuery = null;
        this.historyFailure = null;
    }

    private void marketChanged(MarketSnapshot snapshot) {
        if (this.isCurrent() && this.client != null) {
            var bazaarProduct = this.target == null ? null : this.target.bazaarProduct();
            this.live = this.bazaarAllowedForTarget() && bazaarProduct != null
                ? snapshot.liveProduct(bazaarProduct)
                : Optional.empty();
            this.emit();
        }
    }

    private void emit() {
        if (this.isCurrent()) {
            this.revision++;
            this.changed.run();
        }
    }

    @Override
    public void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        this.market.removeListener(this.marketListener);
        this.resetHistory();
        this.live = Optional.empty();
        this.changed = () -> {};
    }

    public record HistoryState(
        @Nullable HistoryResponse value,
        @Nullable HistoryQuery query,
        boolean updating,
        @Nullable Throwable failure
    ) {}

    public record Data(
        @Nullable ItemInfoTarget target,
        Optional<LiveProductSnapshot> live,
        HistoryRange range,
        HistoryQuery query,
        HistoryState history,
        long revision
    ) {
        public @Nullable ProductIdentity product() {
            return this.target == null ? null : this.target.bazaarProduct();
        }
    }
}
