package com.github.lutzluca.btrbz.core.runtime;

import java.util.Locale;
import java.util.Optional;
import org.jetbrains.annotations.Nullable;

/** SkyBlock profile access mode controlling whether Bazaar/AH trading routes are available. */
public enum ProfileMode {
    Normal("Normal"),
    Ironman("Ironman");

    public static final String BOOSTER_COOKIE_ID = "BOOSTER_COOKIE";

    private final String label;

    ProfileMode(String label) {
        this.label = label;
    }

    public String label() {
        return this.label;
    }

    public boolean isRestricted() {
        return this != Normal;
    }

    /** Ironman profiles can still buy Booster Cookies on the Bazaar. */
    public boolean canTradeOnBazaar(@Nullable String productId) {
        return this.canBuyOnBazaar(productId) || this.canSellOnBazaar(productId);
    }

    /** Normal profiles can buy any Bazaar product; Ironman can only buy Booster Cookies. */
    public boolean canBuyOnBazaar(@Nullable String productId) {
        return switch (this) {
            case Normal -> true;
            case Ironman -> productId != null && BOOSTER_COOKIE_ID.equalsIgnoreCase(productId.trim());
        };
    }

    /** Only Normal profiles can sell items on the Bazaar. */
    public boolean canSellOnBazaar(@Nullable String productId) {
        return this == Normal && productId != null && !productId.isBlank();
    }

    /** User-configurable selection: auto-detect from SkyBlock or explicitly pin a mode. */
    public enum Preference {
        Auto("Auto"),
        Normal("Normal"),
        Ironman("Ironman");

        private final String label;

        Preference(String label) {
            this.label = label;
        }

        public String label() {
            return this.label;
        }

        public ProfileMode resolve(@Nullable ProfileMode detected) {
            return switch (this) {
                case Auto -> detected != null ? detected : ProfileMode.Normal;
                case Normal -> ProfileMode.Normal;
                case Ironman -> ProfileMode.Ironman;
            };
        }

        public static Optional<Preference> parse(@Nullable String raw) {
            if (raw == null || raw.isBlank()) {
                return Optional.empty();
            }
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "auto" -> Optional.of(Auto);
                case "normal" -> Optional.of(Normal);
                case "ironman" -> Optional.of(Ironman);
                default -> Optional.empty();
            };
        }
    }
}
