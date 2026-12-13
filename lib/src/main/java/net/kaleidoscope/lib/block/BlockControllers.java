package net.kaleidoscope.lib.block;

import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.world.BlockPos;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;

/** Region-local CE lookups. Callers are responsible for gameplay and protection checks. */
public final class BlockControllers {
    private BlockControllers() { }

    public static boolean owned(Location at) {
        return at != null && at.isWorldLoaded() && owned(at.getWorld(), at.getBlockX(), at.getBlockY(), at.getBlockZ());
    }

    private static boolean owned(World world, int x, int y, int z) {
        return world != null && Bukkit.isOwnedByCurrentRegion(world, x >> 4, z >> 4)
                && y >= world.getMinHeight() && y < world.getMaxHeight() && world.isChunkLoaded(x >> 4, z >> 4);
    }

    /** Never instantiate an entity while inspecting an unrelated block. */
    public static <T> T existing(World world, BlockPos pos, Class<T> type) {
        return lookup(world, pos, type, false);
    }

    /** CE may lazily create a controller for an already loaded interactive block. */
    public static <T> T interactive(Location at, Class<T> type) {
        if (at == null || !at.isWorldLoaded()) return null;
        return interactive(at.getWorld(), new BlockPos(at.getBlockX(), at.getBlockY(), at.getBlockZ()), type);
    }

    public static <T> T interactive(World world, BlockPos pos, Class<T> type) {
        return lookup(world, pos, type, true);
    }

    private static <T> T lookup(World world, BlockPos pos, Class<T> type, boolean create) {
        if (!owned(world, pos.x(), pos.y(), pos.z())) return null;
        var storage = BukkitAdaptor.adapt(world).storageWorld();
        BlockEntity entity = storage == null ? null : storage.getBlockEntityAtIfLoaded(pos, create);
        return entity == null || !entity.isValid() ? null : entity.controller.get(type, 0);
    }
}
