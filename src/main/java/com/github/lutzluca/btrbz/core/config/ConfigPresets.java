package com.github.lutzluca.btrbz.core.config;

import com.github.lutzluca.btrbz.core.productinfo.ProductInfoConfig;
import java.util.Objects;

/** One-click settings presets for common mod setups. */
public final class ConfigPresets {

    private ConfigPresets() {}

    /**
     * Suppresses duplicate item-tooltip price lines when another mod provides tooltip prices,
     * leaving Item Info (I), order tracking, alerts, protection, and widgets intact.
     */
    public static void applyCompanionPreset(Config config) {
        Objects.requireNonNull(config, "config");
        config.productInfo.priceTooltipEnabled = false;
        config.productInfo.npcPriceTooltipEnabled = false;
        config.productInfo.essenceCostEnabled = false;
    }

    /** Restores BtrBz's full item-tooltip price lines (Bazaar, NPC, and essence costs). */
    public static void applyFullPreset(Config config) {
        Objects.requireNonNull(config, "config");
        config.productInfo.enabled = true;
        config.productInfo.priceTooltipEnabled = true;
        config.productInfo.npcPriceTooltipEnabled = true;
        config.productInfo.essenceCostEnabled = true;
    }

    /** Applies the Companion Mode preset to live YACL pending values without discarding other edits. */
    public static void applyCompanionPresetPending(ProductInfoConfig.GroupWithPresetOptions options) {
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

    public static boolean isCompanionPresetActive(Config config) {
        Objects.requireNonNull(config, "config");
        return !config.productInfo.priceTooltipEnabled
            && !config.productInfo.npcPriceTooltipEnabled
            && !config.productInfo.essenceCostEnabled;
    }
}
