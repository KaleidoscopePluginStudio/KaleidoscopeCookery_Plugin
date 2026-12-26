package ict.minesunshineone.cookery.teabanner;

import net.kaleidoscope.cookery.block.entity.render.TrackedPlayers;
import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.block.entity.BlockEntityController;
import net.momirealms.craftengine.core.block.entity.render.element.BlockEntityElement;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

final class TeaBannerController extends BlockEntityController {
    private static final String FACING_KEY = "kaleidoscopecookery:tea_banner_facing";
    private static final long SNAPSHOT_TTL_NANOS = 1_000_000_000L;
    private static final int SNAPSHOT_PRUNE_THRESHOLD = 64;
    private static final ConcurrentHashMap<PosKey, RemovedSnapshot> REMOVED = new ConcurrentHashMap<>();

    private record PosKey(UUID world, int x, int y, int z) { }
    private record RemovedSnapshot(TeaBannerState state, long createdNanos) { }

    static TeaBannerState claimRemoved(World world, int x, int y, int z) {
        if (world == null) {
            return null;
        }
        PosKey key = new PosKey(world.getUID(), x, y, z);
        RemovedSnapshot snap = REMOVED.remove(key);
        if (snap == null || (System.nanoTime() - snap.createdNanos) > SNAPSHOT_TTL_NANOS) {
            return null;
        }
        return snap.state();
    }

    private final TeaBannerBehavior behavior;
    private final TeaBannerElement element;
    private TeaBannerState content = TeaBannerState.DEFAULT;
    private Direction facing = Direction.NORTH;
    private boolean removed;

    TeaBannerController(BlockEntity entity, TeaBannerBehavior behavior) {
        super(entity);
        this.behavior = behavior;
        this.element = new TeaBannerElement(this);
    }

    @Override
    public void onLoad() {
        if (blockEntity.world != null) {
            World world = (World) blockEntity.world.world().platformWorld();
            BlockPos p = blockEntity.pos;
            REMOVED.remove(new PosKey(world.getUID(), p.x(), p.y(), p.z()));
            Direction pending = behavior.consumePendingFacing(world.getUID(), p);
            if (pending != null && pending.axis().isHorizontal()) {
                this.facing = pending;
                markUnsaved();
            }
        }
    }

    @Override
    public void onRemove() {
        if (this.removed) {
            return;
        }
        this.removed = true;
        TeaBannerState snapshot = this.content;
        this.content = TeaBannerState.DEFAULT;
        if (blockEntity.world != null) {
            World world = (World) blockEntity.world.world().platformWorld();
            BlockPos p = blockEntity.pos;
            PosKey key = new PosKey(world.getUID(), p.x(), p.y(), p.z());
            long now = System.nanoTime();
            if (REMOVED.size() >= SNAPSHOT_PRUNE_THRESHOLD) {
                REMOVED.entrySet().removeIf(e -> (now - e.getValue().createdNanos()) > SNAPSHOT_TTL_NANOS);
            }
            RemovedSnapshot receipt = new RemovedSnapshot(snapshot, now);
            REMOVED.put(key, receipt);
            var plugin = KaleidoscopeCookeryPlugin.instance();
            if (plugin != null && plugin.isEnabled()) {
                Location at = new Location(world, p.x(), p.y(), p.z());
                try {
                    Bukkit.getRegionScheduler().runDelayed(plugin, at, task -> REMOVED.remove(key, receipt), 1L);
                } catch (RuntimeException ignored) {
                }
            }
        }
        super.onRemove();
    }

    TeaBannerState content() { return content; }
    Direction facing() { return facing; }

    private void markUnsaved() {
        if (blockEntity.world == null) return;
        var chunk = blockEntity.world.getChunkAtIfLoaded(blockEntity.pos.x() >> 4, blockEntity.pos.z() >> 4);
        if (chunk != null) chunk.setUnsaved(true);
    }

    void replace(TeaBannerState next) {
        content = next;
        markUnsaved();
        element.refresh();
        TrackedPlayers.forEach(blockEntity, element::update);
    }

    @Override public boolean hasElement() { return true; }
    @Override public void gatherElements(Consumer<BlockEntityElement> consumer) { consumer.accept(element); }
    @Override public void saveCustomData(CompoundTag tag) {
        content.intoBlock(tag);
        tag.putString(FACING_KEY, facing.name());
    }
    @Override public void loadCustomData(CompoundTag tag) {
        content = TeaBannerState.fromBlock(tag);
        facing = Direction.NORTH;
        String raw = tag.getString(FACING_KEY);
        if (raw != null && !raw.isEmpty()) {
            try {
                Direction parsed = Direction.valueOf(raw);
                if (parsed.axis().isHorizontal()) facing = parsed;
            } catch (IllegalArgumentException ignored) { }
        }
    }
    @Override public void loadCustomDataFromItem(Item item) { replace(TeaBannerState.fromItem(item)); }
}
