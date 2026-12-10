package net.kaleidoscope.lib.block;

import java.lang.reflect.Constructor;

/**
 * Restores custom CraftEngine BlockShape delegates right before CraftEngine unloads blocks.
 */
public final class NativeShapeUnload implements AutoCloseable {
    private final AutoCloseable delegate;

    public NativeShapeUnload(Runnable... restores) {
        try {
            Class<?> compat = Class.forName("net.kaleidoscope.lib.block.compat.NativeShapeUnloadCompat");
            Constructor<?> ctor = compat.getConstructor(Runnable[].class);
            this.delegate = (AutoCloseable) ctor.newInstance((Object) restores);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot initialize NativeShapeUnloadCompat", error);
        }
    }

    @Override
    public void close() {
        try {
            this.delegate.close();
        } catch (Exception error) {
            throw new IllegalStateException("Cannot close NativeShapeUnload", error);
        }
    }
}
