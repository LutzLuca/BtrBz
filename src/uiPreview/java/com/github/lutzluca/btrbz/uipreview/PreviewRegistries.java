package com.github.lutzluca.btrbz.uipreview;

import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentInitializers;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.data.registries.VanillaRegistries;

/** Builds vanilla item data-component defaults for server-less UI previews across Minecraft versions. */
final class PreviewRegistries {
    private PreviewRegistries() {}

    static List<DataComponentInitializers.PendingComponents<?>> buildPendingComponents() {
        return BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(createLookup());
    }

    private static HolderLookup.Provider createLookup() {
        //? if >= 26.3 {
        /*return VanillaRegistries.createReloadableLookup(VanillaRegistries.createWorldLookup());
        *///?} else {
        return VanillaRegistries.createLookup();
        //?}
    }
}
