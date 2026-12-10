package net.kaleidoscope.lib.util.compat;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.util.LocationUtils;
import net.momirealms.craftengine.core.block.UpdateFlags;
import net.momirealms.craftengine.core.world.World;
import net.momirealms.craftengine.proxy.minecraft.world.level.BlockGetterProxy;
import org.bukkit.Bukkit;
import org.bukkit.Location;

/**
 * Compat backend for {@link net.kaleidoscope.lib.util.NativeBlockUpdates}.
 */
public final class NativeBlockUpdatesCompat {
    private NativeBlockUpdatesCompat() { }

    public static boolean publish(Location location, Object before, Object after) {
        if (location.getWorld() == null
                || !location.getWorld().isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4)
                || !Bukkit.isOwnedByCurrentRegion(location)) {
            return false;
        }
        World world = BukkitAdaptor.adapt(location.getWorld());
        BlockPos pos = (BlockPos) LocationUtils.toBlockPos(location.getBlockX(), location.getBlockY(), location.getBlockZ());
        Level nativeLevel = (Level) world.minecraftWorld();
        Object current = BlockGetterProxy.INSTANCE.getBlockState(nativeLevel, pos);
        if (current != after) {
            return false;
        }
        nativeLevel.notifyAndUpdatePhysics(
                pos, null, (BlockState) before, (BlockState) after, (BlockState) current,
                UpdateFlags.UPDATE_ALL, 512);
        return true;
    }
}
