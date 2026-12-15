package com.github.lutzluca.btrbz.compat.mc;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;

/** Isolated input event construction and key-intent helpers across Minecraft versions. */
public final class InputCompat {
    private InputCompat() {}

    public static InputConstants.Type keyboardInputType() {
        //? if >= 26.3 {
        /*return InputConstants.Type.KEYBOARD;
        *///?} else {
        return InputConstants.Type.KEYSYM;
        //?}
    }

    public static MouseButtonEvent at(MouseButtonEvent event, double x, double y) {
        return new MouseButtonEvent(x, y, event.buttonInfo());
    }

    public static boolean isPrimaryClick(MouseButtonEvent event) {
        return event.button() == InputConstants.MOUSE_BUTTON_LEFT;
    }

    public static boolean isSecondaryClick(MouseButtonEvent event) {
        return event.button() == InputConstants.MOUSE_BUTTON_RIGHT;
    }

    public static boolean isConfirmKey(KeyEvent event) {
        return event.key() == InputConstants.KEY_RETURN
            || event.key() == InputConstants.KEY_SPACE
            || event.key() == InputConstants.KEY_NUMPADENTER;
    }

    public static boolean isEscapeKey(KeyEvent event) {
        return event.key() == InputConstants.KEY_ESCAPE;
    }

    public static boolean isTabKey(KeyEvent event) {
        return event.key() == InputConstants.KEY_TAB;
    }
}
