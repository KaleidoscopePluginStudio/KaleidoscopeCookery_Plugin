package ict.minesunshineone.cookery.teabanner;

import java.util.Map;

final class TeaBannerRules {
    static final String DEFAULT_COLOR = "red";
    static final String DEFAULT_ART = "tea";
    static final Map<String, String> PATTERNS = Map.of(
            "minecraft:creeper_banner_pattern", "creeper", "minecraft:skull_banner_pattern", "skull",
            "minecraft:flower_banner_pattern", "flower", "minecraft:mojang_banner_pattern", "mojang",
            "minecraft:globe_banner_pattern", "globe", "minecraft:piglin_banner_pattern", "piglin",
            "minecraft:flow_banner_pattern", "flow", "minecraft:guster_banner_pattern", "guster");

    private TeaBannerRules() { }

    static double wave(long x, long y, long z, double gameTick) {
        return (-.0125 + .01 * Math.cos(2 * Math.PI * (Math.floorMod(x*7+y*9+z*13, 100) + gameTick) / 100)) * Math.PI / 2;
    }
}
