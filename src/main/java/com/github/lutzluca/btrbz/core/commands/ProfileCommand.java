package com.github.lutzluca.btrbz.core.commands;

import com.github.lutzluca.btrbz.core.config.ConfigStore;
import com.github.lutzluca.btrbz.core.runtime.ProfileMode;
import com.github.lutzluca.btrbz.core.runtime.ProfileTracker;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.utils.Notifier;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.List;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.network.chat.Component;

public final class ProfileCommand {
    private static final List<String> MODE_SUGGESTIONS = List.of("auto", "normal", "ironman");

    public static LiteralArgumentBuilder<FabricClientCommandSource> build(ProfileTracker tracker) {
        return ClientCommands.literal("profile")
            .executes(context -> {
                context.getSource().sendFeedback(Notifier.prefix()
                    .append(Component.literal(tracker.status().description()).withStyle(UiStyles.label())));
                return 1;
            })
            .then(ClientCommands.literal("reset").executes(_ -> {
                tracker.forceReset();
                return 1;
            }))
            .then(ClientCommands.literal("mode")
                .executes(context -> {
                    context.getSource().sendFeedback(Notifier.prefix()
                        .append(Component.literal(tracker.status().description()).withStyle(UiStyles.label())));
                    return 1;
                })
                .then(ClientCommands.argument("mode", StringArgumentType.word())
                    .suggests((_, builder) -> {
                        for (String candidate : MODE_SUGGESTIONS) {
                            builder.suggest(candidate);
                        }
                        return builder.buildFuture();
                    })
                    .executes(context -> {
                        String raw = StringArgumentType.getString(context, "mode");
                        var parsed = ProfileMode.Preference.parse(raw);
                        if (parsed.isEmpty()) {
                            context.getSource().sendFeedback(Notifier.prefix().append(Component.literal(
                                "Unknown profile mode '" + raw + "'. Use auto, normal, or ironman.")
                                .withStyle(UiStyles.label())));
                            return 0;
                        }
                        var pref = parsed.get();
                        ConfigStore.get().updateIfChanged(cfg -> {
                            if (cfg.profileMode == pref) {
                                return false;
                            }
                            cfg.profileMode = pref;
                            return true;
                        });
                        tracker.refreshModePreference();
                        context.getSource().sendFeedback(Notifier.prefix().append(Component.literal(
                            "Profile mode set to " + pref.label()
                                + " (active: " + tracker.effectiveMode().label() + ").")
                            .withStyle(UiStyles.label())));
                        return 1;
                    })));
    }
}
