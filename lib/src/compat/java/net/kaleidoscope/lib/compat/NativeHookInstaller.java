package net.kaleidoscope.lib.compat;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.instrument.Instrumentation;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import net.kaleidoscope.lib.hook.ActiveHook;
import net.kaleidoscope.lib.hook.BridgeBytecode;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.momirealms.craftengine.core.util.ReflectionUtils;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.scaffold.TypeValidation;
import net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatcher;
import net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import org.bukkit.Bukkit;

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
     * Transform-time parameter annotation for binding a target {@link Class} constant into
     * ByteBuddy {@link Advice} methods via {@link #adviceForSlot(Class, int, Class)}.
     */
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.PARAMETER)
    public @interface TargetClass { }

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
    public static final class SlottedHook implements ActiveHook {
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

        @Override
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

    /**
     * Handle for a {@link NativeHookRegistry}-backed multi-slot retransformation hook sharing one
     * synchronized active toggle and atomic rollback/cleanup across 2 or more slots.
     */
    public static final class MultiSlottedHook implements ActiveHook {
        private final ClassLoader serverLoader;
        private final int[] slots;
        private final Object[] callbacks;
        private final InstalledHook hook;
        private boolean active;
        private boolean closed;

        private MultiSlottedHook(ClassLoader serverLoader, int[] slots, Object[] callbacks,
                                 boolean initiallyActive, InstalledHook hook) {
            this.serverLoader = serverLoader;
            this.slots = slots;
            this.callbacks = callbacks;
            this.active = initiallyActive;
            this.hook = hook;
        }

        public int slot(int index) {
            return this.slots[index];
        }

        public int slotCount() {
            return this.slots.length;
        }

        @Override
        public synchronized void setActive(boolean active) {
            if (this.closed || this.active == active) {
                return;
            }
            this.active = active;
            for (int slot : this.slots) {
                setSlotActive(this.serverLoader, slot, active);
            }
        }

        @Override
        public synchronized void close() {
            if (this.closed) {
                return;
            }
            this.closed = true;
            this.active = false;
            for (int slot : this.slots) {
                setSlotActive(this.serverLoader, slot, false);
            }
            try {
                this.hook.close();
            } finally {
                for (int i = 0; i < this.slots.length; i++) {
                    unbindSlot(this.serverLoader, this.slots[i], this.callbacks[i]);
                }
            }
        }
    }

    private static volatile Instrumentation cachedInstrumentation;

    private NativeHookInstaller() { }

    public static Instrumentation instrumentation() {
        Instrumentation existing = cachedInstrumentation;
        if (existing != null && existing.isRetransformClassesSupported()) {
            return existing;
        }
        Instrumentation resolved = selectInstrumentation(
                NativeHookInstaller::tryCraftEngineInstrumentation,
                ByteBuddyAgent::getInstrumentation,
                ByteBuddyAgent::install);
        cachedInstrumentation = resolved;
        return resolved;
    }

    static Instrumentation selectInstrumentation(Supplier<Instrumentation> craftEngineSupplier,
                                                 Supplier<Instrumentation> existingAgentSupplier,
                                                 Supplier<Instrumentation> installAgentSupplier) {
        Instrumentation fromCraftEngine = craftEngineSupplier.get();
        if (fromCraftEngine != null && fromCraftEngine.isRetransformClassesSupported()) {
            return fromCraftEngine;
        }
        try {
            Instrumentation existing = existingAgentSupplier.get();
            if (existing != null && existing.isRetransformClassesSupported()) {
                return existing;
            }
        } catch (IllegalStateException unavailable) {
            // Fall through to ByteBuddyAgent.install().
        }
        try {
            Instrumentation installed = installAgentSupplier.get();
            if (installed != null && installed.isRetransformClassesSupported()) {
                return installed;
            }
            throw new IllegalStateException(
                    "Acquired JVM Instrumentation does not support class retransformation (inst="
                            + describeInstrumentation(installed) + ")");
        } catch (IllegalStateException unsupported) {
            if (unsupported.getMessage() != null
                    && unsupported.getMessage().startsWith("Acquired JVM Instrumentation does not support")) {
                throw unsupported;
            }
            throw new IllegalStateException(
                    "Unable to acquire JVM Instrumentation (ensure CraftEngine RuntimePatcher JNI is active "
                            + "or pass -XX:+EnableDynamicAgentLoading on JDK 21+)",
                    unsupported);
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
            if (current instanceof Instrumentation inst && inst.isRetransformClassesSupported()) {
                return inst;
            }
            Method method = patcher.getDeclaredMethod("instrumentation");
            method.setAccessible(true);
            Object resolved = method.invoke(null);
            if (resolved instanceof Instrumentation inst && inst.isRetransformClassesSupported()) {
                return inst;
            }
        } catch (ReflectiveOperationException | LinkageError | SecurityException unavailable) {
            // Fall back to existing ByteBuddyAgent or direct ByteBuddyAgent.install().
        }
        return null;
    }

    private static AgentBuilder.RedefinitionStrategy.Listener redefinitionErrorListener(AtomicReference<Throwable> failure) {
        return new AgentBuilder.RedefinitionStrategy.Listener.Adapter() {
            @Override
            public Iterable<? extends List<Class<?>>> onError(int index,
                                                              List<Class<?>> batch,
                                                              Throwable throwable,
                                                              List<Class<?>> types) {
                failure.compareAndSet(null, throwable);
                return super.onError(index, batch, throwable, types);
            }
        };
    }

    private static List<Class<?>> findLoadedMissingTypes(Instrumentation instrumentation,
                                                         Set<String> expectedTypes,
                                                         Set<String> applied) {
        Set<String> missingNames = new LinkedHashSet<>();
        for (String expected : expectedTypes) {
            if (!applied.contains(expected)) {
                missingNames.add(expected);
            }
        }
        if (missingNames.isEmpty()) {
            return List.of();
        }
        Set<Class<?>> found = new LinkedHashSet<>();
        Set<String> foundNames = new LinkedHashSet<>();
        Class<?>[] loadedClasses = instrumentation.getAllLoadedClasses();
        if (loadedClasses != null) {
            for (Class<?> candidate : loadedClasses) {
                if (candidate != null
                        && missingNames.contains(candidate.getName())
                        && instrumentation.isModifiableClass(candidate)) {
                    found.add(candidate);
                    foundNames.add(candidate.getName());
                }
            }
        }
        if (foundNames.size() < missingNames.size()) {
            List<ClassLoader> fallbackLoaders = collectFallbackLoaders();
            for (String missingName : missingNames) {
                if (foundNames.contains(missingName)) {
                    continue;
                }
                for (ClassLoader loader : fallbackLoaders) {
                    try {
                        Class<?> loaded = Class.forName(missingName, false, loader);
                        if (instrumentation.isModifiableClass(loaded)) {
                            found.add(loaded);
                            foundNames.add(missingName);
                            break;
                        }
                    } catch (ClassNotFoundException | LinkageError | SecurityException ignored) {
                        // Try next ClassLoader.
                    }
                }
            }
        }
        return new ArrayList<>(found);
    }

    private static List<ClassLoader> collectFallbackLoaders() {
        Set<ClassLoader> loaders = new LinkedHashSet<>();
        addLoader(loaders, NativeHookInstaller.class.getClassLoader());
        try {
            addLoader(loaders, Bukkit.class.getClassLoader());
        } catch (LinkageError ignored) {
            // Bukkit unavailable in isolated offline test environment.
        }
        addLoader(loaders, Thread.currentThread().getContextClassLoader());
        addLoader(loaders, ClassLoader.getSystemClassLoader());
        return new ArrayList<>(loaders);
    }

    private static void addLoader(Set<ClassLoader> loaders, ClassLoader loader) {
        if (loader != null) {
            loaders.add(loader);
        }
    }

    private static void safeReset(ResettableClassFileTransformer installed,
                                  Instrumentation instrumentation,
                                  AtomicReference<Throwable> failure) {
        try {
            if (!installed.reset(instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
                throw new IllegalStateException("Native hook rollback rejected: " + installed);
            }
        } catch (Throwable resetError) {
            Throwable primary = failure.get();
            if (primary != null && primary != resetError) {
                primary.addSuppressed(resetError);
            } else if (primary == null) {
                failure.compareAndSet(null, resetError);
            }
        }
    }

    private static String runtimeDescription() {
        try {
            if (Bukkit.getServer() != null) return Bukkit.getVersion();
        } catch (LinkageError ignored) {
            // Standalone compatibility checks may not have Bukkit on the classpath.
        }
        return "Java " + Runtime.version();
    }

    private static String describeInstrumentation(Instrumentation instrumentation) {
        return instrumentation == null ? "null" : instrumentation.getClass().getName();
    }

    public static Advice adviceForSlot(Class<?> adviceClass, int slot) {
        return Advice.withCustomMapping().bind(HookSlot.class, slot).to(adviceClass);
    }

    public static Advice adviceForSlot(Class<?> adviceClass, int slot, Class<?> targetClass) {
        return Advice.withCustomMapping()
                .bind(HookSlot.class, slot)
                .bind(TargetClass.class, Objects.requireNonNull(targetClass, "targetClass"))
                .to(adviceClass);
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
        return retransform(instrumentation(), description, typeMatcher, expectedCount, disableTypeValidation, customizer, transformer);
    }

    static InstalledHook retransform(Instrumentation instrumentation,
                                     String description,
                                     ElementMatcher<? super TypeDescription> typeMatcher,
                                     int expectedCount,
                                     boolean disableTypeValidation,
                                     UnaryOperator<AgentBuilder> customizer,
                                     AgentBuilder.Transformer transformer) {
        Objects.requireNonNull(instrumentation, "instrumentation");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(typeMatcher, "typeMatcher");
        Objects.requireNonNull(transformer, "transformer");
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicInteger changed = new AtomicInteger();
        Set<String> ignored = ConcurrentHashMap.newKeySet();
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
                .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(redefinitionErrorListener(failure))
                .with(new AgentBuilder.Listener.Adapter() {
                    @Override
                    public void onError(String typeName, ClassLoader loader, JavaModule module, boolean loaded, Throwable error) {
                        failure.compareAndSet(null, new IllegalStateException("Cannot transform " + typeName, error));
                    }

                    @Override
                    public void onTransformation(TypeDescription type, ClassLoader loader, JavaModule module, boolean loaded, DynamicType dynamic) {
                        changed.incrementAndGet();
                    }

                    @Override
                    public void onIgnored(TypeDescription type, ClassLoader loader, JavaModule module, boolean loaded) {
                        if (typeMatcher.matches(type)) {
                            ignored.add(type.getName());
                        }
                    }
                })
                .type(typeMatcher)
                .transform(transformer)
                .installOn(instrumentation);
        if (failure.get() != null || changed.get() != expectedCount) {
            safeReset(installed, instrumentation, failure);
            throw new IllegalStateException(
                    description + " hook incomplete (transformed=" + changed.get()
                            + ", expected=" + expectedCount
                            + ", ignored=" + ignored
                            + ", runtime=" + runtimeDescription()
                            + ", inst=" + describeInstrumentation(instrumentation)
                            + ", retransformSupported=" + instrumentation.isRetransformClassesSupported() + ")",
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
        Set<String> ignored = ConcurrentHashMap.newKeySet();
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
                .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(redefinitionErrorListener(failure))
                .with(new AgentBuilder.Listener.Adapter() {
                    @Override
                    public void onError(String typeName, ClassLoader loader, JavaModule module, boolean loaded, Throwable error) {
                        failure.compareAndSet(null, new IllegalStateException("Cannot transform " + typeName, error));
                    }

                    @Override
                    public void onTransformation(TypeDescription type, ClassLoader loader, JavaModule module, boolean loaded, DynamicType dynamic) {
                        applied.add(type.getName());
                    }

                    @Override
                    public void onIgnored(TypeDescription type, ClassLoader loader, JavaModule module, boolean loaded) {
                        if (expectedTypes.contains(type.getName())) {
                            ignored.add(type.getName());
                        }
                    }
                })
                .type(ElementMatchers.namedOneOf(expectedTypes.toArray(String[]::new)))
                .transform(transformer)
                .installOn(instrumentation);
        if (failure.get() == null && !applied.containsAll(expectedTypes)) {
            List<Class<?>> missing = findLoadedMissingTypes(instrumentation, expectedTypes, applied);
            if (!missing.isEmpty()) {
                try {
                    instrumentation.retransformClasses(missing.toArray(Class<?>[]::new));
                } catch (Throwable error) {
                    failure.compareAndSet(null, error);
                }
            }
        }
        if (failure.get() != null || !applied.containsAll(expectedTypes)) {
            safeReset(installed, instrumentation, failure);
            throw new IllegalStateException(
                    description + " hook incomplete (transformed=" + applied
                            + ", expected=" + expectedTypes
                            + ", ignored=" + ignored
                            + ", runtime=" + runtimeDescription()
                            + ", inst=" + describeInstrumentation(instrumentation)
                            + ", retransformSupported=" + instrumentation.isRetransformClassesSupported() + ")",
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

    public static MultiSlottedHook installMultiSlotted(ClassLoader serverLoader,
                                                       String description,
                                                       String[] keys,
                                                       Object[] callbacks,
                                                       ElementMatcher<? super TypeDescription> typeMatcher,
                                                       int expectedCount,
                                                       boolean disableTypeValidation,
                                                       boolean initiallyActive,
                                                       Function<int[], AgentBuilder.Transformer> transformerFactory) {
        Objects.requireNonNull(serverLoader, "serverLoader");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(keys, "keys");
        Objects.requireNonNull(callbacks, "callbacks");
        Objects.requireNonNull(transformerFactory, "transformerFactory");
        if (keys.length == 0 || keys.length != callbacks.length) {
            throw new IllegalArgumentException("Hook keys and callbacks must be non-empty and equal length");
        }
        int[] slots = new int[keys.length];
        Object[] copiedCallbacks = callbacks.clone();
        int bound = 0;
        try {
            for (int i = 0; i < keys.length; i++) {
                Objects.requireNonNull(keys[i], "hook key");
                Objects.requireNonNull(copiedCallbacks[i], "hook callback");
                slots[i] = allocateSlot(serverLoader, keys[i]);
                bindSlot(serverLoader, slots[i], copiedCallbacks[i]);
                setSlotActive(serverLoader, slots[i], initiallyActive);
                bound = i + 1;
            }
            InstalledHook installed = retransform(
                    description, typeMatcher, expectedCount, disableTypeValidation, transformerFactory.apply(slots.clone()));
            return new MultiSlottedHook(serverLoader, slots, copiedCallbacks, initiallyActive, installed);
        } catch (Throwable error) {
            for (int i = 0; i < bound; i++) {
                setSlotActive(serverLoader, slots[i], false);
                unbindSlot(serverLoader, slots[i], copiedCallbacks[i]);
            }
            throw error;
        }
    }

    public static MultiSlottedHook installMultiSlotted(ClassLoader serverLoader,
                                                       String description,
                                                       String[] keys,
                                                       Object[] callbacks,
                                                       Set<String> expectedTypes,
                                                       boolean disableTypeValidation,
                                                       boolean initiallyActive,
                                                       Function<int[], AgentBuilder.Transformer> transformerFactory) {
        Objects.requireNonNull(serverLoader, "serverLoader");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(keys, "keys");
        Objects.requireNonNull(callbacks, "callbacks");
        Objects.requireNonNull(expectedTypes, "expectedTypes");
        Objects.requireNonNull(transformerFactory, "transformerFactory");
        if (keys.length == 0 || keys.length != callbacks.length) {
            throw new IllegalArgumentException("Hook keys and callbacks must be non-empty and equal length");
        }
        int[] slots = new int[keys.length];
        Object[] copiedCallbacks = callbacks.clone();
        int bound = 0;
        try {
            for (int i = 0; i < keys.length; i++) {
                Objects.requireNonNull(keys[i], "hook key");
                Objects.requireNonNull(copiedCallbacks[i], "hook callback");
                slots[i] = allocateSlot(serverLoader, keys[i]);
                bindSlot(serverLoader, slots[i], copiedCallbacks[i]);
                setSlotActive(serverLoader, slots[i], initiallyActive);
                bound = i + 1;
            }
            InstalledHook installed = retransform(
                    description, expectedTypes, disableTypeValidation, transformerFactory.apply(slots.clone()));
            return new MultiSlottedHook(serverLoader, slots, copiedCallbacks, initiallyActive, installed);
        } catch (Throwable error) {
            for (int i = 0; i < bound; i++) {
                setSlotActive(serverLoader, slots[i], false);
                unbindSlot(serverLoader, slots[i], copiedCallbacks[i]);
            }
            throw error;
        }
    }

    // CE 26.12 disables Byte Buddy reflection injection on newer JDKs. Use the same lookup
    // as CE's AgentBridge, without changing process-wide Byte Buddy or module settings.
    private static final class BridgeLoader {
        static final MethodHandle DEFINE;
        static {
            try {
                DEFINE = ReflectionUtils.LOOKUP.findVirtual(ClassLoader.class, "defineClass",
                        MethodType.methodType(Class.class, String.class, byte[].class, int.class, int.class));
            } catch (ReflectiveOperationException error) {
                throw new ExceptionInInitializerError(error);
            }
        }
    }

    public static Class<?> injectClass(ClassLoader serverLoader, Class<?> sourceClass, Class<?>... companions) {
        synchronized (serverLoader) {
            for (Class<?> companion : companions) loadBridge(serverLoader, companion);
            return loadBridge(serverLoader, sourceClass);
        }
    }

    private static Class<?> loadBridge(ClassLoader loader, Class<?> source) {
        String name = source.getName();
        try {
            return Class.forName(name, false, loader);
        } catch (ClassNotFoundException absent) {
            try (var locator = BridgeBytecode.locator(source.getClassLoader())) {
                byte[] bytes = locator.locate(name).resolve();
                return (Class<?>) BridgeLoader.DEFINE.invokeExact(loader, name, bytes, 0, bytes.length);
            } catch (RuntimeException | Error error) {
                throw error;
            } catch (Throwable error) {
                throw new IllegalStateException("Cannot load bridge " + name, error);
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
