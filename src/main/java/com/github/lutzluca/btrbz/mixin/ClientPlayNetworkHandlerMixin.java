package com.github.lutzluca.btrbz.mixin;

import com.github.lutzluca.btrbz.BtrBz;
import com.github.lutzluca.btrbz.screen.ScreenTracker;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.ClientboundTabListPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public class ClientPlayNetworkHandlerMixin {

    @Inject(method = "handleSystemChat", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/multiplayer/chat/ChatListener;handleSystemMessage("
            + "Lnet/minecraft/network/chat/Component;Z)V"))
    private void onSystemChat(ClientboundSystemChatPacket packet, CallbackInfo ci) {
        if (BtrBz.isRunning()) {
            BtrBz.onSystemChat(packet.content());
        }
    }

    @Inject(method = "handleOpenScreen", at = @At("RETURN"))
    private void onOpenScreen(ClientboundOpenScreenPacket packet, CallbackInfo ci) {
        var screenTracker = ScreenTracker.get();
        if (!screenTracker.isContainerActive(packet.getContainerId())) {
            return;
        }

        screenTracker.onOpenScreen(packet);
    }

    @Inject(method = "handleContainerSetSlot", at = @At("RETURN"))
    private void onScreenHandlerSlotUpdate(
        ClientboundContainerSetSlotPacket packet,
        CallbackInfo ci
    ) {
        if (!BtrBz.isRunning()) {
            return;
        }
        ScreenTracker.get().onSlotUpdate(packet);
    }

    @Inject(method = "handleTabListCustomisation", at = @At("RETURN"))
    private void onTabListCustomisation(ClientboundTabListPacket packet, CallbackInfo ci) {
        BtrBz.onTabListFooter(packet.footer());
    }
}
