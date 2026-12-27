package net.kaleidoscope.lib.block;

import java.util.List;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.util.CollisionUtils;
import net.momirealms.craftengine.bukkit.util.EntityUtils;
import net.momirealms.craftengine.bukkit.util.LocationUtils;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.entity.CraftEntityProxy;
import net.momirealms.craftengine.proxy.minecraft.world.entity.LivingEntityProxy;
import net.momirealms.craftengine.proxy.minecraft.world.entity.PoseProxy;
import net.momirealms.craftengine.proxy.minecraft.world.entity.vehicle.DismountHelperProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.BlockGetterProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.AABBProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.Vec3Proxy;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;

/** A seat back can be taller than the full barrier seen by an unmodified client. */
public final class SeatExit {
    private static final BlockFace[] SIDES = {BlockFace.SOUTH, BlockFace.WEST, BlockFace.NORTH, BlockFace.EAST};
    private static final int[] ORDER = {0, 1, -1, 2};

    private SeatExit() { }

    public static void dismount(Player player, BlockPos origin, Location current, Location anchor, boolean stand) {
        World world = player.getWorld();
        Object level = BukkitAdaptor.adapt(world).minecraftWorld();
        Object rider = CraftEntityProxy.INSTANCE.getEntity(player);
        Object bounds = LivingEntityProxy.INSTANCE.getLocalBoundsForPose(rider, PoseProxy.STANDING);
        int forward = Math.round(current.getYaw() / 90f);
        Location step = null;
        // CE searches along the look vector only. Try the other open sides of a row before
        // considering a step up/down. Never jump across an intervening block or a corner.
        for (int turn : ORDER) {
            BlockFace face = SIDES[(forward + turn) & 3];
            int x = origin.x() + face.getModX(), y = origin.y(), z = origin.z() + face.getModZ();
            if (!readable(world, x, z) || y <= world.getMinHeight() || y + 2 >= world.getMaxHeight()) continue;
            double rise = BlockGetterProxy.INSTANCE.getBlockFloorHeight(level, LocationUtils.toBlockPos(new BlockPos(x, y, z)));
            if (!Double.isFinite(rise) || rise < -1 || rise > 1) continue;
            Location target = new Location(world, x + .5, y + rise, z + .5, current.getYaw(), current.getPitch());
            if (!world.getWorldBorder().isInside(target) || !clearColumn(world, x, y, z, target.getBlockY())) continue;
            Object box = AABBProxy.INSTANCE.move$2(bounds, Vec3Proxy.INSTANCE.newInstance(target.getX(), target.getY(), target.getZ()));
            if (!DismountHelperProxy.INSTANCE.canDismountTo(level, rider, box)
                    || !CollisionUtils.test(level, List.of(box), other -> other != rider)) continue;
            if (step == null || Math.abs(rise) < Math.abs(step.getY() - y)) step = target;
            if (rise == 0) break;
        }
        if (step != null) {
            if (SafeScheduler.isFolia()) player.teleportAsync(step);
            else player.teleport(step);
        } else if (readable(world, origin.x(), origin.z())) {
            // Enclosed/low-ceiling configurations retain CE's crouch and swim fallbacks.
            EntityUtils.safeDismount(player, anchor.add(0, stand ? .6885 : -.049, 0));
        }
    }

    private static boolean clearColumn(World world, int x, int y, int z, int feet) {
        for (int height = Math.min(y - 1, feet - 1); height <= feet + 1; height++) {
            if (height < world.getMinHeight()) return false;
            var block = world.getBlockAt(x, height, z);
            if (height >= y || height >= feet) {
                var state = CraftEngineBlocks.getCustomBlockState(block);
                if (state != null && state.visualBlockState().ownerId().asString().equals("minecraft:barrier")) return false;
            }
            switch (block.getType()) {
                case FIRE, SOUL_FIRE, LAVA, MAGMA_BLOCK, CACTUS, CAMPFIRE, SOUL_CAMPFIRE,
                        POWDER_SNOW, SWEET_BERRY_BUSH, POINTED_DRIPSTONE, WITHER_ROSE -> { return false; }
                default -> { }
            }
        }
        return true;
    }

    private static boolean readable(World world, int x, int z) {
        // Collision traversal includes neighboring blocks and entities beyond the target AABB.
        for (int cx = (x - 3) >> 4; cx <= (x + 3) >> 4; cx++) {
            for (int cz = (z - 3) >> 4; cz <= (z + 3) >> 4; cz++) {
                if (!Bukkit.isOwnedByCurrentRegion(world, cx, cz) || !world.isChunkLoaded(cx, cz)) return false;
            }
        }
        return true;
    }
}
