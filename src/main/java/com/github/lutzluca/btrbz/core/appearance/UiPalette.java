package com.github.lutzluca.btrbz.core.appearance;

import com.github.lutzluca.btrbz.core.ui.style.UiTokens;

/** Immutable semantic palette derived from UiTokens. */
public record UiPalette(
    int surface, int surfaceRaised, int outline,
    int textPrimary, int textSecondary, int textMuted, int accent, int onAccent,
    int success, int warning, int error,
    int money, int buy, int sell,
    int best, int matched, int undercut, int filled, int expired, int unknown,
    int panelBackground, int screenBackdrop, int rowHover, int rowDrag,
    int undercutRow, int progressTrack, int progressFill, int scrollbar,
    ButtonColors buttons
) {
    public static UiPalette fromTokens(UiTokens.Colors colors) {
        var buttons = new ButtonColors(
            colors.surfaceRaised(),
            colors.surfaceHover(),
            colors.surfaceSelected(),
            colors.surfaceHover(),
            colors.accent(),
            colors.accentHover(),
            colors.surfaceDisabled(),
            colors.borderHover(),
            colors.textPrimary(),
            colors.onAccent(),
            colors.textDisabled());

        return new UiPalette(
            colors.surface(),
            colors.surfaceRaised(),
            colors.border(),
            colors.textPrimary(),
            colors.textSecondary(),
            colors.textMuted(),
            colors.accent(),
            colors.onAccent(),
            colors.success(),
            colors.warning(),
            colors.error(),
            colors.money(),
            colors.buyOrder(),
            colors.sellOffer(),
            colors.success(),
            colors.matched(),
            colors.warning(),
            colors.sellOffer(),
            colors.error(),
            colors.unknown(),
            colors.panelBackground(),
            colors.scrim(),
            colors.rowHover(),
            colors.rowSelected(),
            colors.undercutRowTint(),
            colors.progressTrack(),
            colors.success(),
            colors.scrollbar(),
            buttons);
    }

    public static int alpha(int color, double opacity) {
        return UiTokens.withAlpha(color, opacity);
    }

    public static int blend(int background, int foreground, double amount) {
        double t = Math.clamp(amount, 0.0, 1.0);
        int red = (int) Math.round((background >> 16 & 255) * (1 - t) + (foreground >> 16 & 255) * t);
        int green = (int) Math.round((background >> 8 & 255) * (1 - t) + (foreground >> 8 & 255) * t);
        int blue = (int) Math.round((background & 255) * (1 - t) + (foreground & 255) * t);
        return 0xFF000000 | red << 16 | green << 8 | blue;
    }

    public record ButtonColors(
        int background, int hovered, int selected, int selectedHovered,
        int primary, int primaryHovered, int disabled, int borderHovered,
        int text, int primaryText, int disabledText
    ) {}
}
