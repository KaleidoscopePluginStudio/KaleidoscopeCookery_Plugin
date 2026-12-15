package net.kaleidoscope.lib.block;

import net.momirealms.craftengine.proxy.minecraft.world.level.material.FluidStateProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.material.FluidsProxy;

/** Source or flowing water, not for placement rules that require a source block. */
public final class WaterStates {
    private WaterStates() { }

    public static boolean isWater(Object fluidState) {
        if (fluidState == null) return false;
        Object type = FluidStateProxy.INSTANCE.getType(fluidState);
        // The proxy getter exists on both CE versions; the static field was removed in 26.12.
        return type == FluidsProxy.WATER || type == FluidsProxy.INSTANCE.getFlowingWater();
    }
}
