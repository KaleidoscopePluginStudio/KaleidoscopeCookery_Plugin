package net.kaleidoscope.lib.compat;

import java.lang.reflect.Constructor;
import java.util.Objects;

/**
 * Generic reflective loader for isolated {@code src/compat/java} adapters without compile-time NMS coupling.
 */
public final class CompatLoader {
    private CompatLoader() { }

    public static <T> T create(String className, Class<T> iface) {
        return create(className, iface, new Class<?>[0]);
    }

    public static <T> T create(String className, Class<T> iface, Class<?> paramType, Object arg) {
        return create(className, iface, new Class<?>[]{paramType}, arg);
    }

    public static <T> T create(String className, Class<T> iface, Class<?>[] paramTypes, Object... args) {
        return instantiate(iface, className, iface, false, paramTypes, args);
    }

    /** Use an addon-local anchor when the exposed contract belongs to the JDK or server API. */
    public static <T> T createFrom(Class<?> anchor, String className, Class<T> iface) {
        return instantiate(anchor, className, iface, false, new Class<?>[0]);
    }

    public static <T> T createFrom(Class<?> anchor, String className, Class<T> iface, Class<?> paramType, Object arg) {
        return instantiate(anchor, className, iface, false, new Class<?>[]{paramType}, arg);
    }

    public static <T> T createOptional(String className, Class<T> iface) {
        return createOptional(className, iface, new Class<?>[0]);
    }

    public static <T> T createOptional(String className, Class<T> iface, Class<?> paramType, Object arg) {
        return createOptional(className, iface, new Class<?>[]{paramType}, arg);
    }

    public static <T> T createOptional(String className, Class<T> iface, Class<?>[] paramTypes, Object... args) {
        return instantiate(iface, className, iface, true, paramTypes, args);
    }

    private static <T> T instantiate(Class<?> anchor, String className, Class<T> iface, boolean optional,
                                     Class<?>[] paramTypes, Object... args) {
        Objects.requireNonNull(anchor, "anchor");
        Objects.requireNonNull(className, "className");
        Objects.requireNonNull(iface, "iface");
        Objects.requireNonNull(paramTypes, "paramTypes");
        Class<?> impl;
        try {
            impl = Class.forName(className, true, anchor.getClassLoader());
        } catch (ClassNotFoundException | LinkageError unavailable) {
            if (optional) return null;
            throw new IllegalStateException("Cannot load compat adapter " + className + " via " + anchor.getName(), unavailable);
        }
        try {
            Constructor<?> ctor = impl.getDeclaredConstructor(paramTypes);
            ctor.setAccessible(true);
            return iface.cast(ctor.newInstance(args));
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot instantiate compat adapter " + className, error);
        }
    }
}
