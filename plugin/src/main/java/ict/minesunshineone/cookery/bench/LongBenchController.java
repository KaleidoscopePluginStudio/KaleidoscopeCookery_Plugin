package ict.minesunshineone.cookery.bench;

import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.block.entity.BlockEntityController;
import net.momirealms.craftengine.core.block.entity.tick.BlockEntityTicker;
import net.momirealms.craftengine.core.block.entity.tick.SleepingBlockEntityTicker;
import net.momirealms.craftengine.core.world.CEWorld;
import net.kaleidoscope.lib.block.BlockControllers;
import net.kaleidoscope.lib.block.StructureNeighbors;
import org.bukkit.Location;
import org.bukkit.World;

/** Repair after neighbouring chunks arrive; never load or read a foreign region synchronously. */
final class LongBenchController extends BlockEntityController {
    private final LongBenchBehavior behavior;
    private int retryTicks;
    private final SleepingBlockEntityTicker<LongBenchController> ticker = new SleepingBlockEntityTicker<>(
            (w, p, s, controller) -> { if (++controller.retryTicks >= 20) controller.refresh(); });
    LongBenchController(BlockEntity entity, LongBenchBehavior behavior) { super(entity); this.behavior = behavior; }
    void retry() { retryTicks = 1; ticker.wakeUp(); }
    @Override public <C extends BlockEntityController> BlockEntityTicker<C> createBlockEntityTicker(CEWorld world, ImmutableBlockState state) {
        return createTickerHelper(ticker);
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
        if (next == null) { retry(); return; }
        ticker.sleep();
        if (next != state && CraftEngineBlocks.place(here,next,false)) {
            blockEntity.setBlockState(next);
            blockEntity.world.blockEntityChanged(p);
        }
    }
}
