package com.github.lutzluca.btrbz.core.commands;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;

final class ItemInfoCommand {
    private ItemInfoCommand() {}

    static LiteralArgumentBuilder<FabricClientCommandSource> build(Consumer<String> open) {
        return ClientCommands.literal("info")
            .executes(_ -> {
                open.accept("");
                return 1;
            })
            .then(ClientCommands.argument("product", StringArgumentType.greedyString())
                .executes(context -> {
                    open.accept(StringArgumentType.getString(context, "product"));
                    return 1;
                }));
    }
}
