package ict.minesunshineone.cookery.dish;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import net.kaleidoscope.lib.compat.GameRuleCompat;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import net.momirealms.craftengine.bukkit.api.*;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.entity.*;
import net.kaleidoscope.lib.block.BlockControllers;
import net.kaleidoscope.lib.block.StructureNeighbors;
import net.kaleidoscope.lib.block.TabletopBehavior;
import net.momirealms.craftengine.bukkit.util.LocationUtils;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.chunk.ChunkSubscription;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.*;

/** Event-driven reconciliation only; a complete idle dish has no scheduled task. */
public final class WideDishController extends SourceDishController {
    private static final AtomicInteger TOTAL_LOADED = new AtomicInteger();
    private static final ConcurrentHashMap<UUID, ConcurrentHashMap<Long, AtomicInteger>> LOADED_CHUNKS = new ConcurrentHashMap<>();

    private ScheduledTask pending;
    private ChunkSubscription subscription;
    private BlockPos subscribed;
    private boolean unloaded;
    private boolean indexed;
    private UUID indexedWorld;
    private long indexedChunkKey;

    WideDishController(BlockEntity entity) {
        super(entity);
    }

    private static long chunkKey(int chunkX, int chunkZ) {
        return (((long) chunkX) << 32) | (chunkZ & 0xFFFFFFFFL);
    }

    static boolean hasLoadedInChunk(UUID worldId, int chunkX, int chunkZ) {
        if (TOTAL_LOADED.get() <= 0) {
            return false;
        }
        ConcurrentHashMap<Long, AtomicInteger> chunks = LOADED_CHUNKS.get(worldId);
        if (chunks == null || chunks.isEmpty()) {
            return false;
        }
        AtomicInteger count = chunks.get(chunkKey(chunkX, chunkZ));
        return count != null && count.get() > 0;
    }

    static void clearLoadedIndex() {
        TOTAL_LOADED.set(0);
        LOADED_CHUNKS.clear();
    }

    private void trackLoaded() {
        if (this.indexed || this.blockEntity.world == null) {
            return;
        }
        UUID worldId = ((World) this.blockEntity.world.world().platformWorld()).getUID();
        long key = chunkKey(this.blockEntity.pos.x() >> 4, this.blockEntity.pos.z() >> 4);
        this.indexed = true;
        this.indexedWorld = worldId;
        this.indexedChunkKey = key;
        ConcurrentHashMap<Long, AtomicInteger> chunks = LOADED_CHUNKS.computeIfAbsent(worldId, ignored -> new ConcurrentHashMap<>());
        chunks.compute(key, (k, existing) -> {
            if (existing == null) {
                return new AtomicInteger(1);
            }
            existing.incrementAndGet();
            return existing;
        });
        TOTAL_LOADED.incrementAndGet();
    }

    private void untrackLoaded() {
        if (!this.indexed) {
            return;
        }
        this.indexed = false;
        UUID worldId = this.indexedWorld;
        long key = this.indexedChunkKey;
        this.indexedWorld = null;
        if (TOTAL_LOADED.decrementAndGet() < 0) {
            TOTAL_LOADED.set(0);
        }
        if (worldId != null) {
            ConcurrentHashMap<Long, AtomicInteger> chunks = LOADED_CHUNKS.get(worldId);
            if (chunks != null) {
                chunks.computeIfPresent(key, (k, existing) -> existing.decrementAndGet() <= 0 ? null : existing);
            }
        }
    }

    private Location location() {
        return BlockControllers.location((World) blockEntity.world.world().platformWorld(), blockEntity.pos);
    }

    static void request(Location at) {
        KaleidoscopeCookeryPlugin plugin = KaleidoscopeCookeryPlugin.instance();
        if (!plugin.isEnabled() || !at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) return;
        if (!Bukkit.isOwnedByCurrentRegion(at)) { SafeScheduler.runRegion(plugin, at, () -> request(at)); return; }
        if (!WideDishStructure.known(at)) return;
        var controller = BlockControllers.existing(at.getWorld(), BlockControllers.pos(at), WideDishController.class);
        if (controller != null) controller.queue(1);
    }

    private void queue(long delay) {
        if (unloaded || pending != null || !blockEntity.isValid() || !KaleidoscopeCookeryPlugin.instance().isEnabled()) return;
        pending = SafeScheduler.runRegionDelayed(KaleidoscopeCookeryPlugin.instance(), location(), () -> { pending = null; validate(); }, delay);
    }

    private void watch(Location other) {
        BlockPos target = BlockControllers.pos(other);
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
        ImmutableBlockState state = blockEntity.blockState;
        if (!WideDishStructure.wide(state)) return;
        Location at = location();
        Location other = WideDishStructure.other(at, state);
        watch(other);
        if (WideDishStructure.editing(at, state)) { queue(1); return; }
        if (!other.getWorld().isChunkLoaded(other.getBlockX() >> 4, other.getBlockZ() >> 4)) return;
        if (!WideDishStructure.known(other)) { queue(20); return; }
        ImmutableBlockState neighbor = CraftEngineBlocks.getCustomBlockState(other.getBlock());
        if (!WideDishStructure.matches(state, neighbor)) {
            boolean drops = WideDishStructure.part(state) == 1 && GameRuleCompat.blockDrops(at.getWorld());
            CraftEngineBlocks.remove(at.getBlock(), null, false, drops, false);
            return;
        }
        // Always break the loot-owning half, including when only the other support disappeared.
        Object level = blockEntity.world.world().minecraftWorld();
        if (!TabletopBehavior.supported(state.customBlockState().minecraftState(), level, LocationUtils.toBlockPos(blockEntity.pos))
                || !TabletopBehavior.supported(neighbor.customBlockState().minecraftState(), level, LocationUtils.toBlockPos(BlockControllers.pos(other)))) {
            Location anchor = WideDishStructure.anchor(at, state);
            CraftEngineBlocks.remove(anchor.getBlock(), null, false, GameRuleCompat.blockDrops(at.getWorld()), false);
            return;
        }
        if (neighbor != WideDishStructure.otherState(state)) {
            Location anchor = WideDishStructure.anchor(at, state);
            try (WideDishStructure.Scope ignored = WideDishStructure.edit(anchor)) {
                if (WideDishStructure.part(state) == 0) CraftEngineBlocks.place(at, WideDishStructure.otherState(neighbor), false);
                else CraftEngineBlocks.place(other, WideDishStructure.otherState(state), false);
            }
        }
    }

    @Override
    public void onLoad() {
        unloaded = false;
        trackLoaded();
        queue(1);
    }

    @Override
    public void preBlockStateChange(ImmutableBlockState next) {
        ImmutableBlockState previous = blockEntity.blockState;
        if (WideDishStructure.wide(next) && (WideDishStructure.part(previous) != WideDishStructure.part(next)
                || StructureNeighbors.facing(previous) != StructureNeighbors.facing(next))) queue(1);
    }

    @Override
    public void onUnload() {
        unloaded = true;
        untrackLoaded();
        if (pending != null) { pending.cancel(); pending = null; }
        cancelSubscription();
        subscribed = null;
    }

    @Override
    public void onRemove() {
        Location at = location();
        ImmutableBlockState state = blockEntity.blockState;
        super.onRemove();
        onUnload();
        if (!WideDishStructure.editing(at, state)) request(WideDishStructure.other(at, state));
    }
}
