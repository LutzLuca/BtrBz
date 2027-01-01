package com.github.lutzluca.btrbz.core.config;

import com.github.lutzluca.btrbz.core.productinfo.ProductInfoConfig;
import java.util.Objects;

/** One-click settings presets for common mod setups. */
public final class ConfigPresets {

    private ConfigPresets() {}

    /** Applies the Hide BtrBz Price Tooltips preset to live YACL pending values without discarding other edits. */
    public static void applyHidePriceTooltipsPresetPending(ProductInfoConfig.GroupWithPresetOptions options) {
        Objects.requireNonNull(options, "options");
        options.priceTooltip().requestSet(false);
        options.npcPriceTooltip().requestSet(false);
        options.essenceCost().requestSet(false);
    }

    /** Applies the Full BtrBz Tooltips preset to live YACL pending values without discarding other edits. */
    public static void applyFullPresetPending(ProductInfoConfig.GroupWithPresetOptions options) {
        Objects.requireNonNull(options, "options");
        options.enabled().requestSet(true);
        options.priceTooltip().requestSet(true);
        options.npcPriceTooltip().requestSet(true);
        options.essenceCost().requestSet(true);
    }
}
