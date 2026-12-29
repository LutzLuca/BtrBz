package com.github.lutzluca.btrbz.core.widgets.ui;

import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiInsets;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitButton;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiSize;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.style.UiIcons;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

public final class WidgetChrome {
    public static final int CORNER_RADIUS = UiTokens.density().panelRadius();
    public static final int COLLAPSE_TOGGLE_WIDTH = 14;
    public static final int COLLAPSE_TOGGLE_HEIGHT = 14;
    public static final int COLLAPSE_ICON_SIZE = 7;
    public static final int COLLAPSE_TOGGLE_GAP = 2;
    public static final int COLLAPSE_TOGGLE_RESERVATION = COLLAPSE_TOGGLE_WIDTH + COLLAPSE_TOGGLE_GAP;
    public static final int COLLAPSED_MIN_HEIGHT = WidgetLayoutTokens.PANEL_VERTICAL_PADDING * 2
        + COLLAPSE_TOGGLE_HEIGHT;

    private WidgetChrome() {}

    public static UiSize contentSpace(UiSize space) {
        return UiSize.of(
            Math.max(1, space.width() - WidgetLayoutTokens.PANEL_HORIZONTAL_PADDING * 2),
            Math.max(1, space.height() - WidgetLayoutTokens.PANEL_VERTICAL_PADDING * 2));
    }

    public static WidgetFrameRoot wrap(UiNode content) {
        return new WidgetFrameRoot(content);
    }

    public static UiKitButton collapseToggle(String widgetName, Runnable onCollapse) {
        var button = UiKitButton.compactIcon(
            UiIcons.CHEVRON_DOWN,
            COLLAPSE_ICON_SIZE,
            Component.literal("Collapse " + widgetName),
            onCollapse);
        button.sizing(UiSizing.fixed(COLLAPSE_TOGGLE_WIDTH), UiSizing.fixed(COLLAPSE_TOGGLE_HEIGHT));
        return button;
    }

    public static UiKitButton expandToggle(String widgetName, Runnable onExpand) {
        var button = UiKitButton.compactIcon(
            UiIcons.CHEVRON_RIGHT,
            COLLAPSE_ICON_SIZE,
            Component.literal("Expand " + widgetName),
            onExpand);
        button.sizing(UiSizing.fixed(COLLAPSE_TOGGLE_WIDTH), UiSizing.fixed(COLLAPSE_TOGGLE_HEIGHT));
        return button;
    }

    /** Padded chrome wrapper preserving content tooltips across collapsed and expanded states. */
    public static final class WidgetFrameRoot extends UiFlow {
        private final UiNode content;

        private WidgetFrameRoot(UiNode content) {
            super(Axis.VERTICAL, UiSizing.content(), UiSizing.content());
            this.content = content;
            this.padding(UiInsets.both(
                WidgetLayoutTokens.PANEL_HORIZONTAL_PADDING,
                WidgetLayoutTokens.PANEL_VERTICAL_PADDING));
            this.child(content);
            if (!content.tooltip().isEmpty()) {
                this.tooltip(content.tooltip());
            }
        }

        public void setCollapsed(boolean collapsed, @Nullable Runnable onExpand, String widgetName) {
            this.tooltip(this.content.tooltip());
        }
    }
}
