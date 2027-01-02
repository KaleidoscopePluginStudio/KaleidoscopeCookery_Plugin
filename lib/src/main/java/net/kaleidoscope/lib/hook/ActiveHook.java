package net.kaleidoscope.lib.hook;

/**
 * Toggleable native hook handle with safe idempotent shutdown.
 */
public interface ActiveHook extends AutoCloseable {
    void setActive(boolean active);

    @Override
    void close();
}
