package com.github.lutzluca.btrbz.core.ui;

import com.github.lutzluca.btrbz.compat.mc.GuiCompat.MaskBatch;
import com.github.lutzluca.btrbz.core.appearance.UiColor;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class GuiCompatMaskBatchTest {

    @Test
    void mergesHorizontalRunsAndComputesTightBounds() {
        var batch = MaskBatch.fromMask(new String[]{
            ".......",
            ".##.##.",
            "..###..",
            ".......",
        });

        Assertions.assertFalse(batch.isEmpty());
        Assertions.assertEquals(3, batch.count());
        Assertions.assertEquals(1, batch.minX());
        Assertions.assertEquals(1, batch.minY());
        Assertions.assertEquals(6, batch.maxX());
        Assertions.assertEquals(3, batch.maxY());
        Assertions.assertArrayEquals(
            new int[]{
                1, 1, 3, 2,
                4, 1, 6, 2,
                2, 2, 5, 3
            },
            batch.copyCoords());
    }

    @Test
    void emptyMaskProducesEmptyBatch() {
        var blank = MaskBatch.fromMask(new String[]{"...", "..."});
        Assertions.assertTrue(blank.isEmpty());
        Assertions.assertEquals(0, blank.count());
        Assertions.assertSame(MaskBatch.EMPTY, blank);
        Assertions.assertSame(MaskBatch.EMPTY, MaskBatch.fromMask(new String[0]));
    }

    @Test
    void cachesStaticUiStylesAcrossRepeatedLookups() {
        Assertions.assertSame(UiStyles.primary(), UiStyles.primary());
        Assertions.assertSame(UiStyles.primary(), UiStyles.quantity());
        Assertions.assertSame(UiStyles.label(), UiStyles.label());
        Assertions.assertSame(UiStyles.muted(), UiStyles.muted());
        Assertions.assertSame(UiStyles.heading(), UiStyles.heading());
        Assertions.assertSame(UiStyles.heading(), UiStyles.key());
        Assertions.assertSame(UiStyles.action(), UiStyles.action());
        Assertions.assertSame(UiStyles.action(), UiStyles.modLabel());
        Assertions.assertSame(UiStyles.modPrefix(), UiStyles.modPrefix());
        Assertions.assertEquals(0xFFAA00, UiStyles.modPrefix().getColor().getValue());
        Assertions.assertSame(UiStyles.money(), UiStyles.money());
        for (var role : UiColor.values()) {
            Assertions.assertSame(UiStyles.color(role), UiStyles.color(role), role.name());
            Assertions.assertEquals(UiStyles.color(UiStyles.argb(role)), UiStyles.color(role), role.name());
        }
    }
}
