package net.kaleidoscope.lib.util;

import java.io.IOException;
import java.lang.reflect.Method;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.plugin.Plugin;

/**
 * Rolls back transient entities safely across Folia regions and plugin disable boundaries.
 */
public final class OwnedEntityCleanup {
    // The library is shared, but each registering plugin has a separate on-disk ledger.
    private static final Map<Plugin, EntityRollbackRecovery> RECOVERIES = new IdentityHashMap<>();
    private record Compat(Method terminal, Method queue) { }
    private static volatile Compat compat;

    private OwnedEntityCleanup() { }

    public static synchronized void install(Plugin plugin) {
        if (RECOVERIES.containsKey(plugin)) return;
        try {
            EntityRollbackRecovery next = new EntityRollbackRecovery(
                    new EntityRollbackLedger(plugin.getDataFolder().toPath().resolve("rollback-entities-v1.txt")),
                    plugin.getLogger()
            );
            Listener lifecycle = new Listener() {
                @EventHandler(priority = EventPriority.MONITOR)
                public void disabled(PluginDisableEvent event) {
                    if (event.getPlugin() == plugin) uninstall(plugin, next, this);
                }
            };
            RECOVERIES.put(plugin, next);
            try {
                Bukkit.getPluginManager().registerEvents(next, plugin);
                Bukkit.getPluginManager().registerEvents(lifecycle, plugin);
                next.recoverLoaded(plugin);
            } catch (RuntimeException | LinkageError error) {
                uninstall(plugin, next, lifecycle);
                throw error;
            }
        } catch (IOException error) {
            throw new IllegalStateException("Cannot read entity rollback records; original file retained", error);
        }
    }

    private static synchronized void uninstall(Plugin plugin, EntityRollbackRecovery recovery, Listener lifecycle) {
        RECOVERIES.remove(plugin, recovery);
        HandlerList.unregisterAll(recovery);
        HandlerList.unregisterAll(lifecycle);
    }

    private static synchronized EntityRollbackRecovery recoveryFor(Logger logger) {
        EntityRollbackRecovery fallback = null;
        for (var entry : RECOVERIES.entrySet()) {
            if (entry.getKey().getLogger() == logger) return entry.getValue();
            // Some callers only have a standalone logger. Still persist the rollback.
            if (fallback == null && entry.getKey().isEnabled()) fallback = entry.getValue();
        }
        return fallback;
    }

    private static void remember(UUID id, Logger logger) {
        EntityRollbackRecovery recovery = recoveryFor(logger);
        if (recovery == null) {
            logger.severe("Entity rollback recovery is not installed: " + id);
            return;
        }
        try {
            recovery.remember(id);
        } catch (IOException error) {
            logger.log(Level.SEVERE, "Cannot persist entity rollback UUID " + id + "; only in-memory recovery active", error);
        }
    }

    public static boolean discard(Entity entity, Logger logger) {
        try {
            if (Bukkit.isOwnedByCurrentRegion(entity)) {
                entity.remove();
                boolean removed = isTerminal(entity, logger);
                if (!removed) {
                    remember(entity.getUniqueId(), logger);
                }
                return removed;
            }
            remember(entity.getUniqueId(), logger);
            return queue(entity, logger);
        } catch (RuntimeException error) {
            remember(entity.getUniqueId(), logger);
            logger.log(Level.SEVERE, "Cannot roll back an uncommitted entity", error);
            return false;
        }
    }

    static boolean queue(Entity entity, Logger logger) {
        try {
            return (boolean) compat().queue().invoke(null, entity, logger);
        } catch (ReflectiveOperationException | LinkageError error) {
            logger.log(Level.SEVERE, "Cannot enqueue an uncommitted entity rollback", error);
            return false;
        }
    }

    private static boolean isTerminal(Entity entity, Logger logger) {
        try {
            return (boolean) compat().terminal().invoke(null, entity, logger);
        } catch (ReflectiveOperationException | LinkageError error) {
            return !entity.isValid();
        }
    }

    private static Compat compat() throws ReflectiveOperationException {
        Compat methods = compat;
        if (methods == null) {
            Class<?> type = Class.forName("net.kaleidoscope.lib.util.compat.OwnedEntityCleanupCompat");
            methods = new Compat(type.getMethod("isTerminal", Entity.class, Logger.class),
                    type.getMethod("queue", Entity.class, Logger.class));
            compat = methods; // Publish both handles together, including during concurrent first use.
        }
        return methods;
    }
}
