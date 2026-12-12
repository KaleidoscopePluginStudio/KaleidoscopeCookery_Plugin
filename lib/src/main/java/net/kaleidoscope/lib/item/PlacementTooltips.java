package net.kaleidoscope.lib.item;

import net.momirealms.craftengine.libraries.adventure.text.Component;
import net.momirealms.craftengine.libraries.adventure.text.format.NamedTextColor;
import net.momirealms.craftengine.libraries.adventure.text.format.TextDecoration;

/**
 * Shared placement tooltip constants and Adventure component helpers used across
 * Kaleidoscope Cookery and companion addons to keep item placement hints visually consistent.
 */
public final class PlacementTooltips {
    public static final String KEY_PLACEABLE = "tooltip.kaleidoscopecookery.placeable";
    public static final String KEY_PLACEABLE_SNEAK = "tooltip.kaleidoscopecookery.placeable_sneak";

    public static final String MINI_PREFIX = "<dark_gray><i>";
    public static final String MINI_PLACEABLE = miniLine(KEY_PLACEABLE);
    public static final String MINI_PLACEABLE_SNEAK = miniLine(KEY_PLACEABLE_SNEAK);

    private PlacementTooltips() { }

    public static String miniLine(String translationKey) {
        return MINI_PREFIX + "<lang:" + translationKey + ">";
    }

    public static Component component(String translationKey) {
        return Component.translatable(translationKey)
                .color(NamedTextColor.DARK_GRAY)
                .decoration(TextDecoration.ITALIC, true);
    }

    public static Component placeable() {
        return component(KEY_PLACEABLE);
    }

    public static Component sneakPlaceable() {
        return component(KEY_PLACEABLE_SNEAK);
    }
}
