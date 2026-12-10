package ict.minesunshineone.cookery.oaktable;

import ict.minesunshineone.cookery.util.ChunkLoadSubscriptions;
import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.entity.*;
import net.momirealms.craftengine.core.block.entity.tick.BlockEntityTicker;
import net.momirealms.craftengine.core.world.*;
import org.bukkit.Location;

public final class OakTableController extends BlockEntityController {
    private final KaleidoscopeCookeryPlugin plugin;
    private boolean removed, retry;
    private int ticks;
    public OakTableController(BlockEntity entity, KaleidoscopeCookeryPlugin plugin) { super(entity); this.plugin = plugin; }
    public Location location() { return new Location((org.bukkit.World) blockEntity.world.world().platformWorld(), blockEntity.pos.x(), blockEntity.pos.y(), blockEntity.pos.z()); }
    @Override public <C extends BlockEntityController> BlockEntityTicker<C> createBlockEntityTicker(CEWorld world, ImmutableBlockState state) {
        return createTickerHelper((w, pos, s, controller) -> { if (retry && ++ticks % 20 == 0) validate(); });
    }
    public void validate() {
        if (removed || !blockEntity.isValid() || OakTableStructure.placing(location(), blockEntity.blockState)) return;
        var state = blockEntity.blockState; var anchor = OakTableStructure.anchor(location(), state); retry = false;
        for (String part : OakTableRules.PARTS) {
            Location target = OakTableStructure.part(anchor, state, part);
            if (!OakTableStructure.known(target)) { retry = true; continue; }
            if (!OakTableStructure.matches(state, CraftEngineBlocks.getCustomBlockState(target.getBlock()), part)) {
                CraftEngineBlocks.remove(location().getBlock(), null, false, false, false); return;
            }
        }
    }
    @Override public void onLoad() {
        removed = false; retry = true;
        var state = blockEntity.blockState; var anchor = OakTableStructure.anchor(location(), state);
        var chunks = new java.util.HashSet<Long>();
        for (String part : OakTableRules.PARTS) {
            var target = OakTableStructure.part(anchor, state, part);
            if (chunks.add(ChunkPos.asLong(target.getBlockX() >> 4, target.getBlockZ() >> 4)))
                ChunkLoadSubscriptions.whenAvailable(this, new BlockPos(target.getBlockX(), target.getBlockY(), target.getBlockZ()), this::validate);
        }
    }
    @Override public void preBlockStateChange(ImmutableBlockState next) { retry = true; }
    public void requestValidation() { retry = true; ticks = 19; }
    @Override public void onRemove() {
        if (removed) return; removed = true;
        if (blockEntity.world != null) OakTableStructure.removeOthers(location(), blockEntity.blockState, plugin);
    }
}
