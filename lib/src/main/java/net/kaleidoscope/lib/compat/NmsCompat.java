package net.kaleidoscope.lib.compat;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.entity.CraftEntityProxy;
import net.momirealms.craftengine.proxy.minecraft.world.entity.EntityProxy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

/**
 * Multi-version (1.21.1-26.3) replacement for version-specific Spigot NMS bridges.
 * Uses CraftEngine 26.11 proxies plus startup-cached Mojang-mapped handles.
 */
public final class NmsCompat {
    private static volatile Object litProperty;
    private static volatile Class<?> mobClass;
    private static volatile MethodHandle controllingPassenger;
    private static volatile Class<?> teleportPacketClass;
    private static volatile Class<?> spectatePacketClass;
    private static volatile Class<?> clientCommandPacketClass;
    private static volatile MethodHandle clientCommandAction;
    private static volatile Object performRespawnAction;
    private static volatile boolean initialized;

    private NmsCompat() { }

    private static void ensureInitialized() {
        if (initialized) {
            return;
        }
        synchronized (NmsCompat.class) {
            if (initialized) {
                return;
            }
            try {
                Class<?> props = Class.forName("net.minecraft.world.level.block.state.properties.BlockStateProperties");
                Field litField = props.getField("LIT");
                litProperty = litField.get(null);

                mobClass = Class.forName("net.minecraft.world.entity.Mob");
                Method ctrlMethod = mobClass.getMethod("getControllingPassenger");
                controllingPassenger = MethodHandles.publicLookup().unreflect(ctrlMethod)
                        .asType(MethodType.methodType(Object.class, Object.class));

                teleportPacketClass = Class.forName("net.minecraft.network.protocol.game.ServerboundTeleportToEntityPacket");
                spectatePacketClass = findOptionalClass("net.minecraft.network.protocol.game.ServerboundSpectatorActionPacket");
                if (spectatePacketClass == null) {
                    spectatePacketClass = findOptionalClass("net.minecraft.network.protocol.game.ServerboundSpectateEntityPacket");
                }

                clientCommandPacketClass = Class.forName("net.minecraft.network.protocol.game.ServerboundClientCommandPacket");
                clientCommandAction = MethodHandles.publicLookup().unreflect(clientCommandPacketClass.getMethod("getAction"))
                        .asType(MethodType.methodType(Object.class, Object.class));
                Class<?> actionEnum = Class.forName("net.minecraft.network.protocol.game.ServerboundClientCommandPacket$Action");
                performRespawnAction = actionEnum.getField("PERFORM_RESPAWN").get(null);
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException("Failed to initialize NmsCompat bindings", error);
            }
            initialized = true;
        }
    }

    private static Class<?> findOptionalClass(String name) {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException absent) {
            return null;
        }
    }

    public static Object litBlockStateProperty() {
        ensureInitialized();
        return litProperty;
    }

    public static Object bukkitEntity(Object nmsEntity) {
        if (nmsEntity == null) {
            return null;
        }
        return EntityProxy.INSTANCE.getBukkitEntity(nmsEntity);
    }

    public static Player bukkitPlayer(Object nmsEntity) {
        Object bukkit = bukkitEntity(nmsEntity);
        return bukkit instanceof Player player ? player : null;
    }

    public static Object nmsHandle(Entity entity) {
        if (entity == null) {
            return null;
        }
        return CraftEntityProxy.INSTANCE.getEntity(entity);
    }

    public static boolean hasControllingPassenger(Entity entity) {
        Object handle = nmsHandle(entity);
        if (handle == null) {
            return false;
        }
        ensureInitialized();
        if (!mobClass.isInstance(handle)) {
            return false;
        }
        try {
            return controllingPassenger.invokeExact(handle) != null;
        } catch (Throwable error) {
            if (error instanceof Error err) {
                throw err;
            }
            throw new IllegalStateException("Cannot inspect controlling passenger", error);
        }
    }

    public static boolean isSpectatePacket(Object packet) {
        if (packet == null) {
            return false;
        }
        ensureInitialized();
        if (teleportPacketClass.isInstance(packet)) {
            return true;
        }
        return spectatePacketClass != null && spectatePacketClass.isInstance(packet);
    }

    public static boolean isPerformRespawnPacket(Object packet) {
        if (packet == null) {
            return false;
        }
        ensureInitialized();
        if (!clientCommandPacketClass.isInstance(packet)) {
            return false;
        }
        try {
            return clientCommandAction.invokeExact(packet) == performRespawnAction;
        } catch (Throwable error) {
            if (error instanceof Error err) {
                throw err;
            }
            throw new IllegalStateException("Cannot inspect client command packet action", error);
        }
    }
}
