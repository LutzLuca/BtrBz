package com.github.lutzluca.btrbz.core.ui.style;

/**
 * Clean v1 semantic design tokens: surfaces, high-contrast text tiers, Hypixel market roles,
 * explicit interactive states, and layout density.
 *
 * <p>Kept as an immutable record so future theming can swap tokens cleanly without touching views.</p>
 */
public final class UiTokens {
    private static Theme current = createDefault();

    private UiTokens() {}

    public static Theme current() {
        return current;
    }

    public static Colors colors() {
        return current.colors();
    }

    public static Density density() {
        return current.density();
    }

    public static Theme createDefault() {
        var colors = new Colors(
            // Surfaces (BtrBz Dark: calm neutral charcoal with muted slate-blue selection)
            0xF018181A, // panelBackground (94% opaque)
            0xFF18181A, // surface
            0xFF1E1F23, // surfaceSubtle (sidebars, sub-cards, quote strips)
            0xFF27292E, // surfaceRaised
            0xFF343740, // surfaceHover
            0xFF394457, // surfaceSelected (muted slate-blue lift, clearly distinct from hover)
            0xFF1C1D21, // surfaceDisabled
            0xB00B0B0D, // scrim

            // Borders & dividers (opaque neutral graphite)
            0xFF3A3D45, // border
            0xFF2C2E35, // borderSubtle (quiet inner card borders)
            0xFF565B68, // borderHover
            0xFF62738E, // borderSelected (muted slate-blue selected outline)
            0xFF303239, // divider
            0xFFB8CCEF, // focusRing (calm light slate-blue focus ring)

            // Text tiers (crisp neutral hierarchy on dark charcoal)
            0xFFF3F3F5, // textPrimary
            0xFFC8C8CE, // textSecondary
            0xFF9E9EA8, // textMuted
            0xFF686870, // textDisabled

            // Interactive accent (muted slate-blue)
            0xFFA5B9DB, // accent
            0xFFBDCEEA, // accentHover
            0xFF16181D, // onAccent

            // Hypixel Bazaar semantics, harmonized with classic Minecraft formatting colors
            0xFF55E86A, // buyOrder (vivid green next to MC green 0x55FF55)
            0xFFFFAA00, // sellOffer (MC gold 0xFFAA00)
            0xFFFFD147, // money (vivid coin gold between MC gold and MC yellow)

            // Status semantics
            0xFF55E86A, // success (Best / Filled)
            0xFFFF5A5A, // warning (Undercut / Near limit, matches the MC red Undercut tooltip)
            0xFFFF4752, // error (Expired / Over limit)
            0xFF55B8FF, // matched (Matched order)
            0xFF9E9EA8, // unknown

            // Row & track states
            0x1AFFFFFF, // rowHover
            0x24FFFFFF, // rowSelected / drag
            0x16FF6B72, // undercutRowTint
            0xFF2A2A30, // progressTrack
            0xCC8E8E98  // scrollbar
        );

        var density = new Density(
            4, // panelRadius
            3, // controlRadius
            8, // panelPadX
            7, // panelPadY
            8, // sectionGap
            4, // lineGap
            3, // listGap
            5, // rowPadX
            16, // compactControlHeight
            20, // controlHeight
            3, // scrollbarThickness
            2  // scrollbarGap
        );

        return new Theme(colors, density);
    }

    public record Theme(Colors colors, Density density) {}

    public static int withAlpha(int argb, double opacity) {
        int alpha = (int) Math.round(Math.clamp(opacity, 0.0, 1.0) * 255.0);
        return (alpha << 24) | (argb & 0x00FFFFFF);
    }

    public record Colors(
        int panelBackground,
        int surface,
        int surfaceSubtle,
        int surfaceRaised,
        int surfaceHover,
        int surfaceSelected,
        int surfaceDisabled,
        int scrim,
        int border,
        int borderSubtle,
        int borderHover,
        int borderSelected,
        int divider,
        int focusRing,
        int textPrimary,
        int textSecondary,
        int textMuted,
        int textDisabled,
        int accent,
        int accentHover,
        int onAccent,
        int buyOrder,
        int sellOffer,
        int money,
        int success,
        int warning,
        int error,
        int matched,
        int unknown,
        int rowHover,
        int rowSelected,
        int undercutRowTint,
        int progressTrack,
        int scrollbar
    ) {}

    public record Density(
        int panelRadius,
        int controlRadius,
        int panelPadX,
        int panelPadY,
        int sectionGap,
        int lineGap,
        int listGap,
        int rowPadX,
        int compactControlHeight,
        int controlHeight,
        int scrollbarThickness,
        int scrollbarGap
    ) {}
}
