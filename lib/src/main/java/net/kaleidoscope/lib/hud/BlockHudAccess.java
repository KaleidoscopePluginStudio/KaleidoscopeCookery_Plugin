package net.kaleidoscope.lib.hud;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

/** Read-only access: never load or create a block entity for a HUD. */
public final class BlockHudAccess {
    // Preserve the four-argument SPI (including method references). Share only inside one synchronous
    // dispatch, never between players or ticks. Direct calls still go through the same authorization.
    private static final ThreadLocal<BlockHudAccess> CURRENT = new ThreadLocal<>();
    private final Player viewer;
    private final Block block;
    private final Location location;
    private BlockEntity entity;
    private boolean resolved;
    private ImmutableBlockState state;
    private boolean stateResolved;

    private BlockHudAccess(Player viewer, Block block, Location location) {
        this.viewer = viewer;
        this.block = block;
        this.location = location;
    }

    public static BlockHudAccess target(Player viewer, Block block) {
        BlockHudAccess active = CURRENT.get();
        if (active != null && active.viewer == viewer && active.block == block) return active;
        if (block == null) return null;
        Location location = block.getLocation();
        return canView(viewer, location) ? new BlockHudAccess(viewer, block, location) : null;
    }

    boolean eligible() {
        return eligible(this.viewer, this.location);
    }

    BlockHudSnapshot dispatch(Supplier<BlockHudSnapshot> query) {
        BlockHudAccess previous = CURRENT.get();
        CURRENT.set(this);
        try {
            return query.get();
        } finally {
            if (previous == null) CURRENT.remove();
            else CURRENT.set(previous);
        }
    }

    /** Shared by all providers for the current authorized dispatch, including negative results. */
    public ImmutableBlockState state() {
        if (!eligible()) return null;
        if (!stateResolved) {
            state = CraftEngineBlocks.getCustomBlockState(block);
            stateResolved = true;
        }
        return state;
    }

    public BlockEntity entity() {
        if (!eligible()) return null;
        // Skipped provider polls and furniture-only queries need no block-entity lookup.
        if (!this.resolved) {
            this.entity = loadedEntity(this.location.getWorld(), new BlockPos(
                    this.location.getBlockX(), this.location.getBlockY(), this.location.getBlockZ()));
            this.resolved = true;
        }
        return entity != null && entity.isValid() ? entity : null;
    }

    public static BlockEntity secondary(Player viewer, World world, BlockPos pos) {
        if (!canView(viewer, new Location(world, pos.x(), pos.y(), pos.z()))) return null;
        BlockEntity entity = loadedEntity(world, pos);
        return entity != null && entity.isValid() ? entity : null;
    }

    private static BlockEntity loadedEntity(World world, BlockPos pos) {
        var adapted = BukkitAdaptor.adapt(world);
        var storage = adapted == null ? null : adapted.storageWorld();
        return storage == null ? null : storage.getBlockEntityAtIfLoaded(pos, false);
    }

    public static boolean owned(Location at) {
        if (at == null || at.getWorld() == null) return false;
        World world = at.getWorld();
        return at.getBlockY() >= world.getMinHeight() && at.getBlockY() < world.getMaxHeight()
                && Bukkit.isOwnedByCurrentRegion(at) && world.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4);
    }

    /** Entity queries can visit sections up to two blocks outside the requested box. */
    public static boolean ownedSearchArea(World world, double minX, double minZ, double maxX, double maxZ) {
        return checkArea(minX - 2, minZ - 2, maxX + 2, maxZ + 2,
                (x, z) -> Bukkit.isOwnedByCurrentRegion(world, x, z) && world.isChunkLoaded(x, z));
    }

    @FunctionalInterface
    interface ChunkCheck {
        boolean available(int x, int z);
    }

    static boolean checkArea(double minX, double minZ, double maxX, double maxZ, ChunkCheck check) {
        int lastX = (int) Math.floor(maxX) >> 4;
        int lastZ = (int) Math.floor(maxZ) >> 4;
        for (int x = (int) Math.floor(minX) >> 4; x <= lastX; x++) {
            for (int z = (int) Math.floor(minZ) >> 4; z <= lastZ; z++) {
                if (!check.available(x, z)) return false;
            }
        }
        return true;
    }

    static boolean eligible(Player viewer, Location at) {
        return viewer != null && Bukkit.isOwnedByCurrentRegion(viewer) && viewer.isOnline() && viewer.isValid()
                && !viewer.isDead() && viewer.getGameMode() != GameMode.SPECTATOR && viewer.getWorld() == at.getWorld()
                && owned(at) && !CraftEngine.instance().isReloading();
    }

    /** Even a count, a progress bar or a product name can disclose protected contents. */
    public static boolean canView(Player viewer, Location at) {
        if (at == null || !eligible(viewer, at)) return false;
        var protection = BukkitCraftEngine.instance().antiGriefProvider();
        return protection != null && checkProtection(() -> eligible(viewer, at),
                () -> protection.test(viewer, Flag.INTERACT, at.clone()),
                () -> protection.test(viewer, Flag.OPEN_CONTAINER, at.clone()));
    }

    // Hooks may change the world or viewer. Never proceed to another hook/read on a stale target.
    static boolean checkProtection(BooleanSupplier current, BooleanSupplier interact, BooleanSupplier open) {
        return interact.getAsBoolean() && current.getAsBoolean() && open.getAsBoolean() && current.getAsBoolean();
    }
}
