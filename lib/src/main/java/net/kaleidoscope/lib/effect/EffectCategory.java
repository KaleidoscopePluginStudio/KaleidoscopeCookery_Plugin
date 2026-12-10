package net.kaleidoscope.lib.effect;

import java.util.Locale;

/**
 * Semantic category for a custom status effect, matching Minecraft's MobEffectCategory.
 */
public enum EffectCategory {
    BENEFICIAL,
    HARMFUL,
    NEUTRAL;

    public String wireName() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static EffectCategory fromName(String name) {
        if (name == null) {
            return NEUTRAL;
        }
        return switch (name.trim().toLowerCase(Locale.ROOT)) {
            case "beneficial" -> BENEFICIAL;
            case "harmful" -> HARMFUL;
            default -> NEUTRAL;
        };
    }
}
