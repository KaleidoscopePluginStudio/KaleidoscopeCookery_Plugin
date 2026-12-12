package ict.minesunshineone.cookery.effect.compat;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.core.block.DelegatingBlock;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.util.BoundingBox;

/** 1.21.1-26.3 randomTeleport floor/collision rules without moving the entity during search. */
public final class DodgeLanding {
    private static final Method MAKE_BOUNDING_BOX = findMakeBoundingBox();
    private final Map<BlockState, Boolean> vanillaFloor = new ConcurrentHashMap<>();

    private static Method findMakeBoundingBox() {
        try {
            Method method = Entity.class.getDeclaredMethod("makeBoundingBox", Vec3.class);
            method.setAccessible(true);
            return method;
        } catch (NoSuchMethodException legacy1211) {
            return null;
        }
    }

    private boolean floor(BlockState state) {
        Block block = state.getBlock();
        if (block == Blocks.COBWEB || block == Blocks.BAMBOO_SAPLING) {
            return false;
        }
        if (block instanceof DelegatingBlock) {
            return state.isSolid();
        }
        return this.vanillaFloor.computeIfAbsent(state, BlockState::isSolid);
    }

    private boolean known(LivingEntity actor, Location candidate) {
        if (!Bukkit.isOwnedByCurrentRegion(actor) || !actor.isValid() || actor.getWorld() != candidate.getWorld()) {
            return false;
        }
        try {
            candidate.checkFinite();
        } catch (IllegalArgumentException invalid) {
            return false;
        }
        World world = candidate.getWorld();
        if (!world.getWorldBorder().isInside(candidate)) {
            return false;
        }
        Location origin = actor.getLocation();
        BoundingBox box = actor.getBoundingBox();
        double dx = candidate.getX() - origin.getX();
        double dz = candidate.getZ() - origin.getZ();
        for (int cx = ((int) Math.floor(box.getMinX() + dx - 1)) >> 4; cx <= ((int) Math.floor(box.getMaxX() + dx + 1)) >> 4; cx++) {
            for (int cz = ((int) Math.floor(box.getMinZ() + dz - 1)) >> 4; cz <= ((int) Math.floor(box.getMaxZ() + dz + 1)) >> 4; cz++) {
                if (!world.isChunkLoaded(cx, cz) || !Bukkit.isOwnedByCurrentRegion(world, cx, cz)) {
                    return false;
                }
            }
        }
        return true;
    }

    public boolean safe(LivingEntity actor, Location candidate) {
        if (!this.known(actor, candidate)) {
            return false;
        }
        try {
            Level level = (Level) BukkitAdaptor.adapt(candidate.getWorld()).minecraftWorld();
            Entity rawActor = (Entity) BukkitAdaptor.adapt(actor).minecraftEntity();
            AABB rawBox = MAKE_BOUNDING_BOX != null
                    ? (AABB) MAKE_BOUNDING_BOX.invoke(rawActor, new Vec3(candidate.getX(), candidate.getY(), candidate.getZ()))
                    : rawActor.getDimensions(rawActor.getPose()).makeBoundingBox(candidate.getX(), candidate.getY(), candidate.getZ());
            return level.noCollision(rawActor, rawBox) && !level.containsAnyLiquid(rawBox);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot check dodge collision", error);
        }
    }

    public Location find(LivingEntity actor, Location candidate) {
        if (!this.known(actor, candidate)) {
            return null;
        }
        World world = candidate.getWorld();
        Level level = (Level) BukkitAdaptor.adapt(world).minecraftWorld();
        BlockPos top = new BlockPos(candidate.getBlockX(), candidate.getBlockY(), candidate.getBlockZ());
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int y = candidate.getBlockY(); y > world.getMinHeight(); y--) {
            cursor.setWithOffset(top, 0, y - candidate.getBlockY() - 1, 0);
            if (!this.floor(level.getBlockState(cursor))) {
                continue;
            }
            Location landing = candidate.clone();
            landing.setY(candidate.getY() - (candidate.getBlockY() - y));
            return this.safe(actor, landing) ? landing : null;
        }
        return null;
    }

    public void arrived(LivingEntity actor) {
        Entity raw = (Entity) BukkitAdaptor.adapt(actor).minecraftEntity();
        Level level = (Level) BukkitAdaptor.adapt(actor.getWorld()).minecraftWorld();
        level.broadcastEntityEvent(raw, (byte) 46);
        if (raw instanceof PathfinderMob && actor instanceof Mob mob) {
            mob.getPathfinder().stopPathfinding();
        }
        raw.playSound(SoundEvents.ENDERMAN_TELEPORT, 1f, 1f);
    }
}
