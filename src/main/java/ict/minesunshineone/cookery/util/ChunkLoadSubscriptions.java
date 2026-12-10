package ict.minesunshineone.cookery.util;

import net.momirealms.craftengine.core.block.entity.BlockEntityController;
import net.momirealms.craftengine.core.world.BlockPos;

/** Subscribes a block entity controller to completed loads of a neighbor chunk. */
public final class ChunkLoadSubscriptions {
    private ChunkLoadSubscriptions() { }

    public static void whenAvailable(BlockEntityController owner, BlockPos pos, Runnable callback) {
        owner.subscribeChunkLoad(pos, callback);
    }
}
