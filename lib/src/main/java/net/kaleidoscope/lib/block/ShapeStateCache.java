package net.kaleidoscope.lib.block;

import net.momirealms.craftengine.proxy.minecraft.world.level.block.state.BlockBehaviourProxy;

/**
 * Rebuilds a BlockState's geometry cache while preserving CraftEngine's per-state fluid and random-tick flags.
 */
public final class ShapeStateCache {
    private ShapeStateCache() { }

    public static void rebuildGeometry(Object state) {
        BlockBehaviourProxy.BlockStateBaseProxy proxy = BlockBehaviourProxy.BlockStateBaseProxy.INSTANCE;
        Object fluid = proxy.getFluidState(state);
        boolean randomTicks = proxy.isRandomlyTicking(state);
        try {
            proxy.initCache(state);
        } finally {
            proxy.setFluidState(state, fluid);
            proxy.setIsRandomlyTicking(state, randomTicks);
        }
    }
}
