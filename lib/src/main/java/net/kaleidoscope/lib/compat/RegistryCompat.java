package net.kaleidoscope.lib.compat;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Optional;
import net.momirealms.craftengine.bukkit.util.RegistryUtils;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.attribute.Attribute;

/**
 * Multi-version registry access helpers covering 1.21.1 getHolder/get vs 1.21.2+ get/getValue,
 * modern vs legacy Bukkit attributes, and optional MappedRegistry.temporaryUnfrozenMap.
 */
public final class RegistryCompat {
    private static final class MaxHealthHolder {
        static final Attribute INSTANCE = attribute("max_health", "generic.max_health");
    }

    private static volatile MethodHandle getOptionalHolder;
    private static volatile Field temporaryUnfrozenMap;
    private static volatile boolean temporaryMapChecked;

    private RegistryCompat() { }

    public static Attribute maxHealth() {
        return MaxHealthHolder.INSTANCE;
    }

    public static Attribute attribute(String modern, String legacy) {
        Attribute resolved = Registry.ATTRIBUTE.get(NamespacedKey.minecraft(modern));
        return resolved != null ? resolved : Registry.ATTRIBUTE.get(NamespacedKey.minecraft(legacy));
    }

    public static Object getValue(Object registry, Key key) {
        return RegistryUtils.getRegistryValue(registry, IdentifierCompat.fromKey(key));
    }

    public static Object getValue(Object registry, Object nativeIdentifier) {
        return RegistryUtils.getRegistryValue(registry, nativeIdentifier);
    }

    public static Optional<?> getHolder(Object registry, Object nativeIdentifier) {
        MethodHandle handle = resolveHolderGetter(registry.getClass());
        try {
            return (Optional<?>) handle.invoke(registry, nativeIdentifier);
        } catch (Throwable error) {
            if (error instanceof Error err) {
                throw err;
            }
            throw new IllegalStateException("Cannot resolve registry holder for " + nativeIdentifier, error);
        }
    }

    public static Object lookupOrThrow(Object registryKey) {
        return RegistryUtils.lookupOrThrow(registryKey);
    }

    public static Field temporaryUnfrozenMapField() {
        if (!temporaryMapChecked) {
            synchronized (RegistryCompat.class) {
                if (!temporaryMapChecked) {
                    try {
                        Field field = Class.forName("net.minecraft.core.MappedRegistry").getDeclaredField("temporaryUnfrozenMap");
                        field.setAccessible(true);
                        temporaryUnfrozenMap = field;
                    } catch (ReflectiveOperationException absentOnOlderVersion) {
                        temporaryUnfrozenMap = null;
                    }
                    temporaryMapChecked = true;
                }
            }
        }
        return temporaryUnfrozenMap;
    }

    private static MethodHandle resolveHolderGetter(Class<?> registryClass) {
        MethodHandle cached = getOptionalHolder;
        if (cached != null) {
            return cached;
        }
        synchronized (RegistryCompat.class) {
            if (getOptionalHolder != null) {
                return getOptionalHolder;
            }
            Class<?> idClass = IdentifierCompat.nativeClass();
            Class<?> target = EntityClassResolver.resolveOptional("net.minecraft.core.Registry");
            Class<?>[] owners = target != null && target.isAssignableFrom(registryClass)
                    ? new Class<?>[]{target, registryClass}
                    : new Class<?>[]{registryClass};
            for (Class<?> owner : owners) {
                for (String candidate : new String[]{"get", "getHolder"}) {
                    try {
                        Method found = owner.getMethod(candidate, idClass);
                        if (Optional.class.isAssignableFrom(found.getReturnType())) {
                            getOptionalHolder = MethodHandles.publicLookup().unreflect(found);
                            return getOptionalHolder;
                        }
                    } catch (NoSuchMethodException ignoredMissing) {
                        // Try next candidate
                    } catch (IllegalAccessException error) {
                        throw new IllegalStateException("Cannot unreflect Registry holder lookup", error);
                    }
                }
            }
            throw new IllegalStateException("Cannot locate Registry holder lookup method on " + registryClass.getName());
        }
    }
}
