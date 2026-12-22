package com.github.lutzluca.btrbz.mixin;

import com.github.lutzluca.btrbz.BtrBz;
import com.github.lutzluca.btrbz.core.widgets.runtime.WidgetScreenController;
import com.github.lutzluca.btrbz.core.widgets.runtime.WidgetScreenControllerOwner;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractSignEditScreen.class)
public abstract class AbstractSignEditScreenMixin extends Screen implements WidgetScreenControllerOwner {
    @Unique
    private WidgetScreenController btrbz$controller;

    protected AbstractSignEditScreenMixin(Component title) {
        super(title);
    }

    // Sign screens inherit mouseReleased, so handle pending editor releases before the default dispatch.
    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        return (this.btrbz$controller != null && this.btrbz$controller.handleEditorRelease(event))
            || super.mouseReleased(event);
    }

    @Unique
    @Override
    public WidgetScreenController btrbz$widgetController() {
        if (this.btrbz$controller == null) {
            this.btrbz$controller = new WidgetScreenController(BtrBz.widgetRuntime());
        }
        return this.btrbz$controller;
    }

    @Inject(method = "onClose", at = @At("HEAD"))
    private void onClose(CallbackInfo ci) {
        if (this.btrbz$controller != null) {
            this.btrbz$controller.dispose();
        }
    }

    @Inject(method = "removed", at = @At("HEAD"), require = 0)
    private void onRemoved(CallbackInfo ci) {
        if (this.btrbz$controller != null) {
            this.btrbz$controller.dispose();
        }
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void onRender(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        this.btrbz$widgetController().render(graphics, mouseX, mouseY, delta, (Screen) (Object) this);
    }

    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
    private void onKeyPressed(KeyEvent event, CallbackInfoReturnable<Boolean> cir) {
        if (this.btrbz$widgetController().keyPressed(event, true)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "charTyped", at = @At("HEAD"), cancellable = true)
    private void onCharTyped(CharacterEvent event, CallbackInfoReturnable<Boolean> cir) {
        if (this.btrbz$controller != null && this.btrbz$controller.charTyped(event)) {
            cir.setReturnValue(true);
        }
    }
}
