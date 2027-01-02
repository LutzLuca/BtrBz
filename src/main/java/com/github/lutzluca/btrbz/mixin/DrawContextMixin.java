package com.github.lutzluca.btrbz.mixin;

import com.github.lutzluca.btrbz.BtrBz;
import com.github.lutzluca.btrbz.core.config.ConfigStore;
import com.github.lutzluca.btrbz.core.orderprotection.OrderProtectionManager.VisualBadgeState;
import com.github.lutzluca.btrbz.core.ui.style.UiIcons;
import com.github.lutzluca.btrbz.screen.ScreenTracker;
import com.github.lutzluca.btrbz.screen.ScreenTracker.BazaarMenuType;
import java.util.Optional;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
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
        var menu = ScreenTracker.get().getCurrInfo().getMenuType().orElse(null);
        if (menu == null) {
            return;
        }

        GuiGraphicsExtractor context = (GuiGraphicsExtractor) (Object) this;
        int iconSize = 8;
        if (menu == BazaarMenuType.Main
            && ConfigStore.get().config().claimableOrderIndicator.enabled
            && Boolean.TRUE.equals(stack.get(BtrBz.CLAIMABLE))) {
            UiIcons.CLAIMABLE.draw(context, x, y, iconSize, 0xFFFFFFFF);
        }

        Optional<VisualBadgeState> protectionBadge = Optional.empty();
        if (menu == BazaarMenuType.InstaBuy || menu == BazaarMenuType.InstaBuyConfirmation) {
            protectionBadge = BtrBz.orderProtectionManager().getVisualInstantBuyInfo(stack);
        } else if (BtrBz.isMarketActive()) {
            if (menu == BazaarMenuType.Item && ConfigStore.get().config().widgets.bookmarks.frame.enabled) {
                @Nullable
                var isBookmarked = stack.get(BtrBz.BOOKMARKED);
                if (isBookmarked != null) {
                    var icon = isBookmarked ? UiIcons.BOOKMARK_STAR : UiIcons.BOOKMARK;
                    icon.draw(context, x, y, iconSize, 0xFFFFFFFF);
                }
            } else if (menu == BazaarMenuType.BuyOrderConfirmation || menu == BazaarMenuType.SellOfferConfirmation) {
                protectionBadge = BtrBz.orderProtectionManager().getVisualOrderInfo(stack);
            }
        }

        if (protectionBadge.isPresent()) {
            drawProtectionBadge(context, x, y, iconSize, protectionBadge.get());
        }
    }

    @Unique
    private static void drawProtectionBadge(
        GuiGraphicsExtractor context,
        int x,
        int y,
        int iconSize,
        VisualBadgeState state
    ) {
        var icon = switch (state) {
            case Safe -> UiIcons.GREEN_CHECK;
            case Blocked -> UiIcons.RED_CROSS;
            case Overridden -> UiIcons.PROTECTION_OVERRIDE;
        };
        icon.draw(context, x + 16 - iconSize, y, iconSize, 0xFFFFFFFF);
    }
}
