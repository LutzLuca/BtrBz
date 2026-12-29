package com.github.lutzluca.btrbz.core.widgets.manager;

import com.github.lutzluca.btrbz.compat.mc.GuiCompat;
import com.github.lutzluca.btrbz.core.runtime.FeatureRuntime;
import com.github.lutzluca.btrbz.core.ui.kit.UiDragGesture;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitSurfaces;
import com.github.lutzluca.btrbz.core.ui.style.UiIcons;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.WidgetRuntime;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetStateStore;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetBounds;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetCanvas;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetPlacement;
import com.github.lutzluca.btrbz.core.widgets.runtime.WidgetScreenControllerOwner;
import com.github.lutzluca.btrbz.utils.GameUtils;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import java.util.List;
import java.util.Objects;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Lightweight always-draggable overlay button that opens the widget editor. */
public final class WidgetManagerLauncher {
    private static final int SIZE = 24;
    private static final double DRAG_THRESHOLD = 2.0;
    private static final List<ClientTooltipComponent> TOOLTIP = List.of(
        ClientTooltipComponent.create(Component.literal("Edit BtrBz widgets").getVisualOrderText()));

    private final WidgetRuntime runtime;
    private final WidgetStateStore stateStore;
    private final FeatureRuntime features;
    private final UiDragGesture dragGesture = new UiDragGesture(DRAG_THRESHOLD);

    private WidgetBounds bounds = new WidgetBounds(0, 0, SIZE, SIZE);
    private boolean visible;
    private double pointerOffsetX;
    private double pointerOffsetY;

    public WidgetManagerLauncher(
        WidgetRuntime runtime,
        WidgetStateStore stateStore,
        FeatureRuntime features
    ) {
        this.runtime = Objects.requireNonNull(runtime, "runtime");
        this.stateStore = Objects.requireNonNull(stateStore, "stateStore");
        this.features = Objects.requireNonNull(features, "features");
    }

    public void render(
        GuiGraphicsExtractor graphics,
        int mouseX,
        int mouseY,
        float delta,
        WidgetCanvas canvas,
        Screen screen
    ) {
        this.visible = this.stateStore.managerLauncherVisible()
            && this.runtime.canOpenContextualManager(screen);

        if (!this.visible) {
            return;
        }

        var layout = WidgetManagerLauncherLayout.resolve(
            canvas,
            this.stateStore.managerLauncherPosition(),
            SIZE,
            this.stateStore.requestedLauncherScale());
        this.bounds = layout.screenBounds();

        boolean hovered = this.bounds.contains(mouseX, mouseY);
        var colors = UiTokens.colors();
        int fill = this.dragGesture.isDragged()
            ? colors.surfaceSelected()
            : hovered ? colors.surfaceHover() : colors.surfaceRaised();
        int border = hovered || this.dragGesture.isDragged() ? colors.borderHover() : colors.border();

        UiKitSurfaces.drawBorderedRoundedRect(
            graphics,
            this.bounds.x(),
            this.bounds.y(),
            this.bounds.width(),
            this.bounds.height(),
            fill,
            border,
            UiTokens.density().controlRadius());

        int iconSize = 11;
        int iconX = this.bounds.x() + (this.bounds.width() - iconSize) / 2;
        int iconY = this.bounds.y() + (this.bounds.height() - iconSize) / 2;
        int iconColor = hovered || this.dragGesture.isDragged() ? colors.accent() : colors.textPrimary();
        UiIcons.WIDGET_LAYOUT.draw(graphics, iconX, iconY, iconSize, iconColor);

        if (hovered) {
            GuiCompat.requestCursor(graphics, CursorTypes.POINTING_HAND);
            if (!this.dragGesture.isActive()) {
                GuiCompat.drawTooltip(graphics, TOOLTIP, mouseX, mouseY);
            }
        }
    }

    public boolean mouseClicked(MouseButtonEvent click) {
        if (!this.features.isMarketActive() || !this.visible
            || click.button() != InputConstants.MOUSE_BUTTON_LEFT
            || !this.bounds.contains(click.x(), click.y())) {
            return false;
        }

        this.dragGesture.begin(click.x(), click.y());
        this.pointerOffsetX = click.x() - this.bounds.x();
        this.pointerOffsetY = click.y() - this.bounds.y();
        return true;
    }

    public boolean mouseDragged(MouseButtonEvent click, WidgetCanvas canvas) {
        if (!this.features.isMarketActive() || !this.dragGesture.isActive()
            || click.button() != InputConstants.MOUSE_BUTTON_LEFT) {
            return false;
        }

        if (this.dragGesture.update(click.x(), click.y())) {
            this.updatePlacement(click.x(), click.y(), canvas);
        }
        return true;
    }

    public boolean mouseReleased(MouseButtonEvent click, WidgetCanvas canvas, Screen screen) {
        if (!this.features.isMarketActive() || !this.dragGesture.isActive()
            || click.button() != InputConstants.MOUSE_BUTTON_LEFT) {
            return false;
        }

        boolean moved = this.dragGesture.end();
        if (moved) {
            this.updatePlacement(click.x(), click.y(), canvas);
            this.stateStore.save();
        } else if (screen instanceof WidgetScreenControllerOwner owner) {
            owner.btrbz$widgetController().openInPlaceEditor(screen);
        } else {
            GameUtils.setScreen(this.runtime.createManagementScreen(screen));
        }
        return true;
    }

    public void dispose() {
        this.visible = false;
        this.dragGesture.cancel();
    }

    private void updatePlacement(double mouseX, double mouseY, WidgetCanvas canvas) {
        int x = (int) Math.round(mouseX - this.pointerOffsetX - canvas.x());
        int y = (int) Math.round(mouseY - this.pointerOffsetY - canvas.y());
        this.stateStore.setManagerLauncherPosition(
            WidgetPlacement.fromAbsolute(
                x, y, canvas.width(), canvas.height(), this.bounds.width(), this.bounds.height()));
    }
}
