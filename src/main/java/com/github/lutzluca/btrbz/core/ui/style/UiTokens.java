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
            // Surfaces (BtrBz Dark: calm neutral charcoal elevation steps)
            0xF018181A, // panelBackground (94% opaque)
            0xFF18181A, // surface
            0xFF1E1E22, // surfaceSubtle (sidebars, sub-cards, quote strips)
            0xFF232326, // surfaceRaised
            0xFF2B2B31, // surfaceHover
            0xFF3A3428, // surfaceSelected (warm charcoal-amber lift, clearly distinct from hover)
            0xFF1C1C1F, // surfaceDisabled
            0xB00B0B0D, // scrim

            // Borders & dividers (opaque neutral graphite)
            0xFF3A3A40, // border
            0xFF2D2D34, // borderSubtle (quiet inner card borders)
            0xFF56565F, // borderHover
            0xFF303037, // divider
            0xFFFFAA00, // focusRing (BtrBz amber accent)

            // Text tiers (crisp neutral hierarchy on dark charcoal)
            0xFFF3F3F5, // textPrimary
            0xFFC8C8CE, // textSecondary
            0xFF9E9EA8, // textMuted
            0xFF686870, // textDisabled

            // Interactive accent (BtrBz gold/amber)
            0xFFFFAA00, // accent
            0xFFFFC145, // accentHover
            0xFF161618, // onAccent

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
