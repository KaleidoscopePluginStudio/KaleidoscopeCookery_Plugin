package ict.minesunshineone.cookery.dish;

import java.util.UUID;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.block.entity.BlockEntityController;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.WorldPosition;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import org.bukkit.Location;
import org.bukkit.World;

/**
 * Lightweight non-ticking BlockEntityController storing dish quality (0..4) in BlockEntity NBT
 * so dish blockstates no longer multiply by quality(5) (saving 1,744+ internal CraftEngine states).
 */
public class SourceDishController extends BlockEntityController {
    private static final String QUALITY_KEY = "quality";
    public static final int DEFAULT_QUALITY = 4;

    private record RemovedKey(UUID world, int x, int y, int z, int quality) { }

    // Captures the quality of a just-removed dish on the same thread so vanilla Block.dropResources
    // (which runs right after level.removeBlock / onRemove) can still stamp the dropped dish quality.
    private static final ThreadLocal<RemovedKey> LAST_REMOVED = new ThreadLocal<>();

    private int quality = DEFAULT_QUALITY;

    public SourceDishController(BlockEntity entity) {
        super(entity);
    }

    public int quality() {
        return this.quality;
    }

    public void setQuality(int quality) {
        int clamped = (quality >= 0 && quality <= 4) ? quality : DEFAULT_QUALITY;
        if (this.quality != clamped) {
            this.quality = clamped;
            if (this.blockEntity.world != null) {
                this.blockEntity.world.blockEntityChanged(this.blockEntity.pos);
            }
        }
    }

    @Override
    public void loadCustomData(CompoundTag tag) {
        int loaded = tag.getInt(QUALITY_KEY, DEFAULT_QUALITY);
        this.quality = (loaded >= 0 && loaded <= 4) ? loaded : DEFAULT_QUALITY;
    }

    @Override
    public void saveCustomData(CompoundTag tag) {
        if (this.quality != DEFAULT_QUALITY) {
            tag.putInt(QUALITY_KEY, this.quality);
        }
    }

    @Override
    public void onRemove() {
        if (this.blockEntity.world != null) {
            World world = (World) this.blockEntity.world.world().platformWorld();
            LAST_REMOVED.set(new RemovedKey(
                    world.getUID(),
                    this.blockEntity.pos.x(),
                    this.blockEntity.pos.y(),
                    this.blockEntity.pos.z(),
                    this.quality));
        }
        super.onRemove();
    }

    public static int qualityAt(Location location) {
        if (location == null || location.getWorld() == null) {
            return DEFAULT_QUALITY;
        }
        return qualityAt(location.getWorld(), location.getBlockX(), location.getBlockY(), location.getBlockZ());
    }

    public static int qualityAt(WorldPosition position) {
        if (position == null || position.world() == null) {
            return DEFAULT_QUALITY;
        }
        World world = (World) position.world().platformWorld();
        return qualityAt(world, (int) Math.floor(position.x()), (int) Math.floor(position.y()), (int) Math.floor(position.z()));
    }

    public static int qualityAt(World world, int x, int y, int z) {
        if (world == null) {
            return DEFAULT_QUALITY;
        }
        BlockEntity entity = BukkitAdaptor.adapt(world).storageWorld()
                .getBlockEntityAtIfLoaded(new BlockPos(x, y, z));
        if (entity != null) {
            SourceDishController controller = entity.controller.get(SourceDishController.class, 0);
            if (controller != null) {
                return controller.quality();
            }
        }
        RemovedKey removed = LAST_REMOVED.get();
        if (removed != null
                && removed.world().equals(world.getUID())
                && removed.x() == x && removed.y() == y && removed.z() == z) {
            return removed.quality();
        }
        return DEFAULT_QUALITY;
    }

    public static void writeQuality(Location location, int quality) {
        if (location == null || location.getWorld() == null) {
            return;
        }
        BlockEntity entity = BukkitAdaptor.adapt(location.getWorld()).storageWorld()
                .getBlockEntityAtIfLoaded(new BlockPos(location.getBlockX(), location.getBlockY(), location.getBlockZ()));
        if (entity != null) {
            SourceDishController controller = entity.controller.get(SourceDishController.class, 0);
            if (controller != null) {
                controller.setQuality(quality);
            }
        }
    }
}
