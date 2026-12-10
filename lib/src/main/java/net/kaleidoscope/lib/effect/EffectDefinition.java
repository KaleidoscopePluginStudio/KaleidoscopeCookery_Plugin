package net.kaleidoscope.lib.effect;

import java.util.Objects;
import net.momirealms.craftengine.core.util.Key;

/**
 * Metadata definition for a custom status effect managed by {@link EffectService}.
 */
public record EffectDefinition(
        Key id,
        EffectCategory category,
        int rgbColor,
        boolean milkCurable,
        boolean hudVisible,
        boolean instant
) {
    public EffectDefinition {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(category, "category");
        if (rgbColor < -1 || rgbColor > 0xFFFFFF) {
            throw new IllegalArgumentException("Invalid RGB color: " + rgbColor);
        }
    }

    public static EffectDefinition beneficial(Key id, int rgbColor) {
        return new EffectDefinition(id, EffectCategory.BENEFICIAL, rgbColor, true, true, false);
    }

    public static EffectDefinition harmful(Key id, int rgbColor) {
        return new EffectDefinition(id, EffectCategory.HARMFUL, rgbColor, true, true, false);
    }

    public static EffectDefinition neutral(Key id, int rgbColor) {
        return new EffectDefinition(id, EffectCategory.NEUTRAL, rgbColor, true, true, false);
    }

    public String idString() {
        return this.id.asString();
    }
}
