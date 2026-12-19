package com.github.lutzluca.btrbz.core.ui.kit;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

final class UiKeyedListTest {
    @Test
    void computeDropIndexAdjustsForRemovalBeforeInsertion() {
        Assertions.assertEquals(0, UiKeyedList.computeDropIndex(2, 0, 4));
        Assertions.assertEquals(1, UiKeyedList.computeDropIndex(0, 2, 4));
        Assertions.assertEquals(3, UiKeyedList.computeDropIndex(1, 4, 4));
        Assertions.assertEquals(2, UiKeyedList.computeDropIndex(2, 2, 4));
    }

    @Test
    void autoScrollDistanceScalesNearEdges() {
        Assertions.assertTrue(UiKeyedList.autoScrollDistance(100.0, 100, 100, 1.0f) < 0.0);
        Assertions.assertEquals(0.0, UiKeyedList.autoScrollDistance(150.0, 100, 100, 1.0f), 1e-9);
        Assertions.assertTrue(UiKeyedList.autoScrollDistance(200.0, 100, 100, 1.0f) > 0.0);
        Assertions.assertEquals(0.0, UiKeyedList.autoScrollDistance(200.0, 100, 100, 0.0f), 1e-9);
    }
}
