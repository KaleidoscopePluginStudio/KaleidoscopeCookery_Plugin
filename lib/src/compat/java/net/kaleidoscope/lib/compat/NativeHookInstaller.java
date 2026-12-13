package net.kaleidoscope.lib.compat;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.instrument.Instrumentation;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntFunction;
import java.util.function.UnaryOperator;
import net.kaleidoscope.lib.hook.BridgeBytecode;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.scaffold.TypeValidation;
import net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatcher;
import net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers;
import net.momirealms.craftengine.libraries.bytebuddy.pool.TypePool;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;

/**
 * Injects single-class bridge classes (including NativeHookRegistry) into the server ClassLoader
 * and provides shared ByteBuddy Instrumentation, retransformation, and slotted hook lifecycle helpers.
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

    /**
     * Transform-time parameter annotation for binding an allocated {@link NativeHookRegistry} slot
     * index into ByteBuddy {@link Advice} methods via {@link #adviceForSlot(Class, int)}.
     */
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.PARAMETER)
    public @interface HookSlot { }

    /**
     * Handle for a ByteBuddy retransformation hook with atomic rollback on incomplete transformation
     * and idempotent {@link #close()}.
     */
    public static final class InstalledHook implements AutoCloseable {
        private final Instrumentation instrumentation;
        private final ResettableClassFileTransformer transformer;
        private boolean closed;

        private InstalledHook(Instrumentation instrumentation, ResettableClassFileTransformer transformer) {
            this.instrumentation = instrumentation;
            this.transformer = transformer;
        }

        @Override
        public synchronized void close() {
            if (this.closed) {
                return;
            }
            if (!this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
                throw new IllegalStateException("Native hook transformer reset was rejected: " + this.transformer);
            }
            this.closed = true;
        }
    }

    /**
     * Handle for a {@link NativeHookRegistry}-backed slotted retransformation hook.
     * Owns slot allocation, activation toggling, binding, retransformation, and atomic rollback/cleanup.
     */
    public static final class SlottedHook implements AutoCloseable {
        private final ClassLoader serverLoader;
        private final int slot;
        private final Object callback;
        private final InstalledHook hook;
        private boolean closed;

        private SlottedHook(ClassLoader serverLoader, int slot, Object callback, InstalledHook hook) {
            this.serverLoader = serverLoader;
            this.slot = slot;
            this.callback = callback;
            this.hook = hook;
        }

        public int slot() {
            return this.slot;
        }

        public synchronized void setActive(boolean active) {
            if (!this.closed) {
                setSlotActive(this.serverLoader, this.slot, active);
            }
        }

        @Override
        public synchronized void close() {
            if (this.closed) {
                return;
            }
            this.closed = true;
            setSlotActive(this.serverLoader, this.slot, false);
            try {
                this.hook.close();
            } finally {
                unbindSlot(this.serverLoader, this.slot, this.callback);
            }
        }
    }

    private static volatile Instrumentation cachedInstrumentation;

    private NativeHookInstaller() { }

    public static Instrumentation instrumentation() {
        Instrumentation existing = cachedInstrumentation;
        if (existing != null) {
            return existing;
        }
        try {
            existing = ByteBuddyAgent.getInstrumentation();
            if (existing != null) {
                cachedInstrumentation = existing;
                return existing;
            }
        } catch (IllegalStateException unavailable) {
            // Fall through to CraftEngine RuntimePatcher and ByteBuddyAgent.install().
        }
        Instrumentation fromCraftEngine = tryCraftEngineInstrumentation();
        if (fromCraftEngine != null) {
            cachedInstrumentation = fromCraftEngine;
            return fromCraftEngine;
        }
        try {
            Instrumentation installed = ByteBuddyAgent.install();
            cachedInstrumentation = installed;
            return installed;
        } catch (RuntimeException | Error error) {
            throw new IllegalStateException(
                    "Unable to acquire JVM Instrumentation (ensure CraftEngine RuntimePatcher JNI is active "
                            + "or pass -XX:+EnableDynamicAgentLoading on JDK 21+)",
                    error);
        }
    }

    private static Instrumentation tryCraftEngineInstrumentation() {
        try {
            Class<?> patcher = Class.forName("net.momirealms.craftengine.bukkit.plugin.agent.RuntimePatcher");
            Field field = patcher.getDeclaredField("instrumentation");
            field.setAccessible(true);
            Object current = field.get(null);
            if (current instanceof Instrumentation inst) {
                return inst;
            }
            Method method = patcher.getDeclaredMethod("instrumentation");
            method.setAccessible(true);
            Object resolved = method.invoke(null);
            if (resolved instanceof Instrumentation inst) {
                return inst;
            }
        } catch (ReflectiveOperationException | LinkageError | SecurityException unavailable) {
            // Fall back to direct ByteBuddyAgent.install().
        }
        return null;
    }

    public static Advice adviceForSlot(Class<?> adviceClass, int slot) {
        return Advice.withCustomMapping().bind(HookSlot.class, slot).to(adviceClass);
    }

    public static InstalledHook retransform(String description,
                                            ElementMatcher<? super TypeDescription> typeMatcher,
                                            int expectedCount,
                                            AgentBuilder.Transformer transformer) {
        return retransform(description, typeMatcher, expectedCount, false, null, transformer);
    }

    public static InstalledHook retransform(String description,
                                            ElementMatcher<? super TypeDescription> typeMatcher,
                                            int expectedCount,
                                            boolean disableTypeValidation,
                                            AgentBuilder.Transformer transformer) {
        return retransform(description, typeMatcher, expectedCount, disableTypeValidation, null, transformer);
    }

    public static InstalledHook retransform(String description,
                                            ElementMatcher<? super TypeDescription> typeMatcher,
                                            int expectedCount,
                                            boolean disableTypeValidation,
                                            UnaryOperator<AgentBuilder> customizer,
                                            AgentBuilder.Transformer transformer) {
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(typeMatcher, "typeMatcher");
        Objects.requireNonNull(transformer, "transformer");
        Instrumentation instrumentation = instrumentation();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicInteger changed = new AtomicInteger();
        AgentBuilder builder = disableTypeValidation
                ? new AgentBuilder.Default(new ByteBuddy().with(TypeValidation.DISABLED))
                : new AgentBuilder.Default();
        builder = builder
                .disableClassFormatChanges()
                .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
        if (customizer != null) {
            builder = Objects.requireNonNull(customizer.apply(builder), "customizer returned null AgentBuilder");
        }
        ResettableClassFileTransformer installed = builder
                .with(new AgentBuilder.Listener.Adapter() {
                    @Override
                    public void onError(String typeName, ClassLoader loader, JavaModule module, boolean loaded, Throwable error) {
                        failure.compareAndSet(null, error);
                    }

                    @Override
                    public void onTransformation(TypeDescription type, ClassLoader loader, JavaModule module, boolean loaded, DynamicType dynamic) {
                        changed.incrementAndGet();
                    }
                })
                .type(typeMatcher)
                .transform(transformer)
                .installOn(instrumentation);
        if (failure.get() != null || changed.get() != expectedCount) {
            installed.reset(instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            throw new IllegalStateException(
                    description + " hook incomplete (transformed=" + changed.get() + ", expected=" + expectedCount + ")",
                    failure.get());
        }
        return new InstalledHook(instrumentation, installed);
    }

    public static InstalledHook retransform(String description,
                                            Set<String> expectedTypes,
                                            AgentBuilder.Transformer transformer) {
        return retransform(description, expectedTypes, false, null, transformer);
    }

    public static InstalledHook retransform(String description,
                                            Set<String> expectedTypes,
                                            boolean disableTypeValidation,
                                            AgentBuilder.Transformer transformer) {
        return retransform(description, expectedTypes, disableTypeValidation, null, transformer);
    }

    public static InstalledHook retransform(String description,
                                            Set<String> expectedTypes,
                                            boolean disableTypeValidation,
                                            UnaryOperator<AgentBuilder> customizer,
                                            AgentBuilder.Transformer transformer) {
        return retransform(instrumentation(), description, expectedTypes, disableTypeValidation, customizer, transformer);
    }

    public static InstalledHook retransform(Instrumentation instrumentation,
                                            String description,
                                            Set<String> expectedTypes,
                                            AgentBuilder.Transformer transformer) {
        return retransform(instrumentation, description, expectedTypes, false, null, transformer);
    }

    public static InstalledHook retransform(Instrumentation instrumentation,
                                            String description,
                                            Set<String> expectedTypes,
                                            boolean disableTypeValidation,
                                            UnaryOperator<AgentBuilder> customizer,
                                            AgentBuilder.Transformer transformer) {
        Objects.requireNonNull(instrumentation, "instrumentation");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(expectedTypes, "expectedTypes");
        Objects.requireNonNull(transformer, "transformer");
        if (expectedTypes.isEmpty()) {
            throw new IllegalArgumentException("expectedTypes cannot be empty");
        }
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Set<String> applied = ConcurrentHashMap.newKeySet();
        AgentBuilder builder = disableTypeValidation
                ? new AgentBuilder.Default(new ByteBuddy().with(TypeValidation.DISABLED))
                : new AgentBuilder.Default();
        builder = builder
                .disableClassFormatChanges()
                .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
        if (customizer != null) {
            builder = Objects.requireNonNull(customizer.apply(builder), "customizer returned null AgentBuilder");
        }
        ResettableClassFileTransformer installed = builder
                .with(new AgentBuilder.Listener.Adapter() {
                    @Override
                    public void onError(String typeName, ClassLoader loader, JavaModule module, boolean loaded, Throwable error) {
                        failure.compareAndSet(null, error);
                    }

                    @Override
                    public void onTransformation(TypeDescription type, ClassLoader loader, JavaModule module, boolean loaded, DynamicType dynamic) {
                        applied.add(type.getName());
                    }
                })
                .type(ElementMatchers.namedOneOf(expectedTypes.toArray(String[]::new)))
                .transform(transformer)
                .installOn(instrumentation);
        if (failure.get() != null || !applied.containsAll(expectedTypes)) {
            installed.reset(instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            throw new IllegalStateException(
                    description + " hook incomplete (transformed=" + applied + ", expected=" + expectedTypes + ")",
                    failure.get());
        }
        return new InstalledHook(instrumentation, installed);
    }

    public static SlottedHook installSlotted(ClassLoader serverLoader,
                                             String key,
                                             Object callback,
                                             ElementMatcher<? super TypeDescription> typeMatcher,
                                             int expectedCount,
                                             IntFunction<AgentBuilder.Transformer> transformerFactory) {
        return installSlotted(serverLoader, key, callback, typeMatcher, expectedCount, false, true, transformerFactory);
    }

    public static SlottedHook installSlotted(ClassLoader serverLoader,
                                             String key,
                                             Object callback,
                                             ElementMatcher<? super TypeDescription> typeMatcher,
                                             int expectedCount,
                                             boolean disableTypeValidation,
                                             boolean initiallyActive,
                                             IntFunction<AgentBuilder.Transformer> transformerFactory) {
        Objects.requireNonNull(serverLoader, "serverLoader");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(callback, "callback");
        Objects.requireNonNull(transformerFactory, "transformerFactory");
        int slot = allocateSlot(serverLoader, key);
        bindSlot(serverLoader, slot, callback);
        setSlotActive(serverLoader, slot, initiallyActive);
        try {
            InstalledHook installed = retransform(
                    key, typeMatcher, expectedCount, disableTypeValidation, transformerFactory.apply(slot));
            return new SlottedHook(serverLoader, slot, callback, installed);
        } catch (Throwable error) {
            setSlotActive(serverLoader, slot, false);
            unbindSlot(serverLoader, slot, callback);
            throw error;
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
