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
import com.github.lutzluca.btrbz.utils.GameUtils;
import net.minecraft.client.Minecraft;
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
public abstract class AbstractSignEditScreenMixin extends Screen
    implements WidgetHostOwner, WidgetManagerLauncherOwner, WidgetEditorOwner {
    @Unique
    private WidgetHost btrbz$host;
    @Unique
    private WidgetManagerLauncher btrbz$managerLauncher;
    @Unique
    private WidgetEditor btrbz$editor;

    protected AbstractSignEditScreenMixin(Component title) {
        super(title);
    }

    // Sign screens inherit mouseReleased, so handle pending releases before the default dispatch.
    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        return (this.btrbz$editor != null && this.btrbz$editor.mouseReleased(event))
            || super.mouseReleased(event);
    }

    @Override
    public WidgetHost btrbz$widgetHost() {
        if (this.btrbz$host == null) {
            this.btrbz$host = BtrBz.widgetRuntime().createScreenHost();
        }
        return this.btrbz$host;
    }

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

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void onRender(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta, CallbackInfo ci) {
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

    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
    private void onKeyPressed(KeyEvent event, CallbackInfoReturnable<Boolean> cir) {
        if (this.btrbz$isEditing()) {
            this.btrbz$editor.keyPressed(event);
            cir.setReturnValue(true);
            return;
        }
        if (this.btrbz$widgetHost().keyPressed(event)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "charTyped", at = @At("HEAD"), cancellable = true)
    private void onCharTyped(CharacterEvent event, CallbackInfoReturnable<Boolean> cir) {
        if (this.btrbz$isEditing()) {
            this.btrbz$editor.charTyped(event);
            cir.setReturnValue(true);
        }
    }
}
