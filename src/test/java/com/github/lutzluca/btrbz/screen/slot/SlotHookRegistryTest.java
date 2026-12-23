package com.github.lutzluca.btrbz.screen.slot;

import com.github.lutzluca.btrbz.screen.ScreenTracker.BazaarMenuType;
import com.github.lutzluca.btrbz.screen.ScreenTracker.ScreenInfo;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("SlotHookRegistry dispatch")
final class SlotHookRegistryTest {

    @Test
    void registrationOrderAndConsumeStopSubsequentHooks() {
        var dispatcher = new SlotHookRegistry.SlotHookDispatcher();
        var calls = new ArrayList<String>();

        dispatcher.register(clickHook("first", true, SlotClickResult.Pass, calls));
        dispatcher.register(clickHook("second", true, SlotClickResult.Consume, calls));
        dispatcher.register(clickHook("third", true, SlotClickResult.Consume, calls));

        boolean consumed = dispatcher.handleClick(clickContext(13), true);

        Assertions.assertTrue(consumed);
        Assertions.assertEquals(List.of("first", "second"), calls);
    }

    @Test
    void hibernationSkipsMarketDependentHooksWhileKeepingLocalHooksActive() {
        var dispatcher = new SlotHookRegistry.SlotHookDispatcher();
        var calls = new ArrayList<String>();

        dispatcher.register(clickHook("market-required", true, SlotClickResult.Consume, calls));
        dispatcher.register(clickHook("local-only", false, SlotClickResult.Pass, calls));

        boolean consumedWhileHibernating = dispatcher.handleClick(clickContext(13), false);

        Assertions.assertFalse(consumedWhileHibernating);
        Assertions.assertEquals(List.of("local-only"), calls);

        calls.clear();
        boolean consumedWhileActive = dispatcher.handleClick(clickContext(13), true);

        Assertions.assertTrue(consumedWhileActive);
        Assertions.assertEquals(List.of("market-required"), calls);
    }

    @Test
    void mayProjectFiltersByMenuAndSlotBitmask() {
        var dispatcher = new SlotHookRegistry.SlotHookDispatcher();

        // Click-only hook does not implement DisplaySlotHook and never enables projection.
        dispatcher.register(clickHook("click-only", true, SlotClickResult.Pass, new ArrayList<>()));
        Assertions.assertFalse(dispatcher.mayProject(BazaarMenuType.Orders, 13));
        Assertions.assertFalse(dispatcher.mayProject(null, 13));

        // Scoped display hook projects only on its declared menu and slot.
        dispatcher.register(new DisplaySlotHook() {
            @Override
            public Set<BazaarMenuType> displayMenus() {
                return Set.of(BazaarMenuType.BuyOrderConfirmation);
            }

            @Override
            public int displaySlotIndex() {
                return 13;
            }

            @Override
            public boolean matches(SlotView view) {
                return true;
            }

            @Override
            public @Nullable ItemStack createDisplayStack(SlotRenderContext ctx) {
                return null;
            }
        });

        Assertions.assertTrue(dispatcher.mayProject(BazaarMenuType.BuyOrderConfirmation, 13));
        Assertions.assertFalse(dispatcher.mayProject(BazaarMenuType.BuyOrderConfirmation, 14));
        Assertions.assertFalse(dispatcher.mayProject(BazaarMenuType.Orders, 13));

        // Dynamic-slot display hook on Orders projects any slot on Orders only.
        dispatcher.register(new DisplaySlotHook() {
            @Override
            public Set<BazaarMenuType> displayMenus() {
                return Set.of(BazaarMenuType.Orders);
            }

            @Override
            public boolean matches(SlotView view) {
                return true;
            }

            @Override
            public @Nullable ItemStack createDisplayStack(SlotRenderContext ctx) {
                return null;
            }
        });

        Assertions.assertTrue(dispatcher.mayProject(BazaarMenuType.Orders, 0));
        Assertions.assertTrue(dispatcher.mayProject(BazaarMenuType.Orders, 47));
        Assertions.assertFalse(dispatcher.mayProject(BazaarMenuType.Main, 0));
    }

    @Test
    void displayStackDispatchRespectsOrderAndHibernation() {
        var dispatcher = new SlotHookRegistry.SlotHookDispatcher();
        var calls = new ArrayList<String>();

        dispatcher.register(displayHook("market-display", true, calls));
        dispatcher.register(displayHook("local-display", false, calls));

        var renderCtx = new SlotRenderContext(clickContext(13).view());
        dispatcher.getDisplayStack(renderCtx, false);
        Assertions.assertEquals(List.of("local-display"), calls);

        calls.clear();
        dispatcher.getDisplayStack(renderCtx, true);
        Assertions.assertEquals(List.of("market-display", "local-display"), calls);
    }

    @Test
    void acceptedClickObservationRunsOnlyWhenAllHooksPass() {
        var passDispatcher = new SlotHookRegistry.SlotHookDispatcher();
        var events = new ArrayList<String>();
        passDispatcher.register(clickHook("observer-pass", true, SlotClickResult.Pass, events));
        var ctx = clickContext(13);

        boolean passConsumed = passDispatcher.handleClick(ctx, true,
            accepted -> events.add("accepted:" + accepted.view().slotIdx()));
        Assertions.assertFalse(passConsumed);
        Assertions.assertEquals(List.of("observer-pass", "accepted:13"), events);

        var consumeDispatcher = new SlotHookRegistry.SlotHookDispatcher();
        events.clear();
        consumeDispatcher.register(clickHook("consumer", true, SlotClickResult.Consume, events));

        boolean consumed = consumeDispatcher.handleClick(ctx, true,
            accepted -> events.add("accepted:" + accepted.view().slotIdx()));
        Assertions.assertTrue(consumed);
        Assertions.assertEquals(List.of("consumer"), events);
    }

    private static DisplaySlotHook displayHook(String name, boolean requiresMarketData, List<String> calls) {
        return new DisplaySlotHook() {
            @Override
            public boolean requiresMarketData() {
                return requiresMarketData;
            }

            @Override
            public boolean matches(SlotView view) {
                return true;
            }

            @Override
            public @Nullable ItemStack createDisplayStack(SlotRenderContext ctx) {
                calls.add(name);
                return null;
            }
        };
    }

    private static SlotHook clickHook(
        String name,
        boolean requiresMarketData,
        SlotClickResult result,
        List<String> calls
    ) {
        return new SlotHook() {
            @Override
            public boolean requiresMarketData() {
                return requiresMarketData;
            }

            @Override
            public boolean matches(SlotView view) {
                return true;
            }

            @Override
            public SlotClickResult onClick(SlotClickContext ctx) {
                calls.add(name);
                return result;
            }
        };
    }

    private static SlotClickContext clickContext(int slotIndex) {
        var info = new ScreenInfo(null);
        var slot = new Slot(new SimpleContainer(54), slotIndex, 0, 0);
        var view = new SlotView(info, info, slot, null);
        return new SlotClickContext(view, ContainerInput.PICKUP, 0, new SlotInputModifiers(false, false, false));
    }
}
