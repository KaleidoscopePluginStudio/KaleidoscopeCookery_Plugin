package ict.minesunshineone.cookery.effect;

import java.util.Map;

/** RGB values from pinned original ModEffects; no per-tick resource parsing. */
final class KitchenEffectColors {
    private KitchenEffectColors() { }

    static final Map<String, Integer> RGB = Map.ofEntries(
            Map.entry("kaleidoscopecookery:flatulence", 0xFFC6C6),
            Map.entry("kaleidoscopecookery:tundra_strider", 0xA1F8FC),
            Map.entry("kaleidoscopecookery:warmth", 0xFF5F0E),
            Map.entry("kaleidoscopecookery:satiated_shield", 0xFF1313),
            Map.entry("kaleidoscopecookery:vigor", 0x84C322),
            Map.entry("kaleidoscopecookery:sulfur", 0xE8B75E),
            Map.entry("kaleidoscopecookery:mustard", 0x5A6D09),
            Map.entry("kaleidoscopecookery:preservation", 0xAEC639),
            Map.entry("kaleidoscopecookery:hinder", 0x9E7E5A),
            Map.entry("kaleidoscopecookery:projectile_dodge", 0x8E27F7),
            Map.entry("kaleidoscopecookery:instant_smelting", 0xF07C1C),
            Map.entry("kaleidoscopecookery:vitality", 0x6A9E4E));
}
