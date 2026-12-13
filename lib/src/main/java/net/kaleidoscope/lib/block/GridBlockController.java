package net.kaleidoscope.lib.block;

import java.util.HashSet;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.block.entity.BlockEntityController;
import net.momirealms.craftengine.core.block.entity.tick.BlockEntityTicker;
import net.momirealms.craftengine.core.world.CEWorld;
import net.momirealms.craftengine.core.world.ChunkPos;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;

/** Each part validates itself on its owning region. Unavailable neighbors are not broken parts. */
public abstract class GridBlockController extends BlockEntityController {
    private final Plugin plugin;
    private final GridMultiBlockStructure grid;
    private boolean removed, retry;
    private int ticks;

    protected GridBlockController(BlockEntity entity, Plugin plugin, GridMultiBlockStructure grid) {
        super(entity);
        this.plugin = plugin;
        this.grid = grid;
    }

    public Location location() {
        return BlockControllers.location((World) blockEntity.world.world().platformWorld(), blockEntity.pos);
    }

    @Override public <C extends BlockEntityController> BlockEntityTicker<C> createBlockEntityTicker(CEWorld world, ImmutableBlockState state) {
        return createTickerHelper((w, pos, s, controller) -> { if (retry && ++ticks % 20 == 0) validate(); });
    }

    public void validate() {
        if (removed || !blockEntity.isValid() || blockEntity.world == null) return;
        Location here = location();
        var state = blockEntity.blockState;
        if (!GridMultiBlockStructure.known(here) || grid.placing(here, state)) {
            retry = true;
            return;
        }
        if (CraftEngineBlocks.getCustomBlockState(here.getBlock()) != state) return;
        Location anchor = grid.anchor(here, state);
        retry = false;
        for (String part : grid.parts()) {
            Location target = grid.part(anchor, state, part);
            if (!GridMultiBlockStructure.known(target)) {
                retry = true;
                continue;
            }
            if (!grid.matches(state, CraftEngineBlocks.getCustomBlockState(target.getBlock()), part)) {
                CraftEngineBlocks.remove(here.getBlock(), null, false, false, false);
                return;
            }
        }
    }

    @Override public void onLoad() {
        removed = false;
        retry = true;
        var state = blockEntity.blockState;
        var anchor = grid.anchor(location(), state);
        var chunks = new HashSet<Long>();
        for (String part : grid.parts()) {
            var pos = BlockControllers.pos(grid.part(anchor, state, part));
            if (chunks.add(ChunkPos.asLong(pos.x() >> 4, pos.z() >> 4))) subscribeChunkLoad(pos, this::validate);
        }
    }

    @Override public void preBlockStateChange(ImmutableBlockState next) { retry = true; }
    public void requestValidation() { retry = true; ticks = 19; }

    @Override public void onRemove() {
        if (removed) return;
        removed = true;
        if (blockEntity.world != null) grid.removeOthers(location(), blockEntity.blockState, plugin);
    }
}
