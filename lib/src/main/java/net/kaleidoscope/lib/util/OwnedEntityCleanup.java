package net.kaleidoscope.lib.util;

import java.io.IOException;
import java.lang.reflect.Method;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.Plugin;

/**
 * Rolls back transient entities safely across Folia regions and plugin disable boundaries.
 */
public final class OwnedEntityCleanup {
    private static EntityRollbackRecovery recovery;
    private static volatile Method isTerminalMethod;
    private static volatile Method queueMethod;

    private OwnedEntityCleanup() { }

    public static synchronized void install(Plugin plugin) {
        try {
            EntityRollbackRecovery next = new EntityRollbackRecovery(
                    new EntityRollbackLedger(plugin.getDataFolder().toPath().resolve("rollback-entities-v1.txt")),
                    plugin.getLogger()
            );
            if (recovery != null) {
                HandlerList.unregisterAll(recovery);
            }
            Bukkit.getPluginManager().registerEvents(next, plugin);
            recovery = next;
            next.recoverLoaded(plugin);
        } catch (IOException error) {
            throw new IllegalStateException("Cannot read entity rollback records; original file retained", error);
        }
    }

    private static synchronized void remember(UUID id, Logger logger) {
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
            ensureCompat();
            return (boolean) queueMethod.invoke(null, entity, logger);
        } catch (ReflectiveOperationException error) {
            logger.log(Level.SEVERE, "Cannot enqueue an uncommitted entity rollback", error);
            return false;
        }
    }

    private static boolean isTerminal(Entity entity, Logger logger) {
        try {
            ensureCompat();
            return (boolean) isTerminalMethod.invoke(null, entity, logger);
        } catch (ReflectiveOperationException error) {
            return !entity.isValid();
        }
    }

    private static void ensureCompat() throws ReflectiveOperationException {
        if (isTerminalMethod == null) {
            Class<?> compat = Class.forName("net.kaleidoscope.lib.util.compat.OwnedEntityCleanupCompat");
            isTerminalMethod = compat.getMethod("isTerminal", Entity.class, Logger.class);
            queueMethod = compat.getMethod("queue", Entity.class, Logger.class);
        }
    }
}
