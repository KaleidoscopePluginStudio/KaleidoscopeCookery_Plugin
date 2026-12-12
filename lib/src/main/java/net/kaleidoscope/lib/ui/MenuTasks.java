package net.kaleidoscope.lib.ui;

import net.kaleidoscope.lib.scheduler.SafeScheduler;
import net.kaleidoscope.lib.plugin.AddonPlugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/**
 * Folia-safe UI task dispatch ensuring container opens happen on the player's owning region thread.
 */
public final class MenuTasks {
    private static final long REOPEN_DELAY = 1L;

    private MenuTasks() { }

    public static Plugin resolveHostPlugin() {
        // The shared library is loaded by Kitchen or by the standalone addon that bundled it.
        Plugin host = JavaPlugin.getProvidingPlugin(MenuTasks.class);
        return host.isEnabled() ? host : null;
    }

    private static Runnable guarded(Plugin plugin, Player player, Runnable task) {
        long generation = plugin instanceof AddonPlugin addon ? addon.activation() : 0L;
        return () -> {
            if (plugin.isEnabled() && player.isOnline()
                    && (!(plugin instanceof AddonPlugin addon) || generation == addon.activation())) task.run();
        };
    }

    public static void runFor(Player player, Runnable task) {
        runFor(resolveHostPlugin(), player, task);
    }

    public static void runFor(Plugin plugin, Player player, Runnable task) {
        if (plugin == null || !plugin.isEnabled() || player == null || task == null) {
            return;
        }
        if (Bukkit.isOwnedByCurrentRegion(player)) {
            if (player.isOnline()) task.run();
            return;
        }
        SafeScheduler.runEntity(plugin, player, guarded(plugin, player, task));
    }

    public static void reopenFor(Player player, Runnable task) {
        reopenFor(resolveHostPlugin(), player, task);
    }

    public static void reopenFor(Plugin plugin, Player player, Runnable task) {
        if (plugin == null || !plugin.isEnabled() || player == null || task == null) {
            return;
        }
        SafeScheduler.runEntityDelayed(plugin, player, guarded(plugin, player, task), REOPEN_DELAY);
    }
}
