package com.github.lutzluca.btrbz.core.commands;

import com.github.lutzluca.btrbz.core.appearance.UiColor;
import com.github.lutzluca.btrbz.core.config.ProfileConfig;
import com.github.lutzluca.btrbz.core.config.ProfileConfig.Scope;
import com.github.lutzluca.btrbz.core.config.ProfileConfig.WriteResult;
import com.github.lutzluca.btrbz.core.runtime.ProfileMode;
import com.github.lutzluca.btrbz.core.runtime.ProfileTracker;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.utils.Notifier;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

public final class ProfileCommand {
    public static final String DETECTED_IRONMAN_SCOPE_TOKEN = "detected-ironman";
    private static final List<String> MODE_SUGGESTIONS = List.of("auto", "normal", "ironman");

    private ProfileCommand() {}

    public static LiteralArgumentBuilder<FabricClientCommandSource> build(
        ProfileConfig profileConfig,
        ProfileTracker tracker,
        Runnable openProfileManagement
    ) {
        return ClientCommands.literal("profile")
            .executes(_ -> {
                openProfileManagement.run();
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
                    .executes(context -> setMode(
                        context.getSource(),
                        profileConfig,
                        tracker,
                        StringArgumentType.getString(context, "mode"),
                        null))
                    .then(ClientCommands.argument("scope", StringArgumentType.word())
                        .executes(context -> setMode(
                            context.getSource(),
                            profileConfig,
                            tracker,
                            StringArgumentType.getString(context, "mode"),
                            StringArgumentType.getString(context, "scope"))))))
            .then(ClientCommands.literal("legacy")
                .then(ClientCommands.literal("apply")
                    .then(ClientCommands.argument("profileId", StringArgumentType.word())
                        .executes(context -> applyLegacy(
                            profileConfig,
                            tracker,
                            StringArgumentType.getString(context, "profileId")))))
                .then(ClientCommands.literal("dismiss").executes(context -> {
                    if (!profileConfig.hasLegacyProfile()) {
                        context.getSource().sendFeedback(Notifier.prefix().append(Component.literal(
                            "No previous BtrBz settings are available.").withStyle(UiStyles.label())));
                        return 0;
                    }
                    profileConfig.dismissLegacyPrompt();
                    context.getSource().sendFeedback(Notifier.prefix().append(Component.literal(
                        "Dismissed reminder. Previous settings remain available in /btrbz profile.")
                        .withStyle(UiStyles.label())));
                    return 1;
                })));
    }

    private static int setMode(
        FabricClientCommandSource source,
        ProfileConfig profileConfig,
        ProfileTracker tracker,
        String rawMode,
        @Nullable String rawScope
    ) {
        var parsed = ProfileMode.Preference.parse(rawMode);
        if (parsed.isEmpty()) {
            source.sendFeedback(Notifier.prefix().append(Component.literal(
                "Unknown profile mode '" + rawMode + "'. Use auto, normal, or ironman.")
                .withStyle(UiStyles.label())));
            return 0;
        }
        var pref = parsed.get();
        WriteResult result;
        if (rawScope == null) {
            result = profileConfig.setProfileMode(pref);
        } else if (DETECTED_IRONMAN_SCOPE_TOKEN.equalsIgnoreCase(rawScope)) {
            if (tracker.status().detectedMode().orElse(null) != ProfileMode.Ironman) {
                source.sendFeedback(Notifier.prefix().append(Component.literal(
                    "Active profile is no longer detected as Ironman. Run /btrbz profile mode to change it manually.")
                    .withStyle(UiStyles.color(UiColor.Warning))));
                return 0;
            }
            result = profileConfig.setProfileMode(pref);
        } else {
            UUID expectedId;
            try {
                expectedId = UUID.fromString(rawScope);
            } catch (IllegalArgumentException _) {
                source.sendFeedback(Notifier.prefix().append(Component.literal(
                    "Active profile changed. Run /btrbz profile mode to change the current profile.")
                    .withStyle(UiStyles.color(UiColor.Warning))));
                return 0;
            }
            result = profileConfig.setProfileModeFor(new Scope.Verified(expectedId), pref);
        }
        if (result == WriteResult.StaleScope) {
            source.sendFeedback(Notifier.prefix().append(Component.literal(
                "Active profile changed. Run /btrbz profile mode to change the current profile.")
                .withStyle(UiStyles.color(UiColor.Warning))));
            return 0;
        }
        if (result.rejected()) {
            source.sendFeedback(Notifier.prefix().append(Component.literal(
                "Your SkyBlock profile hasn't been confirmed yet. Run /profileid, then try again.")
                .withStyle(UiStyles.color(UiColor.Warning))));
            return 0;
        }
        tracker.refreshModePreference();
        source.sendFeedback(Notifier.prefix().append(Component.literal(
            "Profile mode set to " + pref.label()
                + " for " + profileConfig.scopeDescription()
                + " (active: " + tracker.effectiveMode().label() + ").")
            .withStyle(UiStyles.label())));
        return 1;
    }

    private static int applyLegacy(ProfileConfig profileConfig, ProfileTracker tracker, String rawUuid) {
        if (!profileConfig.hasLegacyProfile()) {
            Notifier.notifyPlayer(Notifier.prefix().append(Component.literal(
                "No previous BtrBz settings are available.").withStyle(UiStyles.label())));
            return 0;
        }
        UUID expectedId;
        try {
            expectedId = UUID.fromString(rawUuid);
        } catch (IllegalArgumentException _) {
            return 0;
        }
        var activeId = profileConfig.verifiedProfileId();
        if (activeId.isEmpty()) {
            Notifier.notifyPlayer(Notifier.prefix().append(Component.literal(
                "Your SkyBlock profile hasn't been confirmed yet. Run /profileid, then try again.")
                .withStyle(UiStyles.color(UiColor.Warning))));
            return 0;
        }
        if (!activeId.get().equals(expectedId)) {
            Notifier.notifyPlayer(Notifier.prefix().append(Component.literal(
                "Active profile changed. Open /btrbz profile to copy your previous settings to "
                    + profileConfig.displayLabel(activeId.get()) + ".")
                .withStyle(UiStyles.color(UiColor.Warning))));
            return 0;
        }
        if (profileConfig.importLegacyToProfile(activeId.get())) {
            tracker.refreshModePreference();
            Notifier.notifyPlayer(Notifier.prefix().append(Component.literal(
                "Applied previous BtrBz settings to " + profileConfig.displayLabel(activeId.get())
                    + ". Your backup stays available under /btrbz profile.")
                .withStyle(UiStyles.color(UiColor.Success))));
            return 1;
        }
        return 0;
    }
}
