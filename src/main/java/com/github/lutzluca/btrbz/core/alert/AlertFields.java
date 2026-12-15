package com.github.lutzluca.btrbz.core.alert;

import com.github.lutzluca.btrbz.core.ui.kit.UiTextBox;
import io.vavr.control.Try;
import java.text.NumberFormat;
import java.util.Locale;

/** Alert-specific numeric text field formatting. */
final class AlertFields {
    private AlertFields() {}

    static UiTextBox quantity() {
        var field = new UiTextBox("e.g. 1,250");
        field.onBlur(() -> Try.of(() -> Long.parseLong(field.value().trim().replace(",", "")))
            .filter(value -> value > 0)
            .onSuccess(value -> field.value(NumberFormat.getIntegerInstance(Locale.US).format(value))));
        return field;
    }
}
