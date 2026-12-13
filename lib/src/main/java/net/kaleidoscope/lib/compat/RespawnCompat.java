package net.kaleidoscope.lib.compat;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.function.Consumer;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/**
 * Multi-version (MC 1.21.1-26.3) player respawn location facade delegating to NMS compat code
 * without leaking server-version types into the main sourceSet.
 */
public final class RespawnCompat {
    public record RespawnPoint(World world, int x, int y, int z) { }

    public interface RespawnSnapshot {
        Location hintBlock();

        void resolve(Plugin plugin, Consumer<Location> onFound);
    }

    private static final class Adapter {
        static final Method SNAPSHOT;
        static final Method TARGET;
        static final Method SAFE;

        static {
            try {
                Class<?> impl = Class.forName("net.kaleidoscope.lib.compat.RespawnCompatImpl");
                SNAPSHOT = impl.getMethod("snapshot", Player.class);
                TARGET = impl.getMethod("respawnTarget", Player.class);
                SAFE = impl.getMethod("isPositionSafe", World.class, int.class, int.class, int.class);
            } catch (ReflectiveOperationException error) {
                throw new ExceptionInInitializerError(error);
            }
        }
    }

    private RespawnCompat() { }

    /**
     * Captures a Folia-safe snapshot of the player's configured respawn block (bed/anchor)
     * that can asynchronously load surrounding chunks and validate the exact stand-up position.
     * Returns {@code null} when the player has no configured respawn point.
     */
    public static RespawnSnapshot snapshot(Player player) {
        if (player == null) {
            return null;
        }
        return (RespawnSnapshot) invoke(Adapter.SNAPSHOT, player);
    }

    /**
     * Reads the player's raw respawn coordinate (falling back to the overworld/dimension spawn point).
     */
    public static RespawnPoint respawnTarget(Player player) {
        if (player == null) {
            return null;
        }
        return (RespawnPoint) invoke(Adapter.TARGET, player);
    }

    /**
     * Checks whether the given block coordinate has clear feet/head collision and solid/liquid support below.
     */
    public static boolean isPositionSafe(World world, int x, int y, int z) {
        if (world == null) {
            return false;
        }
        return (boolean) invoke(Adapter.SAFE, world, x, y, z);
    }

    private static Object invoke(Method method, Object... args) {
        try {
            return method.invoke(null, args);
        } catch (InvocationTargetException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof Error err) {
                throw err;
            }
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException("RespawnCompat call failed", cause);
        } catch (IllegalAccessException error) {
            throw new IllegalStateException("Cannot access RespawnCompatImpl", error);
        }
    }
}
