package com.github.lutzluca.btrbz.core.widgets.presets;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.github.lutzluca.btrbz.cache.CacheRevisions;
import com.github.lutzluca.btrbz.core.widgets.presets.OrderPresetsComponent.PresetState;
import com.github.lutzluca.btrbz.core.widgets.cache.ClipboardTracker;
import com.github.lutzluca.btrbz.core.widgets.cache.PurseTracker;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.screen.BazaarProductContext;
import com.github.lutzluca.btrbz.screen.ScreenInventoryTracker;
import com.github.lutzluca.btrbz.screen.ScreenTracker.BazaarMenuType;
import com.github.lutzluca.btrbz.screen.ScreenTracker.ScreenInfo;
import com.github.lutzluca.btrbz.utils.GameUtils;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class OrderPresetsComponentTest {
    @BeforeAll
    static void bootstrapItems() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static OrderPresetsComponent openVolumeMenu() {
        var data = new BazaarData();
        var clipboard = new ClipboardTracker(() -> "");
        clipboard.initialize();
        var config = new OrderPresetsWidgetConfig();
        var presets = new OrderPresetsComponent(data, new BazaarProductContext(data), clipboard,
            new PurseTracker(Optional::empty), () -> config, () -> {});
        presets.onScreenSwitch(menu(BazaarMenuType.BuyOrderSetupVolume), menu(BazaarMenuType.Item));
        return presets;
    }

    @Test
    void tracksLateAndRevisedLimitsOnlyForTheOpenQuantityMenu() {
        var presets = openVolumeMenu();
        var tracker = new ScreenInventoryTracker();
        tracker.setOnLoaded(presets::onVolumeMenuLoaded);
        tracker.onOpenScreen(new ClientboundOpenScreenPacket(1, MenuType.GENERIC_9x4,
            Component.literal("How many do you want?")));

        // A player inventory slot ends the initial load while the amount slot still has a placeholder.
        tracker.onSlotUpdate(amountSlot(16, "Loading..."));
        tracker.onSlotUpdate(new ClientboundContainerSetSlotPacket(1, 0, 36, ItemStack.EMPTY));
        Assertions.assertInstanceOf(PresetState.MaximumUnavailable.class, presets.currentPresets().getFirst());
        var unread = CacheRevisions.capture(presets.dataDependencies());

        tracker.onSlotUpdate(amountSlot(16, "Buy up to 256x."));
        Assertions.assertEquals(OptionalInt.of(256), presets.currentState().maximumVolume());
        Assertions.assertFalse(CacheRevisions.match(unread, presets.dataDependencies()));
        tracker.onSlotUpdate(amountSlot(15, "Buy up to 10x."));
        Assertions.assertEquals(OptionalInt.of(256), presets.currentState().maximumVolume());
        tracker.onSlotUpdate(amountSlot(16, "Buy up to 64x."));
        Assertions.assertEquals(OptionalInt.of(64), presets.currentState().maximumVolume());

        tracker.close();
        tracker.onSlotUpdate(amountSlot(16, "Buy up to 32x."));
        Assertions.assertEquals(OptionalInt.of(64), presets.currentState().maximumVolume());
    }

    private static ClientboundContainerSetSlotPacket amountSlot(int slot, String line) {
        var stack = new ItemStack(Holder.direct(Items.OAK_SIGN));
        stack.set(DataComponents.LORE, new ItemLore(List.of(Component.literal(line))));
        return new ClientboundContainerSetSlotPacket(1, 0, slot, stack);
    }

    @Test
    void pendingCancellationRetainsQuantityWorkflowButTransactionResetClearsIt() {
        var presets = openVolumeMenu();
        Assertions.assertTrue(presets.currentState().maximumVolume().isEmpty());
        var inventory = new ScreenInventoryTracker.Inventory(1, "How many do you want?", 36);
        inventory.items.put(16, amountSlot(16, "Buy up to 128x.").getItem());
        presets.onVolumeMenuLoaded(inventory);

        presets.cancelPendingPreset();

        Assertions.assertTrue(presets.inTransaction());
        Assertions.assertEquals(OptionalInt.of(128), presets.currentState().maximumVolume());

        presets.cancelTransaction();

        Assertions.assertFalse(presets.inTransaction());
        Assertions.assertTrue(presets.currentState().maximumVolume().isEmpty());
    }

    @Test
    void parsesHypixelMaximumVolumeLoreWithOrWithoutTrailingPeriodAndDisablesMaxUntilLoaded() {
        Assertions.assertEquals(OptionalInt.of(256), OrderPresetsComponent.readMaximumVolume(
            List.of("Buy Order Quantity", "Buy up to 256x.", "Click to specify!")));
        Assertions.assertEquals(OptionalInt.of(128), OrderPresetsComponent.readMaximumVolume(
            List.of("Buy up to 128x")));
        Assertions.assertEquals(OptionalInt.of(71_680), OrderPresetsComponent.readMaximumVolume(
            List.of("§7Buy up to §a71,680x.")));
        Assertions.assertTrue(OrderPresetsComponent.readMaximumVolume(List.of("Buy up to 0x.")).isEmpty());
        Assertions.assertTrue(OrderPresetsComponent.readMaximumVolume(List.of("Buy up to 99,999x.")).isEmpty());
        Assertions.assertTrue(OrderPresetsComponent.readMaximumVolume(List.of("Buy up to many.")).isEmpty());
        Assertions.assertTrue(OrderPresetsComponent.readMaximumVolume(List.of("Click to specify!")).isEmpty());

        var unread = OrderPresetsComponent.resolvePresets(
            List.of(64, 1024), OptionalInt.empty(), OptionalInt.empty(), Optional.of(10.0), Optional.of(50_000.0));
        Assertions.assertInstanceOf(PresetState.MaximumUnavailable.class, unread.getFirst());

        var capped = OrderPresetsComponent.resolvePresets(
            List.of(64, 1024), OptionalInt.of(256), OptionalInt.of(500), Optional.of(10.0), Optional.of(50_000.0));
        Assertions.assertEquals(List.of(
            new PresetState.Available(new OrderPreset.Maximum(), 256),
            new PresetState.Available(new OrderPreset.Fixed(64), 64)), capped);
    }

    @Test
    void normalizesDurableConfiguredVolumesAscending() {
        assertEquals(
            List.of(2, 10),
            OrderPresetsComponent.normalizeConfiguredVolumes(Arrays.asList(10, null, -1, 2, 10)));
    }

    @Test
    void volumeMutationHelpersNormalizeDeduplicateAndRejectInvalidValues() {
        var volumes = new ArrayList<>(Arrays.asList(128, 64, 64, -5));

        Assertions.assertFalse(OrderPresetsComponent.addVolume(volumes, 64));
        Assertions.assertTrue(OrderPresetsComponent.addVolume(volumes, 32));
        Assertions.assertEquals(List.of(32, 64, 128), volumes);
        Assertions.assertFalse(OrderPresetsComponent.addVolume(volumes, 64));
        Assertions.assertFalse(OrderPresetsComponent.addVolume(volumes, 0));
        Assertions.assertFalse(OrderPresetsComponent.addVolume(volumes, GameUtils.GLOBAL_MAX_ORDER_VOLUME + 1));

        Assertions.assertTrue(OrderPresetsComponent.removeVolume(volumes, 64));
        Assertions.assertEquals(List.of(32, 128), volumes);
        Assertions.assertFalse(OrderPresetsComponent.removeVolume(volumes, 999));

        Assertions.assertTrue(OrderPresetsComponent.clearVolumes(volumes));
        Assertions.assertTrue(volumes.isEmpty());
        Assertions.assertFalse(OrderPresetsComponent.clearVolumes(volumes));
    }

    @Test
    void rendersMaximumClipboardThenAscendingConfiguredVolumes() {
        var states = OrderPresetsComponent.resolvePresets(
            List.of(10, 2, 2_000), 1_000, OptionalInt.of(3),
            Optional.of(10.0), Optional.of(55.0));
        assertEquals(List.of(
            new PresetState.Available(new OrderPreset.Maximum(), 5),
            new PresetState.Available(new OrderPreset.Clipboard(3), 3),
            new PresetState.Available(new OrderPreset.Fixed(2), 2),
            new PresetState.InsufficientCoins(new OrderPreset.Fixed(10))), states);
    }

    @Test
    void keepsCapturedFixedValuesAvailableWithoutMarketPrice() {
        assertEquals(List.of(
            new PresetState.PriceUnavailable(new OrderPreset.Maximum()),
            new PresetState.Available(new OrderPreset.Fixed(2), 2)),
            OrderPresetsComponent.resolvePresets(
                List.of(2), 1_000, OptionalInt.empty(), Optional.empty(), Optional.empty()));
    }

    @Test
    void distinguishesMissingPurseAndInsufficientCoins() {
        assertEquals(List.of(
            new PresetState.PurseUnavailable(new OrderPreset.Maximum()),
            new PresetState.PurseUnavailable(new OrderPreset.Fixed(2))),
            OrderPresetsComponent.resolvePresets(
                List.of(2), 1_000, OptionalInt.empty(), Optional.of(10.0), Optional.empty()));
        assertEquals(List.of(
            new PresetState.CannotAffordSingleItem(new OrderPreset.Maximum(), 5.0),
            new PresetState.InsufficientCoins(new OrderPreset.Fixed(2))),
            OrderPresetsComponent.resolvePresets(
                List.of(2), 1_000, OptionalInt.empty(), Optional.of(10.0), Optional.of(5.0)));
    }

    private static ScreenInfo menu(BazaarMenuType menu) {
        return new ScreenInfo(null) {
            @Override
            public boolean inMenu(BazaarMenuType candidate) {
                return candidate == menu;
            }
        };
    }
}
