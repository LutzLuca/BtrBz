package com.github.lutzluca.btrbz.core.widgets.presets;

import com.github.lutzluca.btrbz.utils.GameUtils;
import java.util.OptionalInt;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class OrderPresetsWidgetSettingsTest {
    @Test
    void parsePresetVolumeSupportsWholeNumbersCommasAndShorthand() {
        Assertions.assertEquals(OptionalInt.of(64), OrderPresetsWidgetSettings.parsePresetVolume("64"));
        Assertions.assertEquals(OptionalInt.of(1024), OrderPresetsWidgetSettings.parsePresetVolume("1,024"));
        Assertions.assertEquals(OptionalInt.of(1000), OrderPresetsWidgetSettings.parsePresetVolume("1k"));
        Assertions.assertEquals(OptionalInt.of(2500), OrderPresetsWidgetSettings.parsePresetVolume("2.5K"));
        Assertions.assertEquals(
            OptionalInt.of(GameUtils.GLOBAL_MAX_ORDER_VOLUME),
            OrderPresetsWidgetSettings.parsePresetVolume("71,680"));
    }

    @Test
    void parsePresetVolumeRejectsOutOfRangeFractionalAndMalformed() {
        Assertions.assertEquals(OptionalInt.empty(), OrderPresetsWidgetSettings.parsePresetVolume(""));
        Assertions.assertEquals(OptionalInt.empty(), OrderPresetsWidgetSettings.parsePresetVolume("0"));
        Assertions.assertEquals(OptionalInt.empty(), OrderPresetsWidgetSettings.parsePresetVolume("-64"));
        Assertions.assertEquals(OptionalInt.empty(), OrderPresetsWidgetSettings.parsePresetVolume("1.5"));
        Assertions.assertEquals(OptionalInt.empty(), OrderPresetsWidgetSettings.parsePresetVolume("71681"));
        Assertions.assertEquals(OptionalInt.empty(), OrderPresetsWidgetSettings.parsePresetVolume("1m"));
        Assertions.assertEquals(OptionalInt.empty(), OrderPresetsWidgetSettings.parsePresetVolume("abc"));
    }
}
