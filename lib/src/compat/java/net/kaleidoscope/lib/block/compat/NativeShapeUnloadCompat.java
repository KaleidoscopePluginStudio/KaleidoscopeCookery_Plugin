package net.kaleidoscope.lib.block.compat;

import java.lang.instrument.Instrumentation;
import java.lang.reflect.Method;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.momirealms.craftengine.bukkit.block.BukkitBlockManager;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.scaffold.TypeValidation;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/**
 * ByteBuddy hook on CraftEngine BukkitBlockManager.unload() restoring custom BlockShape delegates.
 */
public final class NativeShapeUnloadCompat implements AutoCloseable {
    private final UUID id = UUID.randomUUID();
    private final Method unregister;
    private final Runnable restore;
    private boolean closed;

    public NativeShapeUnloadCompat(Runnable... restores) {
        List<Runnable> callbacks = List.of(restores);
        this.restore = () -> {
            RuntimeException failure = null;
            for (Runnable callback : callbacks) {
                try {
                    callback.run();
                } catch (RuntimeException error) {
                    if (failure == null) {
                        failure = new IllegalStateException("Cannot restore addon shape delegates");
                    }
                    failure.addSuppressed(error);
                }
            }
            if (failure != null) {
                throw failure;
            }
        };
        try {
            if (BukkitBlockManager.class.getDeclaredMethod("unload").getReturnType() != void.class) {
                throw new IllegalStateException("CE block unload signature changed");
            }
            ClassLoader loader = BukkitBlockManager.class.getClassLoader();
            Class<?> bridge = NativeHookInstaller.injectClass(loader, NativeShapeUnloadBridge.class);
            this.unregister = bridge.getMethod("unregister", UUID.class);
            Supplier<AutoCloseable> controlFactory = Control::new;
            bridge.getMethod("register", UUID.class, Runnable.class, Supplier.class)
                    .invoke(null, this.id, this.restore, controlFactory);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot register CE shape cleanup", error);
        }
    }

    @Override
    public synchronized void close() {
        if (this.closed) {
            return;
        }
        this.restore.run();
        try {
            this.unregister.invoke(null, this.id);
            this.closed = true;
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot unregister CE shape cleanup", error);
        }
    }

    private static final class Control implements AutoCloseable {
        private final Instrumentation instrumentation;
        private final ResettableClassFileTransformer transformer;

        Control() {
            this.instrumentation = NativeHookInstaller.instrumentation();
            AtomicReference<Throwable> failure = new AtomicReference<>();
            AtomicInteger changed = new AtomicInteger();
            this.transformer = new AgentBuilder.Default(new ByteBuddy().with(TypeValidation.DISABLED))
                    .disableClassFormatChanges()
                    .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                    .with(new AgentBuilder.Listener.Adapter() {
                        @Override
                        public void onError(String name, ClassLoader loader, JavaModule module, boolean loaded, Throwable error) {
                            failure.compareAndSet(null, error);
                        }

                        @Override
                        public void onTransformation(TypeDescription type, ClassLoader loader, JavaModule module,
                                                     boolean loaded, DynamicType dynamic) {
                            changed.incrementAndGet();
                        }
                    })
                    .type(named(BukkitBlockManager.class.getName()))
                    .transform((builder, type, loader, module, domain) ->
                            builder.visit(Advice.to(BeforeUnload.class).on(named("unload").and(takesArguments(0)))))
                    .installOn(this.instrumentation);
            if (failure.get() != null || changed.get() != 1) {
                this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
                throw new IllegalStateException("CE shape unload hook incomplete", failure.get());
            }
        }

        @Override
        public void close() {
            if (!this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
                throw new IllegalStateException("CE shape unload reset rejected");
            }
        }
    }

    public static final class BeforeUnload {
        @Advice.OnMethodEnter
        public static void enter() {
            NativeShapeUnloadBridge.beforeUnload();
        }
    }
}
