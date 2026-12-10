package net.kaleidoscope.lib.compat;

import java.lang.instrument.Instrumentation;
import java.lang.reflect.Method;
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
    private static volatile Method bindMethod;
    private static volatile Method unbindPairMethod;
    private static volatile Method unbindKeyMethod;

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
        if (bindMethod == null) {
            synchronized (NativeHookInstaller.class) {
                if (bindMethod == null) {
                    try {
                        bindMethod = loaded.getMethod("bind", String.class, Object.class);
                        unbindPairMethod = loaded.getMethod("unbind", String.class, Object.class);
                        unbindKeyMethod = loaded.getMethod("unbind", String.class);
                    } catch (NoSuchMethodException error) {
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
            bindMethod.invoke(null, key, callback);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot bind server hook " + key, error);
        }
    }

    public static void unbind(ClassLoader serverLoader, String key, Object callback) {
        ensureRegistryInjected(serverLoader);
        try {
            unbindPairMethod.invoke(null, key, callback);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot unbind server hook " + key, error);
        }
    }

    public static void unbind(ClassLoader serverLoader, String key) {
        ensureRegistryInjected(serverLoader);
        try {
            unbindKeyMethod.invoke(null, key);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot unbind server hook " + key, error);
        }
    }
}
