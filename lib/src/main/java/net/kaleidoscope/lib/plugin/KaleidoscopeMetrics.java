package net.kaleidoscope.lib.plugin;

import org.bstats.bukkit.Metrics;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Shared bStats Bukkit metrics bootstrapper.
 * Shadow-relocated alongside {@code KaleidoscopeCookeryPlugin} so companion addons never duplicate bStats shading.
 */
public final class KaleidoscopeMetrics {
    private KaleidoscopeMetrics() { }

    /**
     * Starts bStats metrics for {@code plugin} if {@code pluginId > 0}.
     * Returns an {@link AutoCloseable} shutdown hook, or {@code null} when disabled or unavailable.
     */
    public static AutoCloseable start(JavaPlugin plugin, int pluginId) {
        if (plugin == null || pluginId <= 0) {
            return null;
        }
        try {
            Metrics metrics = new Metrics(plugin, pluginId);
            return metrics::shutdown;
        } catch (LinkageError | RuntimeException unavailable) {
            plugin.getLogger().fine("bStats metrics unavailable for " + plugin.getName() + ": " + unavailable.getMessage());
            return null;
        }
    }
}
