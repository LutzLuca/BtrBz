package com.github.lutzluca.btrbz.core.ui.kit;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class TooltipDelayStateTest {
    @Test
    void requiresContinuousHoverOverTheSameTarget() {
        var state = new TooltipDelayState<Object>(200);
        var first = new Object();
        var second = new Object();

        Assertions.assertFalse(state.ready(first, 1_000_000_000L));
        Assertions.assertFalse(state.ready(first, 1_199_999_999L));
        Assertions.assertTrue(state.ready(first, 1_200_000_000L));
        Assertions.assertFalse(state.ready(second, 1_300_000_000L));
        Assertions.assertTrue(state.ready(second, 1_500_000_000L));
    }

    @Test
    void leavingAComponentRestartsItsDelay() {
        var state = new TooltipDelayState<Object>(200);
        var target = new Object();

        state.ready(target, 0);
        Assertions.assertFalse(state.ready(null, 300_000_000L));
        Assertions.assertFalse(state.ready(target, 400_000_000L));
    }

    @Test
    void explicitResetRestartsTheDelayForTheSameTarget() {
        var state = new TooltipDelayState<Object>(200);
        var target = new Object();

        Assertions.assertFalse(state.ready(target, 1_000_000_000L));
        Assertions.assertTrue(state.ready(target, 1_200_000_000L));

        state.reset();

        Assertions.assertFalse(state.ready(target, 1_300_000_000L));
        Assertions.assertFalse(state.ready(target, 1_499_999_999L));
        Assertions.assertTrue(state.ready(target, 1_500_000_000L));
    }
}
