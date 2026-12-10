package ict.minesunshineone.cookery.dish;

import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import net.momirealms.craftengine.bukkit.api.*;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.entity.*;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.chunk.ChunkSubscription;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.*;

/** Event-driven reconciliation only; a complete idle dish has no scheduled task. */
public final class WideDishController extends BlockEntityController {
    private ScheduledTask pending;
    private ChunkSubscription subscription;
    private BlockPos subscribed;
    private boolean unloaded;
    WideDishController(BlockEntity entity) { super(entity); }
    private Location location() { return new Location((World) blockEntity.world.world().platformWorld(), blockEntity.pos.x(), blockEntity.pos.y(), blockEntity.pos.z()); }
    static void request(Location at) {
        var plugin = KaleidoscopeCookeryPlugin.instance();
        if (!plugin.isEnabled() || !at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) return;
        if (!Bukkit.isOwnedByCurrentRegion(at)) { Bukkit.getRegionScheduler().execute(plugin, at, () -> request(at)); return; }
        if (!WideDishStructure.known(at)) return;
        var entity = BukkitAdaptor.adapt(at.getWorld()).storageWorld().getBlockEntityAtIfLoaded(new BlockPos(at.getBlockX(), at.getBlockY(), at.getBlockZ()));
        if (entity != null) { var controller = entity.controller.get(WideDishController.class, 0); if (controller != null) controller.queue(1); }
    }
    private void queue(long delay) {
        if (unloaded || pending != null || !blockEntity.isValid() || !KaleidoscopeCookeryPlugin.instance().isEnabled()) return;
        pending = Bukkit.getRegionScheduler().runDelayed(KaleidoscopeCookeryPlugin.instance(), location(), task -> { pending = null; validate(); }, delay);
    }
    private void watch(Location other) {
        BlockPos target = new BlockPos(other.getBlockX(), other.getBlockY(), other.getBlockZ());
        if (target.equals(this.subscribed)) {
            return;
        }
        this.cancelSubscription();
        this.subscribed = target;
        this.subscription = this.subscribeChunkLoad(target, () -> this.queue(1));
    }

    private void cancelSubscription() {
        if (this.subscription == null) {
            return;
        }
        this.subscription.cancel();
        this.subscription = null;
    }
    public void validate() {
        if (unloaded || !blockEntity.isValid()) return;
        var state = blockEntity.blockState; if (!WideDishStructure.wide(state)) return;
        Location at = location(), other = WideDishStructure.other(at, state); watch(other);
        if (WideDishStructure.editing(at, state)) { queue(1); return; }
        if (!other.getWorld().isChunkLoaded(other.getBlockX() >> 4, other.getBlockZ() >> 4)) return;
        if (!WideDishStructure.known(other)) { queue(20); return; }
        var neighbor = CraftEngineBlocks.getCustomBlockState(other.getBlock());
        if (!WideDishStructure.matches(state, neighbor)) {
            boolean drops = WideDishStructure.part(state) == 1 && Boolean.TRUE.equals(at.getWorld().getGameRuleValue(GameRule.DO_TILE_DROPS));
            CraftEngineBlocks.remove(at.getBlock(), null, false, drops, false); return;
        }
        if (neighbor != WideDishStructure.otherState(state)) {
            Location anchor = WideDishStructure.anchor(at, state);
            try (var ignored = WideDishStructure.edit(anchor)) {
                if (WideDishStructure.part(state) == 0) CraftEngineBlocks.place(at, WideDishStructure.otherState(neighbor), false);
                else CraftEngineBlocks.place(other, WideDishStructure.otherState(state), false);
            }
        }
    }
    @Override public void onLoad() { unloaded = false; queue(1); }
    @Override public void preBlockStateChange(ImmutableBlockState next) {
        var previous = blockEntity.blockState;
        if (WideDishStructure.wide(next) && (WideDishStructure.part(previous) != WideDishStructure.part(next)
                || previous.get(previous.<Direction>getProperty("facing")) != next.get(next.<Direction>getProperty("facing")))) queue(1);
    }
    @Override public void onUnload() {
        unloaded = true; if (pending != null) { pending.cancel(); pending = null; }
        cancelSubscription(); subscribed = null;
    }
    @Override public void onRemove() {
        Location at = location(); var state = blockEntity.blockState; onUnload();
        if (!WideDishStructure.editing(at, state)) request(WideDishStructure.other(at, state));
    }
}
