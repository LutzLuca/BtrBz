package com.github.lutzluca.btrbz.core.widgets.ui;

import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiInsets;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiSize;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;

public final class WidgetChrome {
    public static final int CORNER_RADIUS = UiTokens.density().panelRadius();

    private WidgetChrome() {}

    public static UiSize contentSpace(UiSize space) {
        return UiSize.of(
            Math.max(1, space.width() - WidgetLayoutTokens.PANEL_HORIZONTAL_PADDING * 2),
            Math.max(1, space.height() - WidgetLayoutTokens.PANEL_VERTICAL_PADDING * 2));
    }

    public static UiFlow wrap(UiNode content) {
        var layout = UiFlow.vertical(UiSizing.content(), UiSizing.content())
            .padding(UiInsets.both(
                WidgetLayoutTokens.PANEL_HORIZONTAL_PADDING,
                WidgetLayoutTokens.PANEL_VERTICAL_PADDING));
        layout.child(content);

        if (!content.tooltip().isEmpty()) {
            layout.tooltip(content.tooltip());
        }

        return layout;
    }
}
