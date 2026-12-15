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
            // Surfaces (deep slate, explicit interactive states instead of muddy runtime blends)
            0xF0111823, // panelBackground (94% opaque)
            0xFF111823, // surface
            0xFF1B2635, // surfaceRaised
            0xFF233246, // surfaceHover
            0xFF22476B, // surfaceSelected
            0xFF151E2C, // surfaceDisabled
            0xB0090E16, // scrim

            // Borders & dividers (opaque tokens so controls read cleanly over any backdrop)
            0xFF34465C, // border
            0xFF567091, // borderHover
            0xFF222F40, // divider
            0xFF79C4FF, // focusRing

            // Text tiers (crisp readable contrast against dark slate)
            0xFFF4F7FC, // textPrimary
            0xFFC3CFDE, // textSecondary
            0xFFA6B7CD, // textMuted
            0xFF6B7C93, // textDisabled

            // Interactive accent
            0xFF79C4FF, // accent
            0xFF9CD4FF, // accentHover
            0xFF0E1722, // onAccent

            // Hypixel Bazaar semantics (Buy Order = green, Sell Offer = gold, neutral coins)
            0xFF70E3A0, // buyOrder
            0xFFFFD078, // sellOffer
            0xFFF7E4A6, // money (bright readable warm-neutral gold)

            // Status semantics (distinct from Buy Order green & paired with distinct icons)
            0xFF5CF2C2, // success (Best / Filled - fresh mint)
            0xFFFFD078, // warning (Undercut / Near limit)
            0xFFFF7A85, // error (Expired / Over limit)
            0xFF79C4FF, // matched (Matched order)
            0xFFA6B7CD, // unknown

            // Row & track states
            0x1AFFFFFF, // rowHover
            0x2E79C4FF, // rowSelected / drag
            0x14FF7A85, // undercutRowTint
            0xFF233043, // progressTrack
            0xCC8FA4BD  // scrollbar
        );

        var density = new Density(
            4, // panelRadius
            3, // controlRadius
            6, // panelPadX
            5, // panelPadY
            6, // sectionGap
            3, // lineGap
            2, // listGap
            4, // rowPadX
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
        int surfaceRaised,
        int surfaceHover,
        int surfaceSelected,
        int surfaceDisabled,
        int scrim,
        int border,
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
