package com.github.lutzluca.btrbz.core.trackedorders;

import com.github.lutzluca.btrbz.core.trackedorders.OrderManagerConfig.Action;
import com.github.lutzluca.btrbz.core.trackedorders.TrackedOrderStatusEvaluator.BucketState;
import com.github.lutzluca.btrbz.core.trackedorders.TrackedOrderStatusEvaluator.GroupKey;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.IndexedProduct;
import com.github.lutzluca.btrbz.data.OrderModels.OrderType;
import com.github.lutzluca.btrbz.data.OrderModels.TrackedOrder;
import com.github.lutzluca.btrbz.data.ProductIdentity;
import com.github.lutzluca.btrbz.utils.Notifier;
import com.github.lutzluca.btrbz.utils.SoundUtil;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.sounds.SoundEvents;

final class TrackedOrderNotifications {

    private TrackedOrderNotifications() {}

    static void notifyTransition(
        GroupKey key,
        List<TrackedOrder> orders,
        BucketState prev,
        BucketState curr,
        BazaarData bazaarData,
        OrderManagerConfig cfg
    ) {
        notifyTransition(key, orders, prev, curr, bazaarData, cfg, true);
    }

    static void notifyTransition(
        GroupKey key,
        List<TrackedOrder> orders,
        BucketState prev,
        BucketState curr,
        BazaarData bazaarData,
        OrderManagerConfig cfg,
        boolean allowRemoteAccess
    ) {
        if (orders.isEmpty() || curr instanceof BucketState.Unknown) {
            return;
        }

        if (cfg.groupOrders && orders.size() > 1) {
            notifyGroup(key, orders, prev, curr, bazaarData, cfg, allowRemoteAccess);
            return;
        }

        for (var order : orders) {
            notifySingle(order, prev, curr, bazaarData, cfg, allowRemoteAccess);
        }
    }

    private static void notifySingle(
        TrackedOrder order,
        BucketState prev,
        BucketState curr,
        BazaarData bazaarData,
        OrderManagerConfig cfg,
        boolean allowRemoteAccess
    ) {
        var productName = productNameComponent(order.product, bazaarData);
        boolean includePrice = cfg.includePricePerUnit || curr instanceof BucketState.SelfUndercut;
        Double pricePerUnit = includePrice ? order.pricePerUnit : null;

        var msg = buildMessage(
            order.type,
            1,
            order.volume,
            productName,
            pricePerUnit,
            prev,
            curr,
            cfg);
        if (allowRemoteAccess) {
            appendGotoIfConfigured(msg, curr, order.productName, cfg);
        }
        Notifier.notifyPlayer(msg);
    }

    private static void notifyGroup(
        GroupKey key,
        List<TrackedOrder> orders,
        BucketState prev,
        BucketState curr,
        BazaarData bazaarData,
        OrderManagerConfig cfg,
        boolean allowRemoteAccess
    ) {
        int groupSize = orders.size();
        int totalVolume = orders.stream().mapToInt(order -> order.volume).sum();
        var productName = productNameComponent(key.product(), bazaarData);
        boolean includePrice = cfg.includePricePerUnit || curr instanceof BucketState.SelfUndercut;
        Double pricePerUnit = includePrice ? key.pricePerUnit() : null;

        var msg = buildMessage(
            key.type(),
            groupSize,
            totalVolume,
            productName,
            pricePerUnit,
            prev,
            curr,
            cfg);
        if (allowRemoteAccess) {
            appendGotoIfConfigured(msg, curr, key.productName(), cfg);
        }
        Notifier.notifyPlayer(msg);
    }

    private static MutableComponent buildMessage(
        OrderType type,
        int orderCount,
        int totalVolume,
        Component productName,
        Double pricePerUnit,
        BucketState prev,
        BucketState curr,
        OrderManagerConfig cfg
    ) {
        boolean plural = orderCount > 1;
        Component statusPart = switch (curr) {
            case BucketState.Top _ -> {
                SoundUtil.playSoundIf(cfg.soundBest, SoundEvents.NOTE_BLOCK_CHIME, 0.5f, 1);
                yield TrackedOrderMessages.topStatus(!(prev instanceof BucketState.Unknown), plural);
            }
            case BucketState.Matched _ -> {
                SoundUtil.playSoundIf(cfg.soundMatched, SoundEvents.NOTE_BLOCK_CHIME, 0.5f, 1);
                yield TrackedOrderMessages.matchedStatus(plural);
            }
            case BucketState.Undercut undercut -> {
                SoundUtil.playSoundIf(cfg.soundUndercut, SoundEvents.EXPERIENCE_ORB_PICKUP, 0.5f, 2);
                yield TrackedOrderMessages.undercutStatus(undercut.undercutAmount(), plural);
            }
            case BucketState.SelfUndercut selfUndercut -> TrackedOrderMessages.selfUndercutStatus(
                selfUndercut.bestOwnPrice(),
                plural);
            case BucketState.Unknown _ -> throw new IllegalArgumentException("Unreachable status: " + curr);
        };

        MutableComponent msg = plural
            ? TrackedOrderMessages.group(type, orderCount, totalVolume, productName, pricePerUnit, statusPart)
            : TrackedOrderMessages.single(type, totalVolume, productName, pricePerUnit, statusPart);

        if (cfg.showQueueInfo) {
            switch (curr) {
                case BucketState.Matched matched -> {
                    if (!(prev instanceof BucketState.Top)) {
                        TrackedOrderMessages.appendQueueInfo(
                            msg,
                            matched.externalOrders(),
                            matched.externalItems(),
                            cfg.queueDisplayMode);
                    }
                }
                case BucketState.Undercut undercut -> TrackedOrderMessages.appendQueueInfo(
                    msg,
                    undercut.ordersAhead(),
                    undercut.itemsAhead(),
                    cfg.queueDisplayMode);
                case BucketState.Top _,BucketState.SelfUndercut _,BucketState.Unknown _ -> {
                }
            }
        }

        return msg;
    }

    static void appendGotoIfConfigured(
        MutableComponent msg,
        BucketState curr,
        String productName,
        OrderManagerConfig cfg
    ) {
        if (curr instanceof BucketState.Matched && cfg.gotoOnMatched != Action.None) {
            TrackedOrderMessages.appendGotoAction(msg, cfg.gotoOnMatched, productName);
        }
        if ((curr instanceof BucketState.Undercut || curr instanceof BucketState.SelfUndercut)
            && cfg.gotoOnUndercut != Action.None) {
            TrackedOrderMessages.appendGotoAction(msg, cfg.gotoOnUndercut, productName);
        }
    }

    private static MutableComponent productNameComponent(
        ProductIdentity product,
        BazaarData bazaarData
    ) {
        return bazaarData
            .resolveIndexedProduct(product)
            .<MutableComponent>map(ref -> productNameComponent(ref, bazaarData))
            .orElseGet(() -> UiStyles.productName(product.visualName()).copy());
    }

    private static MutableComponent productNameComponent(
        IndexedProduct product,
        BazaarData bazaarData
    ) {
        var refreshed = bazaarData.refreshIndexedProduct(product);
        return UiStyles.productName(refreshed.formattedName()).copy();
    }
}
