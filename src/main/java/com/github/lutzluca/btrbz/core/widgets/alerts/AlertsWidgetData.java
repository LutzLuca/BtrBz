package com.github.lutzluca.btrbz.core.widgets.alerts;

import com.github.lutzluca.btrbz.cache.CacheDependencies;
import com.github.lutzluca.btrbz.cache.CacheToken;
import com.github.lutzluca.btrbz.core.alert.AlertManager;
import com.github.lutzluca.btrbz.core.alert.AlertCondition;
import com.github.lutzluca.btrbz.core.alert.AlertCondition.Observation;
import com.github.lutzluca.btrbz.core.alert.AlertType;
import com.github.lutzluca.btrbz.core.widgets.cache.WidgetDataSource;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.utils.GameUtils;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import net.minecraft.network.chat.Component;
import com.github.lutzluca.btrbz.core.ui.PreviewProduct;
import net.minecraft.world.item.ItemStack;

/** Source product text and alert observations, independent of the active theme. */
public final class AlertsWidgetData implements WidgetDataSource<AlertsWidgetData.Snapshot> {
    private final AlertManager manager;
    private final BazaarData data;
    private final Predicate<String> canTradeOnBazaar;
    private final BooleanSupplier remoteBazaarAccess;
    private final CacheDependencies dependencies;

    public AlertsWidgetData(AlertManager manager, BazaarData data) {
        this(manager, data, _ -> true, () -> true, CacheToken.named("alerts.remote-access"));
    }

    public AlertsWidgetData(
        AlertManager manager,
        BazaarData data,
        Predicate<String> canTradeOnBazaar,
        BooleanSupplier remoteBazaarAccess,
        CacheToken... extraDependencies
    ) {
        this.manager = manager;
        this.data = data;
        this.canTradeOnBazaar = Objects.requireNonNull(canTradeOnBazaar, "canTradeOnBazaar");
        this.remoteBazaarAccess = Objects.requireNonNull(remoteBazaarAccess, "remoteBazaarAccess");
        var base = CacheDependencies.of(manager.changes(), data.marketChanges(), data.indexChanges());
        this.dependencies = extraDependencies.length == 0
            ? base
            : base.and(CacheDependencies.of(extraDependencies));
    }

    @Override
    public CacheDependencies cacheDependencies() {
        return this.dependencies;
    }

    @Override
    public boolean sessionSensitive() {
        return false;
    }

    @Override
    public Snapshot snapshot(WidgetSession session) {
        boolean remoteAllowed = this.remoteBazaarAccess.getAsBoolean();
        var entries = this.manager.inbox().reversed().stream().map(event -> {
            var product = this.data.refreshIndexedProduct(event.alert().product);
            boolean canTrade = this.canTradeOnBazaar.test(product.productId());
            return new Entry(event.id(), product.productId(),
                GameUtils.legacyFormattedComponent(product.formattedName()),
                this.data.productStack(product).orElse(ItemStack.EMPTY),
                event.alert().condition, this.manager.currentObservation(event.alert()),
                event.reachedAt(), event.observation(), canTrade);
        }).toList();
        return new Snapshot(entries, remoteAllowed);
    }

    public static Snapshot preview() {
        return new Snapshot(List.of(
            new Entry(UUID.fromString("00000000-0000-0000-0000-000000000001"), "ENCHANTED_DIAMOND",
                PreviewProduct.EnchantedDiamond.nativeName(), PreviewProduct.EnchantedDiamond.stack(),
                new AlertCondition.Price(new AlertType(AlertType.PriceSource.Buy, AlertType.Direction.Below), 1_200),
                Optional.of(new Observation.Price(1_180)), 1_000, new Observation.Price(1_180)),
            new Entry(UUID.fromString("00000000-0000-0000-0000-000000000002"), "BOOSTER_COOKIE",
                PreviewProduct.BoosterCookie.nativeName(), PreviewProduct.BoosterCookie.stack(),
                new AlertCondition.Liquidity(AlertCondition.LiquiditySide.SellOffers, 16, 9_000_000),
                Optional.of(new Observation.Liquidity(24)), 1_000, new Observation.Liquidity(24))));
    }

    public record Snapshot(List<Entry> entries, boolean remoteAccessAvailable) {
        public Snapshot {
            entries = List.copyOf(entries);
        }

        public Snapshot(List<Entry> entries) {
            this(entries, true);
        }
    }

    public record Entry(
        UUID id, String productId, Component nativeName, ItemStack stack,
        AlertCondition condition, Optional<Observation> currentObservation, long reachedAt, Observation observation,
        boolean canTradeOnBazaar
    ) {
        public Entry {
            nativeName = nativeName.copy();
            stack = stack.copy();
        }

        public Entry(
            UUID id,
            String productId,
            Component nativeName,
            ItemStack stack,
            AlertCondition condition,
            Optional<Observation> currentObservation,
            long reachedAt,
            Observation observation
        ) {
            this(id, productId, nativeName, stack, condition, currentObservation, reachedAt, observation, true);
        }

        @Override
        public ItemStack stack() {
            return this.stack.copy();
        }

        @Override
        public Component nativeName() {
            return this.nativeName.copy();
        }
    }
}
