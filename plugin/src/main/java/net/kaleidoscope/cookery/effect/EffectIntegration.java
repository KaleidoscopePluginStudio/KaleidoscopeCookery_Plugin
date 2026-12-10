package net.kaleidoscope.cookery.effect;

/** Version-specific implementation exports only Bukkit/JDK callback values to independent addons. */
public interface EffectIntegration extends AutoCloseable {
    Object callback(String name);
    void reload();
    @Override void close();
}
