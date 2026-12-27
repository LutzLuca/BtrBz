package com.github.lutzluca.btrbz.core.commands;

import com.github.lutzluca.btrbz.core.alert.AlertManager;
import com.github.lutzluca.btrbz.core.config.ProfileConfig;
import com.github.lutzluca.btrbz.core.runtime.ProfileTracker;
import com.github.lutzluca.btrbz.core.trackedorders.TrackedOrderManager;
import com.github.lutzluca.btrbz.core.widgets.WidgetRuntime;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.neu.NeuIndexService;
import com.github.lutzluca.btrbz.data.npc.NpcPricingService;
import com.github.lutzluca.btrbz.utils.Notifier;
import java.util.function.Consumer;
import java.util.function.Function;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.minecraft.network.chat.Component;

public class Commands {

    public static void registerAll(
        BazaarData bazaarData,
        NeuIndexService neuIndex,
        NpcPricingService npcPricing,
        WidgetRuntime widgetRuntime,
        TrackedOrderManager orderManager,
        ProfileConfig profileConfig,
        ProfileTracker profileTracker,
        AlertManager alertManager,
        Runnable openAlertScreen,
        Runnable openProfileManagement,
        Runnable openPresetSetsScreen,
        Consumer<String> openItemInfo,
        Runnable openConfigScreen,
        Function<Boolean, String> setEnabled
    ) {
        var rootCommand = ClientCommands.literal("btrbz").executes(_ -> {
            openConfigScreen.run();
            return 1;
        });
        rootCommand.then(ClientCommands.literal("enable").executes(context -> {
            context.getSource().sendFeedback(Notifier.prefix().append(Component.literal(setEnabled.apply(true))));
            return 1;
        }));
        rootCommand.then(ClientCommands.literal("disable").executes(context -> {
            context.getSource().sendFeedback(Notifier.prefix().append(Component.literal(setEnabled.apply(false))));
            return 1;
        }));
        rootCommand.then(WidgetCommand.build(widgetRuntime));
        rootCommand.then(AlertCommand.build(openAlertScreen, alertManager));
        rootCommand.then(ItemInfoCommand.build(openItemInfo));
        rootCommand.then(DataCommand.build(bazaarData.catalog(), neuIndex, npcPricing));
        rootCommand.then(TrackedOrderCommand.build(orderManager));
        rootCommand.then(ProfileCommand.build(profileConfig, profileTracker, openProfileManagement));
        rootCommand.then(TaxCommand.build(profileConfig));
        rootCommand.then(PresetCommand.build(widgetRuntime, profileConfig, openPresetSetsScreen));

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
            dispatcher.register(rootCommand);
        });
    }
}
