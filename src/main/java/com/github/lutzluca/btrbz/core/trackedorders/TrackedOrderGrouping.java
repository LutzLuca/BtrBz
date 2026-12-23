package com.github.lutzluca.btrbz.core.trackedorders;

import com.github.lutzluca.btrbz.data.OrderModels.OrderInfo;
import com.github.lutzluca.btrbz.data.OrderModels.OrderType;
import com.github.lutzluca.btrbz.data.OrderModels.TrackedOrder;
import com.github.lutzluca.btrbz.data.ProductIdentity;
import com.github.lutzluca.btrbz.utils.Utils;

final class TrackedOrderGrouping {

    private TrackedOrderGrouping() {}

    sealed interface ProductGroupKey permits MarketProductKey, NameProductKey {}

    record MarketProductKey(String productId) implements ProductGroupKey {}

    record NameProductKey(String normalizedName) implements ProductGroupKey {}

    record GroupMatchKey(ProductGroupKey product, OrderType type, double pricePerUnit) {

        static GroupMatchKey from(TrackedOrder order) {
            return new GroupMatchKey(
                productKey(order.product, order.uiProductName),
                order.type,
                order.pricePerUnit);
        }

        SideKey sideKey() {
            return new SideKey(this.product, this.type);
        }
    }

    record SideKey(ProductGroupKey product, OrderType type) {

        static SideKey from(TrackedOrder order) {
            return new SideKey(
                productKey(order.product, order.uiProductName),
                order.type);
        }
    }

    record OrderShapeKey(OrderType type, int volume, double pricePerUnit) {

        static OrderShapeKey from(TrackedOrder order) {
            return new OrderShapeKey(order.type, order.volume, order.pricePerUnit);
        }

        static OrderShapeKey from(OrderInfo info) {
            return new OrderShapeKey(info.type(), info.volume(), info.pricePerUnit());
        }
    }

    static ProductGroupKey productKey(ProductIdentity product, String fallbackName) {
        return product
            .bazaarProductId()
            .<ProductGroupKey>map(MarketProductKey::new)
            .orElseGet(() -> new NameProductKey(Utils.normalizeDisplayName(fallbackName)));
    }
}
