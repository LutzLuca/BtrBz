package com.github.lutzluca.btrbz.mixin;

import com.github.lutzluca.btrbz.core.widgets.layout.WidgetCanvas;
import com.github.lutzluca.btrbz.core.widgets.manager.WidgetEditorOwner;
import com.github.lutzluca.btrbz.core.widgets.manager.WidgetManagerLauncherOwner;
import com.github.lutzluca.btrbz.core.widgets.runtime.WidgetHostOwner;
import com.github.lutzluca.btrbz.utils.GameUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.screens.inventory.SignEditScreen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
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
        if ((Object) this != screen) {
            return;
        }
        if (screen instanceof WidgetEditorOwner editorOwner && editorOwner.btrbz$widgetEditor().isOpen()) {
            editorOwner.btrbz$widgetEditor().mouseScrolled(mouseX, mouseY, hAmt, vAmt);
            cir.setReturnValue(true);
            return;
        }
        if (screen instanceof SignEditScreen
            && screen instanceof WidgetHostOwner owner
            && owner.btrbz$widgetHost().mouseScrolled(mouseX, mouseY, hAmt, vAmt)) {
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
        if ((Object) this != screen) {
            return;
        }
        if (screen instanceof WidgetEditorOwner editorOwner && editorOwner.btrbz$widgetEditor().isOpen()) {
            editorOwner.btrbz$widgetEditor().mouseClicked(event, doubleClick);
            cir.setReturnValue(true);
            return;
        }
        if (screen instanceof SignEditScreen
            && screen instanceof WidgetHostOwner owner
            && (screen instanceof WidgetManagerLauncherOwner launcherOwner
                && launcherOwner.btrbz$managerLauncher().mouseClicked(event)
                || owner.btrbz$widgetHost().mouseClicked(event, doubleClick))) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "mouseReleased", at = @At("HEAD"), cancellable = true)
    private void onMouseReleased(MouseButtonEvent event, CallbackInfoReturnable<Boolean> cir) {
        var screen = GameUtils.screen();
        if ((Object) this != screen) {
            return;
        }
        if (screen instanceof WidgetEditorOwner editorOwner && editorOwner.btrbz$widgetEditor().isOpen()) {
            editorOwner.btrbz$widgetEditor().mouseReleased(event);
            cir.setReturnValue(true);
            return;
        }
        if (screen instanceof SignEditScreen
            && screen instanceof WidgetHostOwner owner
            && (screen instanceof WidgetManagerLauncherOwner launcherOwner
                && launcherOwner.btrbz$managerLauncher().mouseReleased(event, btrbz$canvas(), screen)
                || owner.btrbz$widgetHost().mouseReleased(event))) {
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
        if ((Object) this != screen) {
            return;
        }
        if (screen instanceof WidgetEditorOwner editorOwner && editorOwner.btrbz$widgetEditor().isOpen()) {
            editorOwner.btrbz$widgetEditor().mouseDragged(event, deltaX, deltaY);
            cir.setReturnValue(true);
            return;
        }
        if (screen instanceof SignEditScreen
            && screen instanceof WidgetHostOwner owner
            && (screen instanceof WidgetManagerLauncherOwner launcherOwner
                && launcherOwner.btrbz$managerLauncher().mouseDragged(event, btrbz$canvas())
                || owner.btrbz$widgetHost().mouseDragged(event, deltaX, deltaY))) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "keyReleased", at = @At("HEAD"), cancellable = true)
    private void onKeyReleased(KeyEvent event, CallbackInfoReturnable<Boolean> cir) {
        var screen = GameUtils.screen();
        if ((Object) this == screen
            && screen instanceof WidgetEditorOwner editorOwner
            && editorOwner.btrbz$widgetEditor().isOpen()) {
            editorOwner.btrbz$widgetEditor().keyReleased(event);
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "charTyped", at = @At("HEAD"), cancellable = true)
    private void onCharTyped(CharacterEvent event, CallbackInfoReturnable<Boolean> cir) {
        var screen = GameUtils.screen();
        if ((Object) this == screen
            && screen instanceof WidgetEditorOwner editorOwner
            && editorOwner.btrbz$widgetEditor().isOpen()) {
            editorOwner.btrbz$widgetEditor().charTyped(event);
            cir.setReturnValue(true);
        }
    }

    @Unique
    private static WidgetCanvas btrbz$canvas() {
        var window = Minecraft.getInstance().getWindow();
        return new WidgetCanvas(0, 0, window.getGuiScaledWidth(), window.getGuiScaledHeight());
    }
}
