package com.github.lutzluca.btrbz.core.alert;

import com.github.lutzluca.btrbz.core.alert.AlertType.Direction;
import com.github.lutzluca.btrbz.core.alert.AlertType.PriceSource;
import com.github.lutzluca.btrbz.data.IndexedProduct;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import java.util.List;
import java.util.HashMap;
import java.util.Optional;
import net.minecraft.network.chat.Style;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class AlertNoticeTest {

    @Test
    void describesTheSavedConditionAndCapturedObservation() {
        var product = new IndexedProduct("ENCHANTED_DIAMOND", "§aEnchanted Diamond");
        var cases = List.of(
            new NoticeCase("sell-price target",
                new AlertCondition.Price(new AlertType(PriceSource.Sell, Direction.Above), 1_000),
                new AlertCondition.Observation.Price(1_012.5), "Price target reached",
                "Instant sell ≥ 1,000 coins", "Triggered at 1,012.5 coins"),
            new NoticeCase("buy-order liquidity",
                new AlertCondition.Liquidity(AlertCondition.LiquiditySide.BuyOrders, 12, 12.0),
                new AlertCondition.Observation.Liquidity(180), "Liquidity target reached",
                "Instant sell 12 items at ≥ 12 coins", "Triggered with 180 items available"),
            new NoticeCase("sell-offer liquidity",
                new AlertCondition.Liquidity(AlertCondition.LiquiditySide.SellOffers, 12, 12.0),
                new AlertCondition.Observation.Liquidity(180), "Liquidity target reached",
                "Instant buy 12 items at ≤ 12 coins", "Triggered with 180 items available"));

        for (var example : cases) {
            var alert = new Alert(UUID.randomUUID(), new AlertDefinition(1_000L, product, example.condition()),
                AlertLifecycle.Once);
            var notice = AlertNotice.from(new ReachedAlert(alert, 2_000L, example.observation()), product);

            Assertions.assertEquals("§aEnchanted Diamond", notice.formattedProductName(), example.description());
            Assertions.assertEquals(example.title(), notice.title(), example.description());
            Assertions.assertEquals(example.conditionText(), notice.condition().getString(), example.description());
            Assertions.assertEquals(example.observationText(), notice.observation().getString(), example.description());
        }
    }

    @Test
    void instantActionsUseTradeColorsAndConditionsUsePrimaryText() {
        var sell = AlertNotice.conditionText(new AlertCondition.Liquidity(
            AlertCondition.LiquiditySide.BuyOrders, 12, 12.0));
        var buy = AlertNotice.conditionText(new AlertCondition.Liquidity(
            AlertCondition.LiquiditySide.SellOffers, 12, 12.0));
        var colors = new HashMap<String, Integer>();
        var buyPrice = AlertNotice.conditionText(new AlertCondition.Price(
            new AlertType(PriceSource.Buy, Direction.Below), 12.0));
        var sellPrice = AlertNotice.conditionText(new AlertCondition.Price(
            new AlertType(PriceSource.Sell, Direction.Above), 12.0));
        for (var text : List.of(sell, buy, buyPrice, sellPrice)) {
            text.visit((style, value) -> {
                if (style.getColor() != null) {
                    colors.put(value, style.getColor().getValue());
                }
                return Optional.empty();
            }, Style.EMPTY);
        }
        Assertions.assertEquals(UiStyles.palette().sell() & 0xFFFFFF, colors.get("Instant sell "));
        Assertions.assertEquals(UiStyles.palette().buy() & 0xFFFFFF, colors.get("Instant buy "));
        Assertions.assertEquals(UiStyles.palette().textPrimary() & 0xFFFFFF, colors.get("Instant buy"));
        Assertions.assertEquals(UiStyles.palette().textPrimary() & 0xFFFFFF, colors.get("Instant sell"));
        Assertions.assertEquals(UiStyles.palette().money() & 0xFFFFFF, colors.get("12 coins"));
    }

    private record NoticeCase(
        String description, AlertCondition condition, AlertCondition.Observation observation,
        String title, String conditionText, String observationText
    ) {}
}
