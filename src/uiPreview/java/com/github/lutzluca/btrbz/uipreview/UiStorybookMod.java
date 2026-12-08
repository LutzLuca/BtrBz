package com.github.lutzluca.btrbz.uipreview;

import com.github.lutzluca.btrbz.utils.GameUtils;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.component.DataComponentInitializers;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.network.chat.Component;

/** Dev-only entrypoint for :runUiStorybook. */
public final class UiStorybookMod implements ClientModInitializer {
    private boolean openedOnce;

    @Override
    public void onInitializeClient() {
        if (!Boolean.getBoolean("btrbz.uiStorybook")) {
            return;
        }

        ClientLifecycleEvents.CLIENT_STARTED.register(_ -> {
            //? if >=26.3 {
            /*var pending = BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(VanillaRegistries.createWorldLookup());
            *///?} else
            var pending = BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(VanillaRegistries.createLookup());
            pending.forEach(DataComponentInitializers.PendingComponents::apply);
        });

        ScreenEvents.AFTER_INIT.register((_, screen, _, _) -> {
            if (!(screen instanceof TitleScreen)) {
                return;
            }
            Screens.getWidgets(screen).add(Button.builder(
                Component.literal("UI Storybook"),
                _ -> GameUtils.setScreen(new UiStorybookScreen(screen)))
                .bounds(8, 8, 96, 20)
                .build());
            if (!this.openedOnce) {
                this.openedOnce = true;
                Minecraft.getInstance().execute(() -> GameUtils.setScreen(new UiStorybookScreen(screen)));
            }
        });
    }
}
