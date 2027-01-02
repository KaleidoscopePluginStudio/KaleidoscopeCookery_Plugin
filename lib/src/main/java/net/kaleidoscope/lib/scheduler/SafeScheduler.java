package net.kaleidoscope.lib.scheduler;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Unified Folia-safe and shutdown-safe scheduling utilities replacing duplicated
 * SafeScheduler, SafeScheduling, and FoliaUtil helpers across all modules.
 */
public final class SafeScheduler {
    private static final boolean FOLIA = detectFolia();

    private SafeScheduler() { }

    private static boolean detectFolia() {
        try {
            Class.forName("io.papermc.paper.threadedregions.RegionizedServer");
            return true;
        } catch (ClassNotFoundException | LinkageError absent) {
            return false;
        }
    }

    public static boolean isFolia() {
        return FOLIA;
    }

    public static boolean runEntity(Plugin plugin, Entity entity, Runnable task) {
        return runEntity(plugin, entity, task, null);
    }

    public static boolean runEntity(Plugin plugin, Entity entity, Runnable task, Runnable retired) {
        if (plugin == null || !plugin.isEnabled() || entity == null) {
            return false;
        }
        try {
            return entity.getScheduler().run(plugin, ignored -> task.run(), retired) != null;
        } catch (IllegalPluginAccessException shuttingDown) {
            return false;
        }
    }

    public static ScheduledTask runEntityDelayed(Plugin plugin, Entity entity, Runnable task, long delayTicks) {
        return runEntityDelayed(plugin, entity, task, null, delayTicks);
    }

    public static ScheduledTask runEntityDelayed(Plugin plugin, Entity entity, Runnable task, Runnable retired, long delayTicks) {
        if (plugin == null || !plugin.isEnabled() || entity == null) {
            return null;
        }
        try {
            return entity.getScheduler().runDelayed(plugin, ignored -> task.run(), retired, Math.max(1L, delayTicks));
        } catch (IllegalPluginAccessException shuttingDown) {
            return null;
        }
    }

    public static ScheduledTask runEntityAtFixedRate(Plugin plugin, Entity entity, Consumer<ScheduledTask> task, Runnable retired, long initialDelay, long period) {
        if (plugin == null || !plugin.isEnabled() || entity == null) {
            return null;
        }
        try {
            return entity.getScheduler().runAtFixedRate(plugin, task, retired, Math.max(1L, initialDelay), Math.max(1L, period));
        } catch (IllegalPluginAccessException shuttingDown) {
            return null;
        }
    }

    public static void runEntityOrNow(Plugin plugin, Entity entity, Runnable task) {
        if (plugin == null || !plugin.isEnabled() || entity == null) {
            return;
        }
        if (Bukkit.isOwnedByCurrentRegion(entity)) {
            task.run();
            return;
        }
        runEntity(plugin, entity, task);
    }

    public static boolean runRegion(Plugin plugin, Location location, Runnable task) {
        if (plugin == null || !plugin.isEnabled() || location == null || location.getWorld() == null) {
            return false;
        }
        try {
            Bukkit.getRegionScheduler().execute(plugin, location, task);
            return true;
        } catch (IllegalPluginAccessException shuttingDown) {
            return false;
        }
    }

    public static boolean runRegion(Plugin plugin, World world, int chunkX, int chunkZ, Runnable task) {
        if (plugin == null || !plugin.isEnabled() || world == null) {
            return false;
        }
        try {
            Bukkit.getRegionScheduler().execute(plugin, world, chunkX, chunkZ, task);
            return true;
        } catch (IllegalPluginAccessException shuttingDown) {
            return false;
        }
    }

    public static void runRegionOrNow(Plugin plugin, Location location, Runnable task) {
        if (plugin == null || !plugin.isEnabled() || location == null || location.getWorld() == null) {
            return;
        }
        if (Bukkit.isOwnedByCurrentRegion(location)) {
            task.run();
            return;
        }
        runRegion(plugin, location, task);
    }

    public static void runRegionOrNow(Plugin plugin, World world, int chunkX, int chunkZ, Runnable task) {
        if (plugin == null || !plugin.isEnabled() || world == null) {
            return;
        }
        if (Bukkit.isOwnedByCurrentRegion(world, chunkX, chunkZ)) {
            task.run();
            return;
        }
        runRegion(plugin, world, chunkX, chunkZ, task);
    }

    public static ScheduledTask runRegionDelayed(Plugin plugin, Location location, Runnable task, long delayTicks) {
        if (plugin == null || !plugin.isEnabled() || location == null || location.getWorld() == null) {
            return null;
        }
        try {
            return Bukkit.getRegionScheduler().runDelayed(plugin, location, ignored -> task.run(), Math.max(1L, delayTicks));
        } catch (IllegalPluginAccessException shuttingDown) {
            return null;
        }
    }

    public static ScheduledTask runRegionDelayed(Plugin plugin, World world, int chunkX, int chunkZ, Runnable task, long delayTicks) {
        if (plugin == null || !plugin.isEnabled() || world == null) {
            return null;
        }
        try {
            return Bukkit.getRegionScheduler().runDelayed(plugin, world, chunkX, chunkZ, ignored -> task.run(), Math.max(1L, delayTicks));
        } catch (IllegalPluginAccessException shuttingDown) {
            return null;
        }
    }

    public static ScheduledTask runRegionAtFixedRate(Plugin plugin, World world, int chunkX, int chunkZ,
                                                     Consumer<ScheduledTask> task, long initialDelay, long period) {
        if (plugin == null || !plugin.isEnabled() || world == null) {
            return null;
        }
        try {
            return Bukkit.getRegionScheduler().runAtFixedRate(
                    plugin, world, chunkX, chunkZ, task, Math.max(1L, initialDelay), Math.max(1L, period));
        } catch (IllegalPluginAccessException shuttingDown) {
            return null;
        }
    }

    public static boolean runGlobal(Plugin plugin, Runnable task) {
        if (plugin == null || !plugin.isEnabled()) {
            return false;
        }
        try {
            Bukkit.getGlobalRegionScheduler().execute(plugin, task);
            return true;
        } catch (IllegalPluginAccessException shuttingDown) {
            return false;
        }
    }

    public static ScheduledTask runGlobalDelayed(Plugin plugin, Runnable task, long delayTicks) {
        if (plugin == null || !plugin.isEnabled()) {
            return null;
        }
        try {
            return Bukkit.getGlobalRegionScheduler().runDelayed(plugin, ignored -> task.run(), Math.max(1L, delayTicks));
        } catch (IllegalPluginAccessException shuttingDown) {
            return null;
        }
    }

    public static ScheduledTask runGlobalAtFixedRate(Plugin plugin, Consumer<ScheduledTask> task, long initialDelay, long period) {
        if (plugin == null || !plugin.isEnabled()) {
            return null;
        }
        try {
            return Bukkit.getGlobalRegionScheduler().runAtFixedRate(
                    plugin, task, Math.max(1L, initialDelay), Math.max(1L, period));
        } catch (IllegalPluginAccessException shuttingDown) {
            return null;
        }
    }

    public static void teleportThen(Plugin plugin, Entity entity, Location destination, Runnable after) {
        teleportThen(plugin, entity, destination, after, null);
    }

    public static void teleportThen(Plugin plugin, Entity entity, Location destination, Runnable after, Runnable onFailed) {
        if (plugin == null || !plugin.isEnabled() || entity == null || destination == null) {
            if (onFailed != null && plugin != null && plugin.isEnabled() && entity != null) {
                runEntityOrNow(plugin, entity, onFailed);
            }
            return;
        }
        if (!Bukkit.isOwnedByCurrentRegion(entity)) {
            Location target = destination.clone();
            if (!runEntity(plugin, entity, () -> teleportThen(plugin, entity, target, after, onFailed), onFailed)
                    && onFailed != null) {
                onFailed.run();
            }
            return;
        }
        var result = entity.teleportAsync(destination);
        if (after != null || onFailed != null) {
            result.whenComplete((success, error) -> {
                if (error == null && Boolean.TRUE.equals(success)) {
                    if (after != null) {
                        runEntityOrNow(plugin, entity, after);
                    }
                } else if (onFailed != null) {
                    if (!runEntity(plugin, entity, onFailed, onFailed)) {
                        runEntityOrNow(plugin, entity, onFailed);
                    }
                }
            });
        }
    }

    /** Prefer the overload taking the caller's plugin, so its disable also invalidates the callback. */
    @Deprecated
    public static void teleportThen(Entity entity, Location destination, Runnable after) {
        if (entity == null || destination == null) return;
        teleportThen(JavaPlugin.getProvidingPlugin(SafeScheduler.class), entity, destination, after);
    }
}
