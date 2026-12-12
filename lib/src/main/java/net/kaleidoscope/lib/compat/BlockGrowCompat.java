package net.kaleidoscope.lib.compat;

import net.momirealms.craftengine.core.util.VersionHelper;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.event.CraftEventFactoryProxy;

/**
 * Version-safe bridge for CraftEventFactory.handleBlockGrowEvent across MC 1.21.1-26.3.
 */
public final class BlockGrowCompat {
    private BlockGrowCompat() { }

    public static boolean handleBlockGrowEvent(Object level, Object pos, Object state, int flags) {
        if (VersionHelper.isOrAbove1_21_5) {
            return CraftEventFactoryProxy.INSTANCE.handleBlockGrowEvent(level, pos, state, flags);
        }
        return CraftEventFactoryProxy.INSTANCE.handleBlockGrowEvent(level, pos, state);
    }
}
