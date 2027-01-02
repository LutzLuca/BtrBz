package com.github.lutzluca.btrbz.core.ui;

import com.github.lutzluca.btrbz.core.appearance.UiColor;
import com.github.lutzluca.btrbz.core.appearance.UiPalette;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.utils.GameUtils;
import com.github.lutzluca.btrbz.utils.Utils;
import java.util.EnumMap;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

/** Shared semantic text roles and formatting backed by UiTokens. */
public final class UiStyles {
    private static final UiPalette PALETTE = UiPalette.fromTokens(UiTokens.colors());
    private static final EnumMap<UiColor, Style> ROLE_STYLES = buildRoleStyles();
    private static final Style PRIMARY = buildColorStyle(PALETTE.textPrimary());
    private static final Style LABEL = buildColorStyle(PALETTE.textSecondary());
    private static final Style MUTED = buildColorStyle(PALETTE.textMuted());
    private static final Style HEADING = PRIMARY.withBold(true);
    private static final Style ACTION = buildColorStyle(PALETTE.accent());
    private static final Style MOD_PREFIX = buildColorStyle(0xFFFFAA00);
    private static final Style MONEY = buildColorStyle(PALETTE.money());

    private UiStyles() {}

    private static EnumMap<UiColor, Style> buildRoleStyles() {
        var styles = new EnumMap<UiColor, Style>(UiColor.class);
        for (var role : UiColor.values()) {
            styles.put(role, buildColorStyle(role.color(PALETTE)));
        }
        return styles;
    }

    private static Style buildColorStyle(int argb) {
        return Style.EMPTY.withColor(argb & 0xFFFFFF).withBold(false).withUnderlined(false);
    }

    public static UiPalette palette() {
        return PALETTE;
    }

    public static UiPalette.ButtonColors buttons() {
        return PALETTE.buttons();
    }

    public static Component productName(String formattedName) {
        return productName(GameUtils.legacyFormattedComponent(formattedName), false);
    }

    public static Component productName(Component name, boolean abbreviateEnchanted) {
        int plainColor = PALETTE.textPrimary();
        boolean shorten = abbreviateEnchanted && name.getString().startsWith("Enchanted ");
        int prefixLength = "Enchanted ".length();
        if (!shorten) {
            return name.copy()
                .withStyle(style -> style.getColor() == null ? style.withColor(plainColor & 0xFFFFFF) : style);
        }
        var result = Component.empty().withStyle(PRIMARY);
        int[] skipped = {0};
        name.visit((style, text) -> {
            if (skipped[0] == 0 && !text.isEmpty()) {
                result.append(Component.literal("Ench. ").withStyle(style));
            }
            int remove = Math.min(text.length(), Math.max(0, prefixLength - skipped[0]));
            skipped[0] += remove;
            if (remove < text.length()) {
                result.append(Component.literal(text.substring(remove)).withStyle(style));
            }
            return Optional.empty();
        }, Style.EMPTY);
        return result;
    }

    public static Style color(int argb) {
        return buildColorStyle(argb);
    }

    public static int argb(UiColor role) {
        return role.color(PALETTE);
    }

    public static Style color(UiColor role) {
        return ROLE_STYLES.get(role);
    }

    public static Style primary() {
        return PRIMARY;
    }

    public static Style label() {
        return LABEL;
    }

    public static Style muted() {
        return MUTED;
    }

    public static Style quantity() {
        return PRIMARY;
    }

    public static Style heading() {
        return HEADING;
    }

    public static Style key() {
        return HEADING;
    }

    public static Style action() {
        return ACTION;
    }

    public static Style modLabel() {
        return ACTION;
    }

    public static Style modPrefix() {
        return MOD_PREFIX;
    }

    public static Style money() {
        return MONEY;
    }

    public static MutableComponent coins(double value) {
        return Component.literal(Utils.formatDecimal(value, 1, true) + " coins").withStyle(money());
    }
}
