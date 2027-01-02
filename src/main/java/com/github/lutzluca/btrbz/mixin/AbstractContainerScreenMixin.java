package com.github.lutzluca.btrbz.mixin;

import com.github.lutzluca.btrbz.BtrBz;
import com.github.lutzluca.btrbz.core.widgets.runtime.WidgetScreenController;
import com.github.lutzluca.btrbz.core.widgets.runtime.WidgetScreenControllerOwner;
import com.github.lutzluca.btrbz.screen.ScreenTracker;
import com.github.lutzluca.btrbz.screen.slot.VirtualSlotProjection;
import com.github.lutzluca.btrbz.utils.GameUtils;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractContainerScreen.class)
public abstract class AbstractContainerScreenMixin implements WidgetScreenControllerOwner {
    @Unique
    private WidgetScreenController btrbz$controller;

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

    @Inject(method = "getHoveredSlot", at = @At("HEAD"), cancellable = true)
    private void suppressHoveredSlot(double mouseX, double mouseY, CallbackInfoReturnable<Slot> cir) {
        if (this.btrbz$controller == null) {
            return;
        }
        if (this.btrbz$controller.isEditing()
            || (ScreenTracker.inBazaar() && this.btrbz$controller.containsPoint(mouseX, mouseY))) {
            cir.setReturnValue(null);
        }
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void onRender(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (!ScreenTracker.showBazaarWidgets()) {
            if (this.btrbz$controller != null) {
                this.btrbz$controller.closeEditorIfOpen();
            }
            return;
        }
        this.btrbz$widgetController().render(graphics, mouseX, mouseY, delta, (Screen) (Object) this);
    }

    @Inject(method = "extractSlot", at = @At("HEAD"))
    private void renderOrderHighlight(
        GuiGraphicsExtractor context,
        Slot slot,
        int mouseX,
        int mouseY,
        CallbackInfo ci
    ) {
        if (!BtrBz.isRunning()
            || GameUtils.isPlayerInventorySlot(slot)
            || !ScreenTracker.get().getCurrInfo().inMenu(ScreenTracker.BazaarMenuType.Orders)) {
            return;
        }

        var color = BtrBz.highlightManager().getHighlight(slot.getContainerSlot(), BtrBz.isMarketActive());
        if (color.isEmpty()) {
            return;
        }

        var rawStack = VirtualSlotProjection.withProjectionSuppressed(slot::getItem);
        if (rawStack.isEmpty()) {
            return;
        }

        var x = slot.x;
        var y = slot.y;
        context.fill(x, y, x + 16, y + 16, color.get());
    }

    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
    private void onKeyPressed(KeyEvent event, CallbackInfoReturnable<Boolean> cir) {
        if (this.btrbz$controller != null && this.btrbz$controller.isEditing()) {
            this.btrbz$controller.keyPressed(event, false);
            cir.setReturnValue(true);
            return;
        }
        if (BtrBz.handleItemInfoKey((AbstractContainerScreen<?>) (Object) this, event)) {
            cir.setReturnValue(true);
            return;
        }
        if (ScreenTracker.inBazaar() && this.btrbz$widgetController().keyPressed(event, true)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "mouseScrolled", at = @At("HEAD"), cancellable = true)
    private void onMouseScrolled(
        double mouseX,
        double mouseY,
        double hAmt,
        double vAmt,
        CallbackInfoReturnable<Boolean> cir
    ) {
        boolean inBazaar = ScreenTracker.inBazaar();
        if ((this.btrbz$controller != null || inBazaar)
            && this.btrbz$widgetController().mouseScrolled(mouseX, mouseY, hAmt, vAmt, inBazaar)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void onMouseClicked(MouseButtonEvent event, boolean doubleClick, CallbackInfoReturnable<Boolean> cir) {
        if (this.btrbz$controller != null && this.btrbz$controller.isEditing()) {
            this.btrbz$controller.mouseClicked(event, doubleClick, false);
            cir.setReturnValue(true);
            return;
        }
        if (BtrBz.handleItemInfoMouse((AbstractContainerScreen<?>) (Object) this, event)) {
            cir.setReturnValue(true);
            return;
        }
        if (ScreenTracker.inBazaar() && this.btrbz$widgetController().mouseClicked(event, doubleClick, true)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "mouseReleased", at = @At("HEAD"), cancellable = true)
    private void onMouseReleased(MouseButtonEvent event, CallbackInfoReturnable<Boolean> cir) {
        boolean inBazaar = ScreenTracker.inBazaar();
        if ((this.btrbz$controller != null || inBazaar)
            && this.btrbz$widgetController().mouseReleased(event, (Screen) (Object) this, inBazaar)) {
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
        boolean inBazaar = ScreenTracker.inBazaar();
        if ((this.btrbz$controller != null || inBazaar)
            && this.btrbz$widgetController().mouseDragged(event, deltaX, deltaY, inBazaar)) {
            cir.setReturnValue(true);
        }
    }
}
