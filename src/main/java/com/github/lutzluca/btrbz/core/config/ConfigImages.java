package com.github.lutzluca.btrbz.core.config;

import com.github.lutzluca.btrbz.BtrBz;
import com.github.lutzluca.btrbz.core.widgets.WidgetId;
import dev.isxander.yacl3.api.OptionDescription;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/** Config-screen images with their native dimensions and widget associations. */
public enum ConfigImages {
    OrderBookHintNativeCompact("order-book-hint-native-compact.png", 756, 412),
    OrderBookHintNativeRemaining("order-book-hint-native-remaining.png", 756, 412),
    OrderBookHintEmbeddedOff("order-book-hint-embedded-off.png", 496, 302),
    OrderBookHintEmbeddedHighlight("order-book-hint-embedded-highlight.png", 496, 302),
    OrderBookHintEmbeddedDetailed("order-book-hint-embedded-detailed.png", 496, 302),
    OrderBookHintTooltipCompact("order-book-hint-tooltip-compact.png", 618, 286),
    OrderBookHintTooltipRemaining("order-book-hint-tooltip-remaining.png", 618, 286),
    ItemInfo("item-info.png", 1272, 912),
    ItemInfoQuote("item-info-quote.png", 764, 148),
    PriceAlert("alert-screen.png", 952, 822),
    ProductContext("product-context.png", 576, 142),
    Bookmarks("bookmarks.png", 456, 272),
    ClaimableOrders("claimable.png", 456, 474),
    FlipHelper("flip-helper.png", 642, 402),
    OrderLimit("order-limit.png", 256, 104),
    OrderNotification("order-notifications.png", 512, 234),
    OrderPresets("order-presets.png", 212, 220),
    OrderProtection("order-protection-blocking.png", 844, 448),
    OrderStatus("order-status-highlight.png", 456, 438),
    OrderTooltip("order-tooltip.png", 522, 406),
    OrderValueOverView("order-value-overview.png", 466, 224),
    ProductInfoPaper("product-info-paper.png", 598, 402),
    ProductInfo("product-info.png", 496, 224),
    ReopenLastOrder("reopen-last-order.png", 660, 402),
    TrackedOrderTooltips("tracked-order-tooltips.png", 858, 288),
    TrackedOrdersBazaar("tracked-orders-bazaar.png", 456, 342),
    TrackedOrdersHud("tracked-orders-hud.png", 456, 322),
    WidgetManagerButton("widget-manager-button.png", 494, 654),
    AlertsWidget("alerts-widget.png", 336, 144),
    OrderBookPrice("order-book-price.png", 496, 302),
    NotificationNoQueue("notification-no-queue.png", 512, 212),
    NotificationItems("notification-items.png", 512, 212),
    NotificationPrice("notification-price.png", 512, 256),
    NotificationGrouped("notification-grouped.png", 512, 234),
    NotificationMatchedItem("notification-matched-item.png", 512, 234),
    NotificationUndercutItem("notification-undercut-item.png", 512, 234),
    NotificationMatchedNone("notification-matched-none.png", 512, 234),
    NotificationUndercutNone("notification-undercut-none.png", 512, 212);

    private final String fileName;
    private final Identifier identifier;
    private final int width;
    private final int height;

    ConfigImages(String fileName, int width, int height) {
        this.fileName = fileName;
        this.identifier = Identifier.fromNamespaceAndPath(
            BtrBz.MOD_ID,
            "textures/gui/config/" + fileName);
        this.width = width;
        this.height = height;
    }

    String fileName() {
        return this.fileName;
    }

    int width() {
        return this.width;
    }

    int height() {
        return this.height;
    }

    public OptionDescription description(Component text) {
        return OptionDescription.createBuilder()
            .text(text)
            .image(this.identifier, this.width, this.height)
            .build();
    }

    public static @Nullable ConfigImages forWidget(WidgetId id) {
        return switch (id.toString()) {
            case "btrbz:bazaar_orders" -> ConfigImages.TrackedOrdersHud;
            case "btrbz:tracked_orders_list" -> ConfigImages.TrackedOrdersBazaar;
            case "btrbz:order_value" -> ConfigImages.OrderValueOverView;
            case "btrbz:order_book_price" -> ConfigImages.OrderBookPrice;
            case "btrbz:bookmarks" -> ConfigImages.Bookmarks;
            case "btrbz:order_presets" -> ConfigImages.OrderPresets;
            case "btrbz:order_limit" -> ConfigImages.OrderLimit;
            case "btrbz:product_context" -> ConfigImages.ProductContext;
            case "btrbz:alerts" -> ConfigImages.AlertsWidget;
            default -> null;
        };
    }
}
