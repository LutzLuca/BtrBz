package com.github.lutzluca.btrbz.core.alert;

import com.github.lutzluca.btrbz.core.alert.AlertCondition.Kind;

import com.github.lutzluca.btrbz.core.alert.AlertType.PriceSource;
import com.github.lutzluca.btrbz.core.alert.AlertType.Direction;
import com.github.lutzluca.btrbz.data.IndexedProduct;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class AlertEditorStateTest {
    private static final IndexedProduct DIAMOND = new IndexedProduct("DIAMOND", "§bDiamond");
    private static final IndexedProduct GOLD = new IndexedProduct("GOLD", "§6Gold");

    @Test
    void selectionClosesSearchAndCancelChangePreservesTheDraft() {
        var editor = new AlertEditorState();
        editor.query("dimond");
        editor.select(DIAMOND);
        editor.expression("buy * 1.1");
        Assertions.assertFalse(editor.searching());
        Assertions.assertTrue(editor.hasSelection());
        Assertions.assertEquals("", editor.query());

        editor.beginSearch();
        editor.query("gold");
        Assertions.assertFalse(editor.hasSelection());
        editor.cancelSearch();
        Assertions.assertTrue(editor.hasSelection());
        Assertions.assertEquals(DIAMOND, editor.product());
        Assertions.assertEquals("buy * 1.1", editor.expression());
    }

    @Test
    void changingProductsClearsOldThresholdButKeepsChosenTrigger() {
        var editor = new AlertEditorState();
        var id = UUID.randomUUID();
        editor.edit(id, DIAMOND, new AlertCondition.Price(new AlertType(PriceSource.Sell, Direction.Above), 1_000));
        editor.beginSearch();
        editor.select(GOLD);
        Assertions.assertEquals("", editor.expression());
        Assertions.assertEquals(id, editor.editingId());
        Assertions.assertEquals(PriceSource.Sell, editor.source());
        Assertions.assertEquals(Direction.Above, editor.direction());
    }

    @Test
    void metadataRefreshAndReselectingSameIdentityDoNotReplaceExpression() {
        var editor = new AlertEditorState();
        editor.select(DIAMOND);
        editor.expression("sell - 0.04");
        var refreshed = new IndexedProduct("DIAMOND", "§aDiamond");
        editor.refreshProduct(refreshed);
        Assertions.assertEquals(refreshed, editor.product());
        Assertions.assertEquals("sell - 0.04", editor.expression());
        editor.beginSearch();
        editor.select(refreshed);
        Assertions.assertEquals("sell - 0.04", editor.expression());
    }

    @Test
    void editingUsesOneDecimalAndNewAlertClearsIdentity() {
        var editor = new AlertEditorState();
        editor.edit(UUID.randomUUID(), DIAMOND,
            new AlertCondition.Price(new AlertType(PriceSource.Buy, Direction.Below), 8323.0000001));
        Assertions.assertEquals("8,323", editor.expression());
        Assertions.assertEquals(8323.0,
            ((AlertCondition.Price) editor.resolve(null, 1_000L).orElseThrow().condition()).price());
        Assertions.assertEquals(PriceSource.Buy, editor.source());
        Assertions.assertFalse(editor.searching());
        editor.reset();
        Assertions.assertNull(editor.editingId());
        Assertions.assertNull(editor.product());
        Assertions.assertTrue(editor.searching());
        Assertions.assertEquals("", editor.expression());
    }

    @Test
    void modeSwitchRetainsTheEditedAlertAndItsProduct() {
        var editor = new AlertEditorState();
        var id = UUID.randomUUID();
        editor.edit(id, DIAMOND,
            new AlertCondition.Price(new AlertType(PriceSource.Buy, Direction.Below), 1_000));

        editor.mode(Kind.Liquidity);

        Assertions.assertEquals(DIAMOND, editor.product());
        Assertions.assertEquals(id, editor.editingId());
        Assertions.assertEquals(Kind.Liquidity, editor.mode());
        Assertions.assertEquals(AlertCondition.LiquiditySide.SellOffers, editor.liquiditySide());
        editor.quantity("1200");
        editor.lifecycle(AlertLifecycle.Repeat);
        editor.liquiditySide(AlertCondition.LiquiditySide.BuyOrders);
        editor.mode(Kind.Price);
        Assertions.assertEquals(PriceSource.Sell, editor.source());
        Assertions.assertEquals("1200", editor.quantity());
        Assertions.assertEquals("1,000", editor.expression());
        Assertions.assertEquals(AlertLifecycle.Repeat, editor.lifecycle());
        Assertions.assertEquals(id, editor.editingId());
    }

    @Test
    void quantityFormattingKeepsInvalidInputVisibleAndUpdatesTheDraft() {
        var editor = new AlertEditorState();
        editor.select(DIAMOND);
        editor.mode(Kind.Liquidity);
        editor.expression("1000");
        editor.quantity("+1250");
        Assertions.assertEquals("+1250", editor.formatQuantity());
        Assertions.assertTrue(editor.resolve(null, 1_000L).isErr());

        editor.quantity("1250");
        Assertions.assertEquals("1,250", editor.formatQuantity());
        Assertions.assertEquals("1,250", editor.quantity());
        Assertions.assertTrue(editor.resolve(null, 1_000L).isOk());
    }

    @Test
    void liquidityDraftAcceptsLongQuantityAndRejectsOverflow() {
        var editor = new AlertEditorState();
        editor.select(DIAMOND);
        editor.mode(Kind.Liquidity);
        editor.quantity(Long.toString(Long.MAX_VALUE));
        editor.expression("1,000");

        var resolved = editor.resolve(null, 1_000L);
        Assertions.assertTrue(resolved.isOk());
        Assertions.assertEquals(Long.MAX_VALUE,
            ((AlertCondition.Liquidity) resolved.orElseThrow().condition()).quantity());

        editor.quantity("9223372036854775808");
        Assertions.assertTrue(editor.resolve(null, 1_000L).isErr());
        editor.quantity("1,200");
        Assertions.assertEquals(1_200,
            ((AlertCondition.Liquidity) editor.resolve(null, 1_000L).orElseThrow().condition()).quantity());
    }
}
