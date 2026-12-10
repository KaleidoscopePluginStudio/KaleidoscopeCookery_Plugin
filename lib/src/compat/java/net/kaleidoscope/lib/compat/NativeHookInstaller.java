package net.kaleidoscope.lib.compat;

import java.lang.instrument.Instrumentation;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import net.kaleidoscope.lib.hook.BridgeBytecode;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.momirealms.craftengine.libraries.bytebuddy.pool.TypePool;

/**
 * Injects single-class bridge classes (including NativeHookRegistry) into the server ClassLoader
 * and provides shared ByteBuddy Instrumentation access.
 */
public final class NativeHookInstaller {
    private static volatile MethodHandle bindHandle;
    private static volatile MethodHandle unbindPairHandle;
    private static volatile MethodHandle unbindKeyHandle;
    private static volatile MethodHandle allocateSlotHandle;
    private static volatile MethodHandle bindSlotHandle;
    private static volatile MethodHandle unbindSlotPairHandle;
    private static volatile MethodHandle unbindSlotHandle;
    private static volatile MethodHandle setSlotActiveHandle;

    private NativeHookInstaller() { }

    public static Instrumentation instrumentation() {
        try {
            return ByteBuddyAgent.getInstrumentation();
        } catch (IllegalStateException unavailable) {
            return ByteBuddyAgent.install();
        }
    }

    public static Class<?> injectClass(ClassLoader serverLoader, Class<?> sourceClass, Class<?>... companions) {
        String name = sourceClass.getName();
        synchronized (serverLoader) {
            try {
                return Class.forName(name, false, serverLoader);
            } catch (ClassNotFoundException absent) {
                net.momirealms.craftengine.libraries.bytebuddy.dynamic.ClassFileLocator locator = BridgeBytecode.locator(sourceClass.getClassLoader());
                TypePool pool = TypePool.Default.of(locator);
                net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType.Unloaded<?> main =
                        new ByteBuddy().redefine(pool.describe(name).resolve(), locator).make();
                for (Class<?> companion : companions) {
                    net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType.Unloaded<?> extra =
                            new ByteBuddy().redefine(pool.describe(companion.getName()).resolve(), locator).make();
                    main = main.include(extra);
                }
                return main.load(serverLoader, ClassLoadingStrategy.Default.INJECTION).getLoaded();
            }
        }
    }

    public static Class<?> ensureRegistryInjected(ClassLoader serverLoader) {
        Class<?> loaded = injectClass(serverLoader, NativeHookRegistry.class);
        if (setSlotActiveHandle == null) {
            synchronized (NativeHookInstaller.class) {
                if (setSlotActiveHandle == null) {
                    try {
                        MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                        bindHandle = lookup.unreflect(loaded.getMethod("bind", String.class, Object.class));
                        unbindPairHandle = lookup.unreflect(loaded.getMethod("unbind", String.class, Object.class));
                        unbindKeyHandle = lookup.unreflect(loaded.getMethod("unbind", String.class));
                        allocateSlotHandle = lookup.unreflect(loaded.getMethod("allocateSlot", String.class));
                        bindSlotHandle = lookup.unreflect(loaded.getMethod("bindSlot", int.class, Object.class));
                        unbindSlotPairHandle = lookup.unreflect(loaded.getMethod("unbindSlot", int.class, Object.class));
                        unbindSlotHandle = lookup.unreflect(loaded.getMethod("unbindSlot", int.class));
                        setSlotActiveHandle = lookup.unreflect(loaded.getMethod("setSlotActive", int.class, boolean.class));
                    } catch (ReflectiveOperationException error) {
                        throw new IllegalStateException("Injected NativeHookRegistry missing expected methods", error);
                    }
                }
            }
        }
        return loaded;
    }

    public static void bind(ClassLoader serverLoader, String key, Object callback) {
        ensureRegistryInjected(serverLoader);
        try {
            bindHandle.invokeExact(key, callback);
        } catch (Throwable error) {
            throw propagate("Cannot bind server hook " + key, error);
        }
    }

    public static void unbind(ClassLoader serverLoader, String key, Object callback) {
        ensureRegistryInjected(serverLoader);
        try {
            unbindPairHandle.invokeExact(key, callback);
        } catch (Throwable error) {
            throw propagate("Cannot unbind server hook " + key, error);
        }
    }

    public static void unbind(ClassLoader serverLoader, String key) {
        ensureRegistryInjected(serverLoader);
        try {
            unbindKeyHandle.invokeExact(key);
        } catch (Throwable error) {
            throw propagate("Cannot unbind server hook " + key, error);
        }
    }

    public static int allocateSlot(ClassLoader serverLoader, String key) {
        ensureRegistryInjected(serverLoader);
        try {
            return (int) allocateSlotHandle.invokeExact(key);
        } catch (Throwable error) {
            throw propagate("Cannot allocate server hook slot " + key, error);
        }
    }

    public static void bindSlot(ClassLoader serverLoader, int slot, Object callback) {
        ensureRegistryInjected(serverLoader);
        try {
            bindSlotHandle.invokeExact(slot, callback);
        } catch (Throwable error) {
            throw propagate("Cannot bind server hook slot " + slot, error);
        }
    }

    public static void unbindSlot(ClassLoader serverLoader, int slot, Object expected) {
        ensureRegistryInjected(serverLoader);
        try {
            unbindSlotPairHandle.invokeExact(slot, expected);
        } catch (Throwable error) {
            throw propagate("Cannot unbind server hook slot " + slot, error);
        }
    }

    public static void unbindSlot(ClassLoader serverLoader, int slot) {
        ensureRegistryInjected(serverLoader);
        try {
            unbindSlotHandle.invokeExact(slot);
        } catch (Throwable error) {
            throw propagate("Cannot unbind server hook slot " + slot, error);
        }
    }

    public static void setSlotActive(ClassLoader serverLoader, int slot, boolean active) {
        ensureRegistryInjected(serverLoader);
        try {
            setSlotActiveHandle.invokeExact(slot, active);
        } catch (Throwable error) {
            throw propagate("Cannot toggle server hook slot " + slot, error);
        }
    }

    private static RuntimeException propagate(String message, Throwable error) {
        if (error instanceof Error err) {
            throw err;
        }
        if (error instanceof RuntimeException runtime) {
            return runtime;
        }
        return new IllegalStateException(message, error);
    }
}
