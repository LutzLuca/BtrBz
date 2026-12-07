package com.github.lutzluca.btrbz.core.alert;

import com.github.lutzluca.btrbz.core.ui.UiComponents;
import io.vavr.control.Try;
import io.wispforest.owo.ui.component.TextBoxComponent;
import io.wispforest.owo.ui.core.Sizing;
import java.text.NumberFormat;
import java.util.Locale;

/** Alert-specific numeric text field formatting. */
final class AlertFields {
    private AlertFields() {}

    static TextBoxComponent quantity() {
        var field = new TextBoxComponent(Sizing.fill(100)) {
            @Override
            public void setFocused(boolean focused) {
                boolean wasFocused = this.isFocused();
                super.setFocused(focused);
                if (wasFocused && !focused) {
                    Try.of(() -> Long.parseLong(this.getValue().trim().replace(",", "")))
                        .filter(value -> value > 0)
                        .onSuccess(value -> this.setValue(NumberFormat.getIntegerInstance(Locale.US).format(value)));
                }
            }
        };
        UiComponents.configureTextBox(field, "e.g. 1,250");
        return field;
    }
}
