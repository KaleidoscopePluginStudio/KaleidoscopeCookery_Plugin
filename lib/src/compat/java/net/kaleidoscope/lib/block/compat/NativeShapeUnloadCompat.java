package net.kaleidoscope.lib.block.compat;

import java.lang.reflect.Method;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.momirealms.craftengine.bukkit.block.BukkitBlockManager;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;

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
            Supplier<AutoCloseable> controlFactory = () -> NativeHookInstaller.retransform(
                    "CE shape unload",
                    named(BukkitBlockManager.class.getName()),
                    1,
                    true,
                    (builder, type, cl, module, domain) ->
                            builder.visit(Advice.to(BeforeUnload.class).on(named("unload").and(takesArguments(0)))));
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

    public static final class BeforeUnload {
        @Advice.OnMethodEnter
        public static void enter() {
            NativeShapeUnloadBridge.beforeUnload();
        }
    }
}
