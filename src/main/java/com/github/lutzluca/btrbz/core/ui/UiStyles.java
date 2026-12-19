package com.github.lutzluca.btrbz.core.ui;

import com.github.lutzluca.btrbz.cache.CacheToken;
import com.github.lutzluca.btrbz.core.appearance.UiColor;
import com.github.lutzluca.btrbz.core.appearance.UiPalette;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.utils.GameUtils;
import com.github.lutzluca.btrbz.utils.Utils;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

/** Shared semantic text roles and formatting backed by UiTokens. */
public final class UiStyles {
    private static final UiPalette PALETTE = UiPalette.fromTokens(UiTokens.colors());
    private static final CacheToken APPEARANCE_CHANGES = CacheToken.named("appearance");

    private UiStyles() {}

    public static UiPalette palette() {
        return PALETTE;
    }

    public static UiPalette.ButtonColors buttons() {
        return PALETTE.buttons();
    }

    public static long appearanceRevision() {
        return APPEARANCE_CHANGES.revision();
    }

    public static CacheToken appearanceChanges() {
        return APPEARANCE_CHANGES;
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
        var result = Component.empty().withStyle(color(plainColor));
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
        return Style.EMPTY.withColor(argb & 0xFFFFFF).withBold(false).withUnderlined(false);
    }

    public static int argb(UiColor role) {
        return role.color(PALETTE);
    }

    public static Style color(UiColor role) {
        return color(argb(role));
    }

    public static Style primary() {
        return color(PALETTE.textPrimary());
    }

    public static Style label() {
        return color(PALETTE.textSecondary());
    }

    public static Style muted() {
        return color(PALETTE.textMuted());
    }

    public static Style quantity() {
        return primary();
    }

    public static Style heading() {
        return primary().withBold(true);
    }

    public static Style key() {
        return primary().withBold(true);
    }

    public static Style action() {
        return color(PALETTE.accent());
    }

    public static Style modLabel() {
        return color(PALETTE.accent());
    }

    public static Style money() {
        return color(PALETTE.money());
    }

    public static MutableComponent coins(double value) {
        return Component.literal(Utils.formatDecimal(value, 1, true) + " coins").withStyle(money());
    }
}
