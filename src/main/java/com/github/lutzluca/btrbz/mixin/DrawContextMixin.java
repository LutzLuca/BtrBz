package com.github.lutzluca.btrbz.mixin;

import com.github.lutzluca.btrbz.BtrBz;
import com.github.lutzluca.btrbz.core.config.ConfigStore;
import com.github.lutzluca.btrbz.core.ui.style.UiIcons;
import com.github.lutzluca.btrbz.screen.ScreenTracker;
import com.github.lutzluca.btrbz.screen.ScreenTracker.BazaarMenuType;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GuiGraphicsExtractor.class)
public class DrawContextMixin {

    @Inject(method = "item(Lnet/minecraft/world/item/ItemStack;III)V", at = @At("TAIL"))
    private void drawIndicator(ItemStack stack, int x, int y, int seed, CallbackInfo ci) {
        if (!BtrBz.isRunning()) {
            return;
        }

        GuiGraphicsExtractor context = (GuiGraphicsExtractor) (Object) this;
        int iconSize = 8;
        var claimable = ConfigStore.get().config().claimableOrderIndicator;
        if (claimable.enabled && Boolean.TRUE.equals(stack.get(BtrBz.CLAIMABLE))) {
            UiIcons.CLAIMABLE.draw(context, x, y, iconSize, 0xFFFFFFFF);
        }

        if (!BtrBz.isMarketActive() || !ScreenTracker.inBazaar()) {
            return;
        }

        @Nullable
        var isBookmarked = stack.get(BtrBz.BOOKMARKED);

        if (isBookmarked != null && ConfigStore.get().config().widgets.bookmarks.frame.enabled) {
            var icon = isBookmarked ? UiIcons.BOOKMARK_STAR : UiIcons.BOOKMARK;
            icon.draw(context, x, y, iconSize, 0xFFFFFFFF);
        }

        if (ScreenTracker.inMenu(BazaarMenuType.BuyOrderConfirmation, BazaarMenuType.SellOfferConfirmation)) {
            var info = BtrBz.orderProtectionManager().getVisualOrderInfo(stack);
            if (info.isPresent()) {
                var pending = info.get();
                var overridden = pending.getRight();
                var blocked = pending.getLeft().protect();

                var icon = !blocked || overridden ? UiIcons.GREEN_CHECK : UiIcons.RED_CROSS;
                int iconX = x + 16 - iconSize;
                int iconY = y;

                icon.draw(context, iconX, iconY, iconSize, 0xFFFFFFFF);
            }
        }
    }
}
