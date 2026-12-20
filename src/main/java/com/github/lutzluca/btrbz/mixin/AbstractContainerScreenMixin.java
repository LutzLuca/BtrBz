package com.github.lutzluca.btrbz.mixin;

import com.github.lutzluca.btrbz.BtrBz;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetCanvas;
import com.github.lutzluca.btrbz.core.widgets.manager.WidgetEditor;
import com.github.lutzluca.btrbz.core.widgets.manager.WidgetEditorOwner;
import com.github.lutzluca.btrbz.core.widgets.manager.WidgetManagerLauncher;
import com.github.lutzluca.btrbz.core.widgets.manager.WidgetManagerLauncherOwner;
import com.github.lutzluca.btrbz.core.widgets.runtime.WidgetHost;
import com.github.lutzluca.btrbz.core.widgets.runtime.WidgetHostOptions;
import com.github.lutzluca.btrbz.core.widgets.runtime.WidgetHostOwner;
import com.github.lutzluca.btrbz.screen.ScreenTracker;
import com.github.lutzluca.btrbz.screen.slot.VirtualSlotProjection;
import com.github.lutzluca.btrbz.utils.GameUtils;
import net.minecraft.client.Minecraft;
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
public abstract class AbstractContainerScreenMixin
    implements WidgetHostOwner, WidgetManagerLauncherOwner, WidgetEditorOwner {
    @Unique
    private WidgetHost btrbz$host;
    @Unique
    private WidgetManagerLauncher btrbz$managerLauncher;
    @Unique
    private WidgetEditor btrbz$editor;

    @Override
    public WidgetHost btrbz$widgetHost() {
        if (this.btrbz$host == null) {
            this.btrbz$host = BtrBz.widgetRuntime().createScreenHost();
        }
        return this.btrbz$host;
    }

    @Unique
    @Override
    public WidgetManagerLauncher btrbz$managerLauncher() {
        if (this.btrbz$managerLauncher == null) {
            this.btrbz$managerLauncher = BtrBz.widgetRuntime().createManagerLauncher();
        }
        return this.btrbz$managerLauncher;
    }

    @Unique
    @Override
    public WidgetEditor btrbz$widgetEditor() {
        if (this.btrbz$editor == null) {
            this.btrbz$editor = BtrBz.widgetRuntime().createInPlaceEditor();
        }
        return this.btrbz$editor;
    }

    @Unique
    private boolean btrbz$isEditing() {
        return this.btrbz$editor != null && this.btrbz$editor.isOpen();
    }

    @Inject(method = "onClose", at = @At("HEAD"))
    private void onClose(CallbackInfo ci) {
        this.btrbz$disposeAll();
    }

    @Inject(method = "removed", at = @At("HEAD"), require = 0)
    private void onRemoved(CallbackInfo ci) {
        this.btrbz$disposeAll();
    }

    @Unique
    private void btrbz$disposeAll() {
        if (this.btrbz$editor != null) {
            this.btrbz$editor.dispose();
        }
        if (this.btrbz$host != null) {
            this.btrbz$host.dispose();
        }
        if (this.btrbz$managerLauncher != null) {
            this.btrbz$managerLauncher.dispose();
        }
    }

    @Inject(method = "getHoveredSlot", at = @At("HEAD"), cancellable = true)
    private void suppressHoveredSlot(double mouseX, double mouseY, CallbackInfoReturnable<Slot> cir) {
        if (this.btrbz$isEditing()
            || (ScreenTracker.inBazaar() && this.btrbz$host != null && this.btrbz$host.containsPoint(mouseX, mouseY))) {
            cir.setReturnValue(null);
        }
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void onRender(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (!ScreenTracker.inBazaar()) {
            if (this.btrbz$isEditing()) {
                this.btrbz$editor.close();
            }
            return;
        }

        var client = Minecraft.getInstance();
        var canvas = new WidgetCanvas(
            0, 0, client.getWindow().getGuiScaledWidth(), client.getWindow().getGuiScaledHeight());

        if (this.btrbz$isEditing()) {
            var results = this.btrbz$widgetHost().render(
                graphics, mouseX, mouseY, delta,
                canvas,
                this.btrbz$editor.hostOptions(), GameUtils.screen());
            this.btrbz$editor.renderOverlay(graphics, mouseX, mouseY, delta, canvas, results, 8);
            return;
        }

        this.btrbz$widgetHost().render(
            graphics, mouseX, mouseY, delta,
            canvas,
            WidgetHostOptions.runtime(true), GameUtils.screen());

        this.btrbz$managerLauncher().render(
            graphics, mouseX, mouseY, delta, canvas, (Screen) (Object) this);
    }

    @Inject(method = "extractSlot", at = @At("HEAD"))
    private void renderOrderHighlight(
        GuiGraphicsExtractor context,
        Slot slot,
        int mouseX,
        int mouseY,
        CallbackInfo ci
    ) {
        if (!BtrBz.isRunning() || !ScreenTracker.get().getCurrInfo().inMenu(ScreenTracker.BazaarMenuType.Orders)) {
            return;
        }

        var rawStack = VirtualSlotProjection.withProjectionSuppressed(slot::getItem);
        if (rawStack.isEmpty() || GameUtils.isPlayerInventorySlot(slot)) {
            return;
        }

        var x = slot.x;
        var y = slot.y;
        var idx = slot.getContainerSlot();

        BtrBz
            .highlightManager()
            .getHighlight(idx, BtrBz.isActive())
            .ifPresent(color -> context.fill(x, y, x + 16, y + 16, color));
    }

    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
    private void onKeyPressed(KeyEvent event, CallbackInfoReturnable<Boolean> cir) {
        if (this.btrbz$isEditing()) {
            this.btrbz$editor.keyPressed(event);
            cir.setReturnValue(true);
            return;
        }
        if (BtrBz.handleItemInfoKey((AbstractContainerScreen<?>) (Object) this, event)) {
            cir.setReturnValue(true);
            return;
        }
        if (!ScreenTracker.inBazaar()) {
            return;
        }

        if (this.btrbz$widgetHost().keyPressed(event)) {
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
        if (this.btrbz$isEditing()) {
            this.btrbz$editor.mouseScrolled(mouseX, mouseY, hAmt, vAmt);
            cir.setReturnValue(true);
            return;
        }
        if (!ScreenTracker.inBazaar()) {
            return;
        }

        if (this.btrbz$widgetHost().mouseScrolled(mouseX, mouseY, hAmt, vAmt)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void onMouseClicked(MouseButtonEvent event, boolean doubleClick, CallbackInfoReturnable<Boolean> cir) {
        if (this.btrbz$isEditing()) {
            this.btrbz$editor.mouseClicked(event, doubleClick);
            cir.setReturnValue(true);
            return;
        }
        if (BtrBz.handleItemInfoMouse((AbstractContainerScreen<?>) (Object) this, event)) {
            cir.setReturnValue(true);
            return;
        }
        if (!ScreenTracker.inBazaar()) {
            return;
        }

        if (this.btrbz$managerLauncher().mouseClicked(event)
            || this.btrbz$widgetHost().mouseClicked(event, doubleClick)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "mouseReleased", at = @At("HEAD"), cancellable = true)
    private void onMouseReleased(MouseButtonEvent event, CallbackInfoReturnable<Boolean> cir) {
        if (this.btrbz$editor != null && this.btrbz$editor.mouseReleased(event)) {
            cir.setReturnValue(true);
            return;
        }
        if (!ScreenTracker.inBazaar()) {
            return;
        }

        var client = Minecraft.getInstance();
        var canvas = new WidgetCanvas(
            0, 0, client.getWindow().getGuiScaledWidth(), client.getWindow().getGuiScaledHeight());
        if (this.btrbz$managerLauncher().mouseReleased(event, canvas, (Screen) (Object) this)
            || this.btrbz$widgetHost().mouseReleased(event)) {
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
        if (this.btrbz$isEditing()) {
            this.btrbz$editor.mouseDragged(event, deltaX, deltaY);
            cir.setReturnValue(true);
            return;
        }
        if (!ScreenTracker.inBazaar()) {
            return;
        }

        var client = Minecraft.getInstance();
        var canvas = new WidgetCanvas(
            0, 0, client.getWindow().getGuiScaledWidth(), client.getWindow().getGuiScaledHeight());
        if (this.btrbz$managerLauncher().mouseDragged(event, canvas)
            || this.btrbz$widgetHost().mouseDragged(event, deltaX, deltaY)) {
            cir.setReturnValue(true);
        }
    }
}
