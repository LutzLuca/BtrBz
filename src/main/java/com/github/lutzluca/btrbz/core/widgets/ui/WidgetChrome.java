package com.github.lutzluca.btrbz.core.widgets.ui;

import com.github.lutzluca.btrbz.compat.mc.InputCompat;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiIconView;
import com.github.lutzluca.btrbz.core.ui.kit.UiInsets;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitButton;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitSurfaces;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiSize;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.style.UiIcons;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import java.util.ArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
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

    public static UiIconView expandIcon() {
        var icon = UiIconView.tinted(
            UiIcons.CHEVRON_RIGHT,
            COLLAPSE_ICON_SIZE,
            COLLAPSE_ICON_SIZE,
            () -> UiTokens.colors().textSecondary());
        icon.sizing(UiSizing.fixed(COLLAPSE_TOGGLE_WIDTH), UiSizing.fixed(COLLAPSE_TOGGLE_HEIGHT));
        return icon;
    }

    /** Padded chrome wrapper that becomes a single-click expand target while collapsed. */
    public static final class WidgetFrameRoot extends UiFlow {
        private final UiNode content;
        private boolean collapsed;
        private @Nullable Runnable onExpand;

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
            this.collapsed = collapsed;
            this.onExpand = collapsed ? onExpand : null;
            this.cursor(collapsed && onExpand != null ? CursorTypes.POINTING_HAND : null);
            if (!this.canFocus() && this.isFocused() && this.host != null) {
                this.host.focus(null);
            }
            if (collapsed) {
                var contentTooltip = this.content.tooltip();
                if (contentTooltip.isEmpty()) {
                    this.tooltip(Component.literal("Expand " + widgetName));
                } else {
                    var combined = new ArrayList<>(contentTooltip);
                    combined.addAll(WidgetTooltips.wrapped("Click to expand " + widgetName + "."));
                    this.tooltip(combined);
                }
            } else {
                this.tooltip(this.content.tooltip());
            }
        }

        @Override
        public boolean canFocus() {
            return this.collapsed && this.onExpand != null;
        }

        @Override
        public boolean onMouseDown(MouseButtonEvent event, boolean doubled) {
            if (this.collapsed && this.onExpand != null && InputCompat.isPrimaryClick(event)) {
                this.triggerExpand();
                return true;
            }
            return false;
        }

        @Override
        public boolean onKeyPress(KeyEvent event) {
            if (this.collapsed && this.onExpand != null && InputCompat.isConfirmKey(event)) {
                this.triggerExpand();
                return true;
            }
            return false;
        }

        @Override
        public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
            if (!this.visible) {
                return;
            }
            if (this.collapsed && this.onExpand != null) {
                boolean hovered = this.isInBoundingBox(mouseX, mouseY);
                boolean focused = this.isKeyboardFocused();
                var colors = UiTokens.colors();
                if (hovered || focused) {
                    UiKitSurfaces.drawRoundedRect(
                        graphics, this.x, this.y, this.width, this.height, colors.rowHover(), CORNER_RADIUS);
                }
                if (focused) {
                    graphics.outline(this.x, this.y, this.width, this.height, colors.focusRing());
                }
            }
            super.draw(graphics, mouseX, mouseY, partialTick, delta);
        }

        private void triggerExpand() {
            var client = Minecraft.getInstance();
            if (client != null && client.getSoundManager() != null) {
                client.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0f));
            }
            if (this.onExpand != null) {
                this.onExpand.run();
            }
        }
    }
}
