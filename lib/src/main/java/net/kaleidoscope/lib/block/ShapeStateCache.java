package net.kaleidoscope.lib.block;

import net.momirealms.craftengine.core.util.VersionHelper;
import net.momirealms.craftengine.proxy.minecraft.world.level.block.state.BlockBehaviourProxy;

/**
 * Rebuilds a BlockState's geometry cache while preserving CraftEngine's per-state fluid,
 * random-tick, light dampening, and skylight propagation caches across MC 1.21.1-26.3.
 */
public final class ShapeStateCache {
    private ShapeStateCache() { }

    public static void rebuildGeometry(Object state) {
        BlockBehaviourProxy.BlockStateBaseProxy proxy = BlockBehaviourProxy.BlockStateBaseProxy.INSTANCE;
        Object fluid = proxy.getFluidState(state);
        boolean randomTicks = proxy.isRandomlyTicking(state);
        if (VersionHelper.isOrAbove1_21_2) {
            int lightDampening = proxy.getLightDampening$0(state);
            boolean propagatesSkylight = proxy.isPropagatesSkylightDown(state);
            try {
                proxy.initCache(state);
            } finally {
                proxy.setLightDampening(state, lightDampening);
                proxy.setPropagatesSkylightDown(state, propagatesSkylight);
                proxy.setFluidState(state, fluid);
                proxy.setIsRandomlyTicking(state, randomTicks);
            }
        } else {
            boolean conditionallyFullOpaque = proxy.isConditionallyFullOpaque(state);
            Object previousCache = proxy.getCache(state);
            int lightBlock = previousCache == null
                    ? -1
                    : BlockBehaviourProxy.BlockStateBaseProxy.CacheProxy.INSTANCE.getLightBlock(previousCache);
            boolean propagatesSkylight = previousCache != null
                    && BlockBehaviourProxy.BlockStateBaseProxy.CacheProxy.INSTANCE.propagatesSkylightDown(previousCache);
            int opacityIfCached = proxy.getOpacityIfCached(state);
            try {
                proxy.initCache(state);
            } finally {
                proxy.setConditionallyFullOpaque(state, conditionallyFullOpaque);
                if (previousCache != null) {
                    Object rebuiltCache = proxy.getCache(state);
                    if (rebuiltCache != null) {
                        BlockBehaviourProxy.BlockStateBaseProxy.CacheProxy.INSTANCE.setLightBlock(rebuiltCache, lightBlock);
                        BlockBehaviourProxy.BlockStateBaseProxy.CacheProxy.INSTANCE.setPropagatesSkylightDown(rebuiltCache, propagatesSkylight);
                    }
                    if (!conditionallyFullOpaque) {
                        proxy.setOpacityIfCached(state, lightBlock);
                    } else {
                        proxy.setOpacityIfCached(state, opacityIfCached);
                    }
                }
                proxy.setFluidState(state, fluid);
                proxy.setIsRandomlyTicking(state, randomTicks);
            }
        }
    }
}
