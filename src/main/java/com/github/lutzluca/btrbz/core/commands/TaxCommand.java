package com.github.lutzluca.btrbz.core.commands;

import com.github.lutzluca.btrbz.core.appearance.UiColor;
import com.github.lutzluca.btrbz.core.config.ProfileConfig;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.utils.Notifier;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import java.util.List;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.network.chat.Component;

public class TaxCommand {

    private static final SuggestionProvider<FabricClientCommandSource> RATE_SUGGESTIONS = (ctx, builder) -> {
        List<String> validRates = List.of("1.0", "1.125", "1.25");
        for (String rate : validRates) {
            if (rate.startsWith(builder.getRemainingLowerCase())) {
                builder.suggest(rate);
            }
        }
        return builder.buildFuture();
    };

    public static LiteralArgumentBuilder<FabricClientCommandSource> build(ProfileConfig profileConfig) {
        return ClientCommands.literal("tax")
            .then(ClientCommands
                .literal("set")
                .then(ClientCommands
                    .argument("rate", FloatArgumentType.floatArg())
                    .suggests(RATE_SUGGESTIONS)
                    .executes(ctx -> {
                        var rate = FloatArgumentType.getFloat(ctx, "rate");

                        if (!List.of(1.25F, 1.125F, 1.0F).contains(rate)) {
                            var msg = Notifier
                                .prefix()
                                .append(Component.literal("Invalid rate")
                                    .withStyle(UiStyles.color(UiColor.Error)))
                                .append(Component
                                    .literal(" (" + rate + ")")
                                    .withStyle(UiStyles.muted()))
                                .append(Component.literal(": must be ").withStyle(UiStyles.label()))
                                .append(Component.literal("1, 1.125").withStyle(UiStyles.quantity()))
                                .append(Component.literal(", or ").withStyle(UiStyles.label()))
                                .append(Component.literal("1.25").withStyle(UiStyles.quantity()))
                                .append(Component
                                    .literal(
                                        " depending on your Bazaar Flipper level in the Community Shop")
                                    .withStyle(UiStyles.label()));

                            Notifier.notifyPlayer(msg);
                            return 1;
                        }

                        var result = profileConfig.setTax(rate);
                        if (result.rejected()) {
                            Notifier.notifyPlayer(Notifier.prefix().append(Component.literal(
                                "Your SkyBlock profile hasn't been confirmed yet. Run /profileid, then try again.")
                                .withStyle(UiStyles.color(UiColor.Warning))));
                            return 0;
                        }
                        Notifier.notifyPlayer(Notifier
                            .prefix()
                            .append(Component
                                .literal("Successfully set tax rate to ")
                                .withStyle(UiStyles.label()))
                            .append(Component.literal(rate + "%").withStyle(UiStyles.quantity()))
                            .append(Component.literal(" (" + profileConfig.scopeDescription() + ")")
                                .withStyle(UiStyles.muted())));
                        return 1;
                    })))

            .then(ClientCommands.literal("show").executes(ctx -> {
                Notifier.notifyPlayer(Notifier
                    .prefix()
                    .append(Component.literal("Your tax rate is ").withStyle(UiStyles.label()))
                    .append(Component
                        .literal(profileConfig.effectiveTax() + "%")
                        .withStyle(UiStyles.quantity()))
                    .append(Component.literal(" (" + profileConfig.scopeDescription() + ")")
                        .withStyle(UiStyles.muted())));
                return 1;
            }));
    }
}
