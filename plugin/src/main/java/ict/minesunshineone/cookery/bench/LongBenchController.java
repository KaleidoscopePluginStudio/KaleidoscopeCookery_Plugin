package ict.minesunshineone.cookery.bench;

import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.block.entity.BlockEntityController;
import net.momirealms.craftengine.core.block.entity.tick.BlockEntityTicker;
import net.momirealms.craftengine.core.world.CEWorld;
import net.kaleidoscope.lib.block.BlockControllers;
import net.kaleidoscope.lib.block.StructureNeighbors;
import org.bukkit.Location;
import org.bukkit.World;

/** Repair after neighbouring chunks arrive; never load or read a foreign region synchronously. */
final class LongBenchController extends BlockEntityController {
    private final LongBenchBehavior behavior;
    private int retryTicks;
    LongBenchController(BlockEntity entity, LongBenchBehavior behavior) { super(entity); this.behavior = behavior; }
    void retry() { retryTicks = 1; }
    @Override public <C extends BlockEntityController> BlockEntityTicker<C> createBlockEntityTicker(CEWorld world, ImmutableBlockState state) {
        return createTickerHelper((w,p,s,c) -> { if (retryTicks != 0 && ++retryTicks >= 20) refresh(); });
    }
    @Override public void onLoad() {
        refresh();
        StructureNeighbors.adjacentChunks(blockEntity.pos, target -> subscribeChunkLoad(target, this::refresh));
    }
    private void refresh() {
        if (!blockEntity.isValid()) return;
        var p = blockEntity.pos;
        var here = new Location((World) blockEntity.world.world().platformWorld(),p.x(),p.y(),p.z());
        if (!BlockControllers.owned(here)) { retry(); return; }
        var state = blockEntity.blockState;
        var next = behavior.connected(here,state);
        retryTicks = next == null ? 1 : 0;
        if (next != null && next != state && CraftEngineBlocks.place(here,next,false)) {
            blockEntity.setBlockState(next);
            blockEntity.world.blockEntityChanged(p);
        }
    }
}
