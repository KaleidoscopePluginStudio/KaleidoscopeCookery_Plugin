package net.kaleidoscope.lib.compat;

import org.bukkit.Location;
import org.bukkit.World;

/**
 * Multi-version environment helpers (e.g., water evaporation across 1.21.1-26.3).
 */
public final class EnvironmentCompat {
    private EnvironmentCompat() { }

    public static boolean waterEvaporates(World world, Location at) {
        return world != null && world.isUltraWarm();
    }
}
