package com.github.lutzluca.btrbz.mixin;

import com.github.lutzluca.btrbz.screen.ScreenTracker;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Screen;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Gui.class)
public abstract class MinecraftClientMixin {
    /**
     * Dual injection into Gui#setScreen to support screen-aware rendering and safe callbacks.
     *
     * <p>HEAD updates ScreenInfo early so widgets see the correct screen during init. TAIL fires
     * callbacks once the screen is fully initialized.
     */
    @Inject(method = "setScreen(Lnet/minecraft/client/gui/screens/Screen;)V", at = @At("HEAD"))
    private void onSetScreenHead(@Nullable Screen screen, CallbackInfo ci) {
        ScreenTracker.get().setScreen(screen);
    }

    @Inject(method = "setScreen(Lnet/minecraft/client/gui/screens/Screen;)V", at = @At("TAIL"))
    private void onSetScreenTail(@Nullable Screen screen, CallbackInfo ci) {
        ScreenTracker.get().fireScreenSwitchCallbacks();
    }
}
