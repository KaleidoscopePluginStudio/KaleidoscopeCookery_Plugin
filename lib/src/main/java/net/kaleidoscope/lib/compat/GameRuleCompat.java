package net.kaleidoscope.lib.compat;

import org.bukkit.GameRule;
import org.bukkit.World;

/**
 * Multi-version (1.21.1-26.3) GameRule helpers without linking 1.21.11+ GameRules constants.
 */
public final class GameRuleCompat {
    private GameRuleCompat() { }

    @SuppressWarnings("removal")
    public static boolean blockDrops(World world) {
        return Boolean.TRUE.equals(world.getGameRuleValue(GameRule.DO_TILE_DROPS));
    }

    @SuppressWarnings("removal")
    public static boolean mobGriefing(World world) {
        return Boolean.TRUE.equals(world.getGameRuleValue(GameRule.MOB_GRIEFING));
    }

    @SuppressWarnings("removal")
    public static boolean mobDrops(World world) {
        return Boolean.TRUE.equals(world.getGameRuleValue(GameRule.DO_MOB_LOOT));
    }

    @SuppressWarnings("removal")
    public static boolean entityDrops(World world) {
        return Boolean.TRUE.equals(world.getGameRuleValue(GameRule.DO_ENTITY_DROPS));
    }
}
