package com.github.lutzluca.btrbz.core.widgets.session;

import com.github.lutzluca.btrbz.core.widgets.orderbook.OrderBookWidgetData;
import com.github.lutzluca.btrbz.core.widgets.data.BazaarWidgetViewData.OrderSide;
import com.github.lutzluca.btrbz.data.OrderModels.OrderType;
import com.github.lutzluca.btrbz.data.ProductIdentity;
import com.github.lutzluca.btrbz.screen.ScreenTracker.BazaarMenuType;
import java.util.Optional;
import net.minecraft.network.chat.Component;

/** Deterministic semantic contexts used only by widget-owned preview fixtures. */
public final class WidgetPreviewSessions {
    private WidgetPreviewSessions() {}

    public static WidgetSession hud() {
        return session(true, false, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    }

    public static WidgetSession container(BazaarMenuType menu) {
        return session(false, false, Optional.of(menu), Optional.empty(), Optional.empty(), Optional.empty());
    }

    public static WidgetSession quantitySign() {
        return session(false, true, Optional.empty(), Optional.of(BazaarMenuType.BuyOrderSetupVolume),
            Optional.empty(), Optional.empty());
    }

    public static WidgetSession priceSign() {
        var product = new WidgetProductContext(
            ProductIdentity.fromName("Booster Cookie"), Component.literal("Booster Cookie"), Optional.empty());
        return session(false, true, Optional.empty(), Optional.empty(),
            Optional.of(product), Optional.of(OrderType.Sell));
    }

    public static WidgetSession sign(OrderBookWidgetData.Snapshot data) {
        return session(false, true, Optional.empty(), Optional.empty(), product(data),
            Optional.of(data.appropriateSide().orElseThrow() == OrderSide.Buy
                ? OrderType.Buy : OrderType.Sell));
    }

    private static Optional<WidgetProductContext> product(OrderBookWidgetData.Snapshot data) {
        return Optional.of(new WidgetProductContext(
            ProductIdentity.fromName(data.itemName()), data.nativeName(), data.itemStack()));
    }

    private static WidgetSession session(
        boolean hud,
        boolean sign,
        Optional<BazaarMenuType> menu,
        Optional<BazaarMenuType> previous,
        Optional<WidgetProductContext> product,
        Optional<OrderType> side
    ) {
        return new WidgetSession(1, hud, sign, menu, previous, product, side, 1);
    }
}
