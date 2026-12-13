package net.kaleidoscope.lib.doll;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Constructor;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

/**
 * Isolated MethodHandle bridge from main-sourceSet {@link DollEntities} to the compat
 * {@code DollNative} and {@code DollEntityHooks} adapters.
 */
final class DollNativeBridge {
    private static final MethodHandle RAW;
    private static final MethodHandle PREPARE;
    private static final MethodHandle BASE;
    private static final MethodHandle MOVE;
    private static final MethodHandle VELOCITY;
    private static final MethodHandle FRICTION;
    private static final MethodHandle FLUID;
    private static final MethodHandle IMPULSE;
    private static final MethodHandle FREE;
    private static final MethodHandle PICKABLE;
    private static final MethodHandle INVULNERABLE;
    private static final MethodHandle DAMAGE;
    private static final MethodHandle MAY_PLACE;
    private static final MethodHandle CHANGED_DIMENSION;
    private static final MethodHandle STATIONARY_AT;
    private static final MethodHandle TRACK_ACTOR;
    private static final MethodHandle UNTRACK_ACTOR;

    static {
        try {
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            Class<?> compat = Class.forName("net.kaleidoscope.lib.doll.compat.DollNative");
            RAW = lookup.unreflect(compat.getMethod("raw", Entity.class));
            PREPARE = lookup.unreflect(compat.getMethod("prepare", Object.class));
            BASE = lookup.unreflect(compat.getMethod("base", Object.class));
            MOVE = lookup.unreflect(compat.getMethod("move", Object.class));
            VELOCITY = lookup.unreflect(compat.getMethod("velocity", Object.class, Vector.class));
            FRICTION = lookup.unreflect(compat.getMethod("friction", Entity.class, Object.class));
            FLUID = lookup.unreflect(compat.getMethod("fluid", Object.class));
            IMPULSE = lookup.unreflect(compat.getMethod("impulse", Object.class));
            FREE = lookup.unreflect(compat.getMethod("free", Entity.class, Object.class));
            PICKABLE = lookup.unreflect(compat.getMethod("pickable", Entity.class));
            INVULNERABLE = lookup.unreflect(compat.getMethod("invulnerable", Object.class, Object.class));
            DAMAGE = lookup.unreflect(compat.getMethod("damage", Object.class, Object.class, double.class));
            MAY_PLACE = lookup.unreflect(compat.getMethod("mayPlace", Player.class, Block.class, BlockFace.class, ItemStack.class));
            CHANGED_DIMENSION = lookup.unreflect(compat.getMethod("isChangedDimension", Object.class));
            STATIONARY_AT = lookup.unreflect(compat.getMethod(
                    "isStationaryAt", Object.class, double.class, double.class, double.class, float.class, float.class));
            Class<?> hooks = Class.forName("net.kaleidoscope.lib.doll.compat.DollEntityHooks");
            TRACK_ACTOR = lookup.unreflect(hooks.getMethod("trackActor", Object.class));
            UNTRACK_ACTOR = lookup.unreflect(hooks.getMethod("untrackActor", Object.class));
        } catch (ReflectiveOperationException error) {
            throw new ExceptionInInitializerError(error);
        }
    }

    private DollNativeBridge() { }

    static AutoCloseable createHooks(String prefix,
                                     Consumer<Object> tickCb,
                                     Predicate<Object> ownsCb,
                                     Consumer<Object> poseCb,
                                     Function<Object, Object> attachmentCb,
                                     BiFunction<Object, Object[], Boolean> hurtCb,
                                     Function<Object, Object> pickCb) {
        try {
            Class<?> compat = Class.forName("net.kaleidoscope.lib.doll.compat.DollEntityHooks");
            Constructor<?> ctor = compat.getConstructor(
                    String.class, Consumer.class, Predicate.class, Consumer.class,
                    Function.class, BiFunction.class, Function.class);
            return (AutoCloseable) ctor.newInstance(prefix, tickCb, ownsCb, poseCb, attachmentCb, hurtCb, pickCb);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot install DollEntityHooks", error);
        }
    }

    private static RuntimeException propagate(String message, Throwable error) {
        if (error instanceof Error err) {
            throw err;
        }
        return new IllegalStateException(message, error);
    }

    static void trackActor(Object raw) {
        try {
            TRACK_ACTOR.invokeExact(raw);
        } catch (Throwable error) {
            throw propagate("DollEntityHooks.trackActor failed", error);
        }
    }

    static void untrackActor(Object raw) {
        try {
            UNTRACK_ACTOR.invokeExact(raw);
        } catch (Throwable error) {
            throw propagate("DollEntityHooks.untrackActor failed", error);
        }
    }

    static boolean isStationaryAt(Object raw, double x, double y, double z, float yaw, float pitch) {
        try {
            return (boolean) STATIONARY_AT.invokeExact(raw, x, y, z, yaw, pitch);
        } catch (Throwable error) {
            throw propagate("DollNative.isStationaryAt failed", error);
        }
    }

    static Object raw(Entity entity) {
        try {
            return RAW.invokeExact(entity);
        } catch (Throwable error) {
            throw propagate("DollNative.raw failed", error);
        }
    }

    static void prepare(Object raw) {
        try {
            PREPARE.invokeExact(raw);
        } catch (Throwable error) {
            throw propagate("DollNative.prepare failed", error);
        }
    }

    static void base(Object raw) {
        try {
            BASE.invokeExact(raw);
        } catch (Throwable error) {
            throw propagate("DollNative.base failed", error);
        }
    }

    static void move(Object raw) {
        try {
            MOVE.invokeExact(raw);
        } catch (Throwable error) {
            throw propagate("DollNative.move failed", error);
        }
    }

    static void velocity(Object raw, Vector velocity) {
        try {
            VELOCITY.invokeExact(raw, velocity);
        } catch (Throwable error) {
            throw propagate("DollNative.velocity failed", error);
        }
    }

    static float friction(Entity entity, Object raw) {
        try {
            return (float) FRICTION.invokeExact(entity, raw);
        } catch (Throwable error) {
            throw propagate("DollNative.friction failed", error);
        }
    }

    static void fluid(Object raw) {
        try {
            FLUID.invokeExact(raw);
        } catch (Throwable error) {
            throw propagate("DollNative.fluid failed", error);
        }
    }

    static void impulse(Object raw) {
        try {
            IMPULSE.invokeExact(raw);
        } catch (Throwable error) {
            throw propagate("DollNative.impulse failed", error);
        }
    }

    static boolean free(Entity entity, Object raw) {
        try {
            return (boolean) FREE.invokeExact(entity, raw);
        } catch (Throwable error) {
            throw propagate("DollNative.free failed", error);
        }
    }

    static boolean pickable(Entity entity) {
        try {
            return (boolean) PICKABLE.invokeExact(entity);
        } catch (Throwable error) {
            throw propagate("DollNative.pickable failed", error);
        }
    }

    static boolean invulnerable(Object raw, Object source) {
        try {
            return (boolean) INVULNERABLE.invokeExact(raw, source);
        } catch (Throwable error) {
            throw propagate("DollNative.invulnerable failed", error);
        }
    }

    static EntityDamageEvent damage(Object raw, Object source, double amount) {
        try {
            return (EntityDamageEvent) DAMAGE.invokeExact(raw, source, amount);
        } catch (Throwable error) {
            throw propagate("DollNative.damage failed", error);
        }
    }

    static boolean mayPlace(Player player, Block block, BlockFace face, ItemStack stack) {
        try {
            return (boolean) MAY_PLACE.invokeExact(player, block, face, stack);
        } catch (Throwable error) {
            throw propagate("DollNative.mayPlace failed", error);
        }
    }

    static boolean isChangedDimension(Object raw) {
        try {
            return (boolean) CHANGED_DIMENSION.invokeExact(raw);
        } catch (Throwable error) {
            throw propagate("DollNative.isChangedDimension failed", error);
        }
    }
}
