package net.kaleidoscope.lib.block.compat;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Single-class bridge injected into CraftEngine's ClassLoader (0 inner classes).
 */
public final class NativeShapeUnloadBridge {
    private static final Map<UUID, Runnable> CALLBACKS = new ConcurrentHashMap<>();
    private static AutoCloseable control;

    private NativeShapeUnloadBridge() { }

    public static synchronized void register(UUID id, Runnable restore, Supplier<AutoCloseable> install) {
        Objects.requireNonNull(id);
        Objects.requireNonNull(restore);
        Objects.requireNonNull(install);
        if (CALLBACKS.containsKey(id)) {
            throw new IllegalStateException("Duplicate shape cleanup registration");
        }
        if (control == null) {
            control = Objects.requireNonNull(install.get());
        }
        CALLBACKS.put(id, restore);
    }

    public static synchronized void unregister(UUID id) {
        Runnable removed = CALLBACKS.remove(id);
        if (removed == null) {
            return;
        }
        if (CALLBACKS.isEmpty() && control != null) {
            try {
                control.close();
                control = null;
            } catch (Exception error) {
                CALLBACKS.put(id, removed);
                throw new IllegalStateException("Cannot reset shape unload hook", error);
            }
        }
    }

    public static void beforeUnload() {
        RuntimeException failure = null;
        for (Runnable restore : List.copyOf(CALLBACKS.values())) {
            try {
                restore.run();
            } catch (RuntimeException error) {
                if (failure == null) {
                    failure = new IllegalStateException("Cannot restore addon block shapes before CE unload");
                }
                failure.addSuppressed(error);
            }
        }
        if (failure != null) {
            throw failure;
        }
    }
}
