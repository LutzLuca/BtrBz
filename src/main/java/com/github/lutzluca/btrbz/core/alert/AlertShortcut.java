package com.github.lutzluca.btrbz.core.alert;

import com.github.lutzluca.btrbz.BtrBz;
import com.github.lutzluca.btrbz.core.config.ConfigStore;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.data.IndexedProduct;
import com.github.lutzluca.btrbz.screen.BazaarProductContext;
import com.github.lutzluca.btrbz.screen.ScreenTracker.BazaarMenuType;
import com.github.lutzluca.btrbz.screen.slot.DisplaySlotHook;
import com.github.lutzluca.btrbz.screen.slot.SlotClickContext;
import com.github.lutzluca.btrbz.screen.slot.SlotClickResult;
import com.github.lutzluca.btrbz.screen.slot.SlotHookRegistry;
import com.github.lutzluca.btrbz.screen.slot.SlotRenderContext;
import com.github.lutzluca.btrbz.screen.slot.SlotView;
import com.github.lutzluca.btrbz.utils.GameUtils;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import org.jetbrains.annotations.Nullable;

/** Product-page entry to the shared Alerts editor. */
public final class AlertShortcut implements DisplaySlotHook {
    private static final int ALERT_SLOT = 0;
    private static final Identifier BELL_MODEL = Identifier.fromNamespaceAndPath(BtrBz.MOD_ID, "alert_bell");

    private final BazaarProductContext productContext;
    private final Predicate<String> canTradeOnBazaar;
    private final BiFunction<Screen, IndexedProduct, AlertScreen> createScreen;
    private @Nullable ItemStack displayStack;

    public AlertShortcut(
        BazaarProductContext productContext,
        Predicate<String> canTradeOnBazaar,
        BiFunction<Screen, IndexedProduct, AlertScreen> createScreen
    ) {
        this.productContext = Objects.requireNonNull(productContext);
        this.canTradeOnBazaar = Objects.requireNonNull(canTradeOnBazaar);
        this.createScreen = Objects.requireNonNull(createScreen);
        SlotHookRegistry.register(this);
    }

    @Override
    public Set<BazaarMenuType> displayMenus() {
        return Set.of(BazaarMenuType.Item);
    }

    @Override
    public int displaySlotIndex() {
        return ALERT_SLOT;
    }

    @Override
    public boolean matches(SlotView view) {
        var opened = this.productContext.openedProduct();
        return view.slotIdx() == ALERT_SLOT
            && !view.playerInventorySlot()
            && ConfigStore.get().config().alert.enabled
            && view.getCurrInfo().inMenu(BazaarMenuType.Item)
            && opened != null
            && this.canTradeOnBazaar.test(opened.productId());
    }

    @Override
    public ItemStack createDisplayStack(SlotRenderContext context) {
        if (this.displayStack == null || this.displayStack.isEmpty() || this.displayStack.getCount() != 1) {
            var item = new ItemStack(Items.PAPER);
            item.set(DataComponents.ITEM_MODEL, BELL_MODEL);
            item.set(DataComponents.CUSTOM_NAME,
                Component.literal("Open Alerts").withStyle(style -> style.withItalic(false)));
            item.set(DataComponents.LORE, new ItemLore(List.of(
                Component.literal("Create or manage price and liquidity alerts")
                    .withStyle(UiStyles.muted().withItalic(false)))));
            this.displayStack = item;
        }
        return this.displayStack;
    }

    @Override
    public SlotClickResult onClick(SlotClickContext context) {
        var product = this.productContext.openedProduct();
        if (product == null) {
            return SlotClickResult.Pass;
        }

        GameUtils.setScreen(this.createScreen.apply(context.view().getCurrInfo().getScreen(), product));
        return SlotClickResult.Consume;
    }
}
