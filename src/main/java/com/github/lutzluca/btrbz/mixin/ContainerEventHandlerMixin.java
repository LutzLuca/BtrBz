package com.github.lutzluca.btrbz.mixin;

import com.github.lutzluca.btrbz.core.widgets.runtime.WidgetScreenControllerOwner;
import com.github.lutzluca.btrbz.utils.GameUtils;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.screens.inventory.SignEditScreen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

// Injects into ContainerEventHandler for events inherited by SignEditScreen (mouse, keyReleased)
// and AbstractContainerScreen (charTyped, keyReleased). Every hook is scoped to the active receiver.
@Mixin(ContainerEventHandler.class)
public interface ContainerEventHandlerMixin {
    @Inject(method = "mouseScrolled", at = @At("HEAD"), cancellable = true)
    private void onMouseScrolled(
        double mouseX,
        double mouseY,
        double hAmt,
        double vAmt,
        CallbackInfoReturnable<Boolean> cir
    ) {
        var screen = GameUtils.screen();
        if ((Object) this != screen || !(screen instanceof WidgetScreenControllerOwner owner)) {
            return;
        }
        if (owner.btrbz$widgetController().mouseScrolled(mouseX, mouseY, hAmt, vAmt,
            screen instanceof SignEditScreen)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void onMouseClicked(
        MouseButtonEvent event,
        boolean doubleClick,
        CallbackInfoReturnable<Boolean> cir
    ) {
        var screen = GameUtils.screen();
        if ((Object) this != screen || !(screen instanceof WidgetScreenControllerOwner owner)) {
            return;
        }
        if (owner.btrbz$widgetController().mouseClicked(event, doubleClick, screen instanceof SignEditScreen)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "mouseReleased", at = @At("HEAD"), cancellable = true)
    private void onMouseReleased(MouseButtonEvent event, CallbackInfoReturnable<Boolean> cir) {
        var screen = GameUtils.screen();
        if ((Object) this != screen || !(screen instanceof WidgetScreenControllerOwner owner)) {
            return;
        }
        if (owner.btrbz$widgetController().mouseReleased(event, screen, screen instanceof SignEditScreen)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "mouseDragged", at = @At("HEAD"), cancellable = true)
    private void onMouseDragged(
        MouseButtonEvent event,
        double deltaX,
        double deltaY,
        CallbackInfoReturnable<Boolean> cir
    ) {
        var screen = GameUtils.screen();
        if ((Object) this != screen || !(screen instanceof WidgetScreenControllerOwner owner)) {
            return;
        }
        if (owner.btrbz$widgetController().mouseDragged(event, deltaX, deltaY, screen instanceof SignEditScreen)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "keyReleased", at = @At("HEAD"), cancellable = true)
    private void onKeyReleased(KeyEvent event, CallbackInfoReturnable<Boolean> cir) {
        var screen = GameUtils.screen();
        if ((Object) this == screen
            && screen instanceof WidgetScreenControllerOwner owner
            && owner.btrbz$widgetController().keyReleased(event)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "charTyped", at = @At("HEAD"), cancellable = true)
    private void onCharTyped(CharacterEvent event, CallbackInfoReturnable<Boolean> cir) {
        var screen = GameUtils.screen();
        if ((Object) this == screen
            && screen instanceof WidgetScreenControllerOwner owner
            && owner.btrbz$widgetController().charTyped(event)) {
            cir.setReturnValue(true);
        }
    }
}
