package net.kaleidoscope.lib.scheduler;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.Plugin;

/**
 * Unified Folia-safe and shutdown-safe scheduling utilities replacing duplicated
 * SafeScheduler, SafeScheduling, and FoliaUtil helpers across all modules.
 */
public final class SafeScheduler {
    private SafeScheduler() { }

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
        if (entity == null) {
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
}
