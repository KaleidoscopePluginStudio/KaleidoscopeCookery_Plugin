package net.kaleidoscope.lib.doll.compat;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.util.VersionHelper;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.entity.CraftEntityProxy;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.craftbukkit.event.CraftEventFactory;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.util.Vector;

/**
 * Multi-version (1.21.1-26.3) native entity-doll movement and damage helpers.
 */
public final class DollNative {
    private static final MethodHandle GROUND_POS;
    private static final MethodHandle FLUID;
    private static final MethodHandle NEEDS_SYNC_SETTER;
    private static volatile Method legacyInvulnerableMethod;

    static {
        try {
            MethodHandles.Lookup lookup = MethodHandles.lookup();
            Method ground = Entity.class.getDeclaredMethod("getOnPos", float.class);
            ground.setAccessible(true);
            GROUND_POS = lookup.unreflect(ground);

            Method fluid;
            try {
                fluid = Entity.class.getDeclaredMethod("updateFluidInteraction");
            } catch (NoSuchMethodException legacy) {
                fluid = Entity.class.getDeclaredMethod("updateInWaterStateAndDoFluidPushing");
            }
            fluid.setAccessible(true);
            FLUID = lookup.unreflect(fluid);

            Field syncField;
            try {
                syncField = Entity.class.getDeclaredField("needsSync");
            } catch (NoSuchFieldException legacy) {
                syncField = Entity.class.getDeclaredField("hasImpulse");
            }
            syncField.setAccessible(true);
            NEEDS_SYNC_SETTER = lookup.unreflectSetter(syncField);
        } catch (ReflectiveOperationException error) {
            throw new ExceptionInInitializerError(error);
        }
    }

    private DollNative() { }

    public static Object raw(org.bukkit.entity.Entity entity) {
        return CraftEntityProxy.INSTANCE.getEntity(entity);
    }

    public static void prepare(Object raw) {
        ((Entity) raw).noPhysics = false;
    }

    public static void base(Object raw) {
        ((Entity) raw).baseTick();
    }

    public static void move(Object raw) {
        Entity entity = (Entity) raw;
        entity.move(MoverType.SELF, entity.getDeltaMovement());
    }

    public static void velocity(Object raw, Vector value) {
        ((Entity) raw).setDeltaMovement(value.getX(), value.getY(), value.getZ());
    }

    public static float friction(org.bukkit.entity.Entity entity, Object raw) {
        try {
            BlockPos pos = (BlockPos) GROUND_POS.invoke((Entity) raw, 0.999999f);
            BlockState state = ((Level) BukkitAdaptor.adapt(entity.getWorld()).minecraftWorld()).getBlockStateIfLoaded(pos);
            return state == null ? 0.6f : state.getBlock().getFriction();
        } catch (Throwable error) {
            throw new IllegalStateException("Native entity-doll friction lookup failed", error);
        }
    }

    public static void fluid(Object raw) {
        try {
            FLUID.invoke((Entity) raw);
        } catch (Throwable error) {
            throw new IllegalStateException("Native entity-doll fluid update failed", error);
        }
    }

    public static void impulse(Object raw) {
        try {
            NEEDS_SYNC_SETTER.invoke((Entity) raw, true);
        } catch (Throwable error) {
            throw new IllegalStateException("Native entity-doll impulse update failed", error);
        }
    }

    public static boolean free(org.bukkit.entity.Entity entity, Object raw) {
        return ((Level) BukkitAdaptor.adapt(entity.getWorld()).minecraftWorld()).noCollision((Entity) raw);
    }

    public static boolean pickable(org.bukkit.entity.Entity entity) {
        return ((Entity) raw(entity)).isPickable();
    }

    public static boolean invulnerable(Object raw, Object source) {
        if (VersionHelper.isOrAbove1_21_2) {
            return ((Entity) raw).isInvulnerableToBase((DamageSource) source);
        }
        try {
            Method method = legacyInvulnerableMethod;
            if (method == null) {
                method = Entity.class.getMethod("isInvulnerableTo", DamageSource.class);
                legacyInvulnerableMethod = method;
            }
            return (boolean) method.invoke(raw, source);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot check legacy entity invulnerability", error);
        }
    }

    public static EntityDamageEvent damage(Object raw, Object source, double amount) {
        return CraftEventFactory.callNonLivingEntityDamageEvent((Entity) raw, (DamageSource) source, amount, false);
    }

    public static boolean isChangedDimension(Object raw) {
        return ((Entity) raw).getRemovalReason() == Entity.RemovalReason.CHANGED_DIMENSION;
    }

    public static boolean isStationaryAt(Object raw, double x, double y, double z, float yaw, float pitch) {
        Entity entity = (Entity) raw;
        return entity.getX() == x
                && entity.getY() == y
                && entity.getZ() == z
                && entity.getYRot() == yaw
                && entity.getXRot() == pitch;
    }

    public static boolean mayPlace(org.bukkit.entity.Player player, Block block, BlockFace face,
                                   org.bukkit.inventory.ItemStack stack) {
        return ((Player) raw(player)).mayUseItemAt(
                new BlockPos(block.getX(), block.getY(), block.getZ()),
                Direction.valueOf(face.name()),
                (ItemStack) ItemStackUtils.wrap(stack).minecraftItem()
        );
    }
}
