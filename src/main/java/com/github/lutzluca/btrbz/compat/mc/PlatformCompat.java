package com.github.lutzluca.btrbz.compat.mc;

//? if >= 26.3 {
/*import com.mojang.blaze3d.Blaze3D;
*///?} else {
import net.minecraft.util.Util;
//?}
import it.unimi.dsi.fastutil.booleans.BooleanConsumer;
import java.net.URI;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/** Isolated platform and external-link helpers across Minecraft versions. */
public final class PlatformCompat {
    private PlatformCompat() {}

    public static void openUri(URI uri) {
        //? if >= 26.3 {
        /*Blaze3D.openUri(uri);
        *///?} else {
        Util.getPlatform().openUri(uri);
        //?}
    }

    public static ConfirmLinkScreen confirmLinkScreen(BooleanConsumer callback, URI uri, boolean trusted) {
        return new CrossVersionConfirmLinkScreen(callback, uri, trusted);
    }

    /** Base class using the ConfirmLinkScreen constructor shared by 26.2 and 26.3. */
    public static class CrossVersionConfirmLinkScreen extends ConfirmLinkScreen {
        public CrossVersionConfirmLinkScreen(BooleanConsumer callback, URI uri, boolean trusted) {
            super(
                callback,
                ConfirmLinkScreen.confirmMessage(trusted),
                Component.literal(uri.toString()),
                uri,
                trusted ? CommonComponents.GUI_CANCEL : CommonComponents.GUI_NO,
                trusted);
        }
    }
}
