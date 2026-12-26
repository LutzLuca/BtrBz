package com.github.lutzluca.btrbz.core.commands;

import com.github.lutzluca.btrbz.core.appearance.UiColor;
import com.github.lutzluca.btrbz.core.config.ProfileConfig;
import com.github.lutzluca.btrbz.core.config.ProfileConfig.Scope;
import com.github.lutzluca.btrbz.core.config.ProfileConfig.WriteResult;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.widgets.WidgetRuntime;
import com.github.lutzluca.btrbz.core.widgets.presets.OrderPresetsComponent;
import com.github.lutzluca.btrbz.core.widgets.presets.OrderPresetsWidgetDefinition;
import com.github.lutzluca.btrbz.utils.GameUtils;
import com.github.lutzluca.btrbz.utils.Notifier;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.network.chat.ClickEvent.RunCommand;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent.ShowText;
import org.jetbrains.annotations.Nullable;

public class PresetCommand {

    public static LiteralArgumentBuilder<FabricClientCommandSource> build(
        WidgetRuntime widgetRuntime,
        ProfileConfig profileConfig
    ) {
        return ClientCommands.literal("preset")
            .then(ClientCommands.literal("add").then(ClientCommands
                .argument(
                    "volume",
                    IntegerArgumentType.integer(1, GameUtils.GLOBAL_MAX_ORDER_VOLUME))
                .executes(ctx -> {
                    int volume = IntegerArgumentType.getInteger(ctx, "volume");
                    var result = mutateVolumes(
                        widgetRuntime,
                        profileConfig,
                        "preset volume added by command",
                        volumes -> OrderPresetsComponent.addVolume(volumes, volume));

                    if (result.rejected()) {
                        notifyBlocked();
                        return 0;
                    }
                    if (result.applied()) {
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
                    .executes(ctx -> removeVolume(
                        widgetRuntime,
                        profileConfig,
                        IntegerArgumentType.getInteger(ctx, "volume"),
                        null))
                    .then(ClientCommands.argument("scope", StringArgumentType.word())
                        .executes(ctx -> removeVolume(
                            widgetRuntime,
                            profileConfig,
                            IntegerArgumentType.getInteger(ctx, "volume"),
                            StringArgumentType.getString(ctx, "scope"))))))

            .then(ClientCommands.literal("list").executes(ctx -> {
                var presets = OrderPresetsComponent.normalizeConfiguredVolumes(
                    profileConfig.effectiveOrderPresets().volumes());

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

                String scopeToken = scopeTokenFor(profileConfig.scope());
                for (int i = 0; i < presets.size(); i++) {
                    if (i > 0) {
                        builder.append(Component.literal("  ").withStyle(UiStyles.muted()));
                    }
                    int volume = presets.get(i);

                    builder.append(Component.literal(String.valueOf(volume)).withStyle(UiStyles.quantity()));
                    if (scopeToken != null) {
                        builder.append(Component.literal(" "));
                        builder.append(Component
                            .literal("[x]")
                            .withStyle(UiStyles.color(UiColor.Error))
                            .withStyle(style -> style
                                .withClickEvent(new RunCommand("/btrbz preset remove " + volume + " " + scopeToken))
                                .withHoverEvent(new ShowText(Component.literal("Remove preset for " + volume)))));
                    }
                }

                Notifier.notifyPlayer(builder);
                return 1;
            }))

            .then(ClientCommands.literal("clear").executes(ctx -> {
                int count = OrderPresetsComponent.normalizeConfiguredVolumes(
                    profileConfig.effectiveOrderPresets().volumes()).size();
                var result = mutateVolumes(
                    widgetRuntime,
                    profileConfig,
                    "preset volumes cleared by command",
                    OrderPresetsComponent::clearVolumes);

                if (result.rejected()) {
                    notifyBlocked();
                    return 0;
                }

                Notifier.notifyPlayer(Notifier
                    .prefix()
                    .append(Component.literal("Cleared ").withStyle(UiStyles.label()))
                    .append(Component.literal(String.valueOf(count)).withStyle(UiStyles.quantity()))
                    .append(Component.literal(" preset(s)").withStyle(UiStyles.label())));

                return 1;
            }));
    }

    private static int removeVolume(
        WidgetRuntime widgetRuntime,
        ProfileConfig profileConfig,
        int volume,
        @Nullable String rawScope
    ) {
        WriteResult result;
        if (rawScope == null) {
            result = mutateVolumes(
                widgetRuntime,
                profileConfig,
                "preset volume removed by command",
                volumes -> OrderPresetsComponent.removeVolume(volumes, volume));
        } else {
            var expectedScope = parseScopeToken(rawScope);
            if (expectedScope.isEmpty()) {
                notifyStaleScope();
                return 0;
            }
            result = profileConfig.mutateOrderPresetsFor(
                expectedScope.get(),
                data -> OrderPresetsComponent.removeVolume(data.volumes(), volume));
            if (result.applied()) {
                widgetRuntime.invalidateWidgetContent(
                    OrderPresetsWidgetDefinition.ID,
                    "preset volume removed by command");
            }
        }
        if (result == WriteResult.StaleScope) {
            notifyStaleScope();
            return 0;
        }
        if (result.rejected()) {
            notifyBlocked();
            return 0;
        }
        if (result.applied()) {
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
    }

    private static void notifyBlocked() {
        Notifier.notifyPlayer(Notifier.prefix().append(Component.literal(
            "Cannot modify presets while SkyBlock profile verification is pending.")
            .withStyle(UiStyles.color(UiColor.Warning))));
    }

    private static void notifyStaleScope() {
        Notifier.notifyPlayer(Notifier.prefix().append(Component.literal(
            "Active profile changed. Run /btrbz preset list again to edit the current profile.")
            .withStyle(UiStyles.color(UiColor.Warning))));
    }

    private static @Nullable String scopeTokenFor(Scope scope) {
        return switch (scope) {
            case Scope.Verified verified -> verified.profileId().toString();
            case Scope.OutsideSkyBlock _ -> "shared";
            case Scope.Unverified _ -> null;
        };
    }

    private static Optional<Scope> parseScopeToken(String token) {
        if ("shared".equalsIgnoreCase(token)) {
            return Optional.of(Scope.OutsideSkyBlock.INSTANCE);
        }
        try {
            return Optional.of(new Scope.Verified(UUID.fromString(token)));
        } catch (IllegalArgumentException _) {
            return Optional.empty();
        }
    }

    private static WriteResult mutateVolumes(
        WidgetRuntime widgetRuntime,
        ProfileConfig profileConfig,
        String reason,
        Predicate<List<Integer>> mutation
    ) {
        var result = profileConfig.mutateOrderPresets(data -> mutation.test(data.volumes()));
        if (result.applied()) {
            widgetRuntime.invalidateWidgetContent(OrderPresetsWidgetDefinition.ID, reason);
        }
        return result;
    }
}
