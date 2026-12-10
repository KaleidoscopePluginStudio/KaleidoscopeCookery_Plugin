package net.kaleidoscope.lib.compat;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Optional;
import net.momirealms.craftengine.bukkit.util.RegistryUtils;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.proxy.minecraft.core.MappedRegistryProxy;

/**
 * Multi-version registry access helpers covering 1.21.1 getHolder/get vs 1.21.2+ get/getValue
 * and optional MappedRegistry.temporaryUnfrozenMap.
 */
public final class RegistryCompat {
    private static volatile Method getOptionalHolder;
    private static volatile Field temporaryUnfrozenMap;
    private static volatile boolean temporaryMapChecked;

    private RegistryCompat() { }

    public static Object getValue(Object registry, Key key) {
        return RegistryUtils.getRegistryValue(registry, IdentifierCompat.fromKey(key));
    }

    public static Object getValue(Object registry, Object nativeIdentifier) {
        return RegistryUtils.getRegistryValue(registry, nativeIdentifier);
    }

    public static Optional<?> getHolder(Object registry, Object nativeIdentifier) {
        Method method = resolveHolderGetter(registry.getClass());
        try {
            return (Optional<?>) method.invoke(registry, nativeIdentifier);
        } catch (ReflectiveOperationException error) {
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

    private static Method resolveHolderGetter(Class<?> registryClass) {
        Method cached = getOptionalHolder;
        if (cached != null) {
            return cached;
        }
        synchronized (RegistryCompat.class) {
            if (getOptionalHolder != null) {
                return getOptionalHolder;
            }
            Class<?> idClass = IdentifierCompat.nativeClass();
            for (String candidate : new String[]{"get", "getHolder"}) {
                try {
                    Method found = registryClass.getMethod(candidate, idClass);
                    if (Optional.class.isAssignableFrom(found.getReturnType())) {
                        getOptionalHolder = found;
                        return found;
                    }
                } catch (NoSuchMethodException ignoredMissing) {
                    // Try next candidate
                }
            }
            throw new IllegalStateException("Cannot locate Registry holder lookup method on " + registryClass.getName());
        }
    }
}
