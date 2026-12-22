package com.github.lutzluca.btrbz.core.ui.kit;

import java.util.Arrays;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

final class UiKitSegmentedControlTest {
    @Test
    void managerTabsKeepFullLabelsAtMinimumGuiWidth() {
        int[] labels = {20, 20, 36, 40, 50, 18, 12};
        int available = 320 - 16 - 12 - 40 - 6 - 6 * 2;
        int[] widths = labels.clone();
        UiKitSegmentedControl.fitSegments(widths, available, 8);
        Assertions.assertTrue(Arrays.stream(widths).sum() <= available);
        for (int i = 0; i < labels.length; i++) {
            Assertions.assertTrue(widths[i] >= labels[i]);
        }
    }

    @Test
    void segmentsStayWithinTheControlEvenWhenLabelsNeedTruncation() {
        int[] widths = {40, 20, 60};
        UiKitSegmentedControl.fitSegments(widths, 90, 8);
        Assertions.assertArrayEquals(new int[]{30, 15, 45}, widths);
    }
}
