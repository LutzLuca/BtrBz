package com.github.lutzluca.btrbz.core.commands;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.github.lutzluca.btrbz.core.alert.AlertManager;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;

public final class AlertCommand {
    private AlertCommand() {}

    public static LiteralArgumentBuilder<FabricClientCommandSource> build(
        Runnable openScreen,
        AlertManager manager
    ) {
        return ClientCommands.literal("alert").executes(_ -> {
            openScreen.run();
            return 1;
        }).then(ClientCommands.literal("dismiss").then(ClientCommands.argument("event", StringArgumentType.word())
            .executes(context -> {
                try {
                    boolean dismissed = manager.dismiss(
                        UUID.fromString(StringArgumentType.getString(context, "event")));
                    context.getSource().sendFeedback(Component.literal(
                        dismissed ? "Alert dismissed." : "This alert has already been dismissed."));
                    return 1;
                } catch (RuntimeException _) {
                    context.getSource().sendFeedback(Component.literal("Could not dismiss this alert."));
                    return 0;
                }
            })));
    }
}
