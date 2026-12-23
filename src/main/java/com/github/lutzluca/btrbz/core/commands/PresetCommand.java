package com.github.lutzluca.btrbz.core.commands;

import com.github.lutzluca.btrbz.core.appearance.UiColor;
import com.github.lutzluca.btrbz.core.config.ConfigStore;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.widgets.WidgetRuntime;
import com.github.lutzluca.btrbz.core.widgets.presets.OrderPresetsComponent;
import com.github.lutzluca.btrbz.core.widgets.presets.OrderPresetsWidgetDefinition;
import com.github.lutzluca.btrbz.utils.GameUtils;
import com.github.lutzluca.btrbz.utils.Notifier;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.List;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.network.chat.ClickEvent.RunCommand;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent.ShowText;

public class PresetCommand {

    public static LiteralArgumentBuilder<FabricClientCommandSource> build(WidgetRuntime widgetRuntime) {
        return ClientCommands.literal("preset")
            .then(ClientCommands.literal("add").then(ClientCommands
                .argument(
                    "volume",
                    IntegerArgumentType.integer(1, GameUtils.GLOBAL_MAX_ORDER_VOLUME))
                .executes(ctx -> {
                    int volume = IntegerArgumentType.getInteger(ctx, "volume");
                    boolean added = mutateVolumes(
                        widgetRuntime,
                        "preset volume added by command",
                        volumes -> OrderPresetsComponent.addVolume(volumes, volume));

                    if (added) {
                        Notifier.notifyPlayer(Notifier
                            .prefix()
                            .append(Component.literal("Added preset ").withStyle(UiStyles.label()))
                            .append(Component
                                .literal(String.valueOf(volume))
                                .withStyle(UiStyles.quantity())));
                    } else {
                        Notifier.notifyPlayer(Notifier
                            .prefix()
                            .append(Component.literal("Preset ").withStyle(UiStyles.label()))
                            .append(Component
                                .literal(String.valueOf(volume))
                                .withStyle(UiStyles.quantity()))
                            .append(Component
                                .literal(" already exists")
                                .withStyle(UiStyles.label())));
                    }

                    return 1;
                })))

            .then(ClientCommands
                .literal("remove")
                .then(ClientCommands
                    .argument("volume", IntegerArgumentType.integer())
                    .executes(ctx -> {
                        int volume = IntegerArgumentType.getInteger(ctx, "volume");
                        boolean removed = mutateVolumes(
                            widgetRuntime,
                            "preset volume removed by command",
                            volumes -> OrderPresetsComponent.removeVolume(volumes, volume));

                        if (removed) {
                            Notifier.notifyPlayer(Notifier
                                .prefix()
                                .append(Component.literal("Removed preset ").withStyle(UiStyles.label()))
                                .append(Component
                                    .literal(String.valueOf(volume))
                                    .withStyle(UiStyles.quantity())));
                        } else {
                            Notifier.notifyPlayer(Notifier
                                .prefix()
                                .append(Component.literal("Preset ").withStyle(UiStyles.label()))
                                .append(Component
                                    .literal(String.valueOf(volume))
                                    .withStyle(UiStyles.color(UiColor.Error)))
                                .append(Component.literal(" not found").withStyle(UiStyles.label())));
                        }

                        return 1;
                    })))

            .then(ClientCommands.literal("list").executes(ctx -> {
                var presets = OrderPresetsComponent.normalizeConfiguredVolumes(
                    ConfigStore.get().config().widgets.orderPresets.volumes);

                if (presets.isEmpty()) {
                    Notifier.notifyPlayer(Notifier
                        .prefix()
                        .append(Component.literal("No presets configured").withStyle(UiStyles.label())));
                    return 1;
                }

                var builder = Notifier
                    .prefix()
                    .append(Component.literal("Order Presets (").withStyle(UiStyles.heading()))
                    .append(Component
                        .literal(String.valueOf(presets.size()))
                        .withStyle(UiStyles.quantity()))
                    .append(Component.literal("):").withStyle(UiStyles.heading()))
                    .append(Component.literal("\n"));

                for (int i = 0; i < presets.size(); i++) {
                    if (i > 0) {
                        builder.append(Component.literal("  ").withStyle(UiStyles.muted()));
                    }
                    int volume = presets.get(i);

                    builder.append(Component.literal(String.valueOf(volume)).withStyle(UiStyles.quantity()));
                    builder.append(Component.literal(" "));
                    builder.append(Component
                        .literal("[x]")
                        .withStyle(UiStyles.color(UiColor.Error))
                        .withStyle(style -> style
                            .withClickEvent(new RunCommand("/btrbz preset remove " + volume))
                            .withHoverEvent(new ShowText(Component.literal("Remove preset for " + volume)))));
                }

                Notifier.notifyPlayer(builder);
                return 1;
            }))

            .then(ClientCommands.literal("clear").executes(ctx -> {
                int count = OrderPresetsComponent.normalizeConfiguredVolumes(
                    ConfigStore.get().config().widgets.orderPresets.volumes).size();
                mutateVolumes(
                    widgetRuntime,
                    "preset volumes cleared by command",
                    OrderPresetsComponent::clearVolumes);

                Notifier.notifyPlayer(Notifier
                    .prefix()
                    .append(Component.literal("Cleared ").withStyle(UiStyles.label()))
                    .append(Component.literal(String.valueOf(count)).withStyle(UiStyles.quantity()))
                    .append(Component.literal(" preset(s)").withStyle(UiStyles.label())));

                return 1;
            }));
    }

    private static boolean mutateVolumes(
        WidgetRuntime widgetRuntime,
        String reason,
        Predicate<List<Integer>> mutation
    ) {
        boolean changed = ConfigStore.get().updateIfChanged(cfg -> mutation.test(cfg.widgets.orderPresets.volumes));
        if (changed) {
            widgetRuntime.invalidateWidgetContent(OrderPresetsWidgetDefinition.ID, reason);
        }
        return changed;
    }
}
