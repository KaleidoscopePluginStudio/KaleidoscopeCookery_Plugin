package net.kaleidoscope.lib.util.compat;

import java.util.UUID;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;

/**
 * Compat backend for {@link net.kaleidoscope.lib.util.OwnedEntityCleanup}.
 */
public final class OwnedEntityCleanupCompat {
    private OwnedEntityCleanupCompat() { }

    public static boolean isTerminal(Entity entity, Logger logger) {
        return terminal(((CraftEntity) entity).getHandleRaw(), logger);
    }

    public static boolean queue(Entity entity, Logger logger) {
        try {
            CraftEntity craft = (CraftEntity) entity;
            net.minecraft.world.entity.Entity original = craft.getHandleRaw();
            UUID id = original.getUUID();
            Consumer<net.minecraft.world.entity.Entity> run = actor -> {
                try {
                    actor.getBukkitEntity().remove();
                    terminal(actor, logger);
                } catch (RuntimeException error) {
                    logger.log(Level.SEVERE, "Deferred entity rollback failed: " + id, error);
                }
            };
            Consumer<net.minecraft.world.entity.Entity> retired = actor -> {
                try {
                    terminal(actor, logger);
                } catch (RuntimeException error) {
                    logger.log(Level.SEVERE, "Cannot inspect retired rollback entity: " + id, error);
                }
            };
            if (craft.taskScheduler.schedule(run, retired, 1L)) {
                return true;
            }
            return terminal(craft.getHandleRaw(), logger);
        } catch (LinkageError | RuntimeException error) {
            Plugin ce = Bukkit.getPluginManager().getPlugin("CraftEngine");
            if (ce != null && ce.isEnabled()) {
                return entity.getScheduler().run(ce, task -> entity.remove(), null) != null;
            }
            logger.log(Level.SEVERE, "Cannot enqueue an uncommitted entity rollback", error);
            return false;
        }
    }

    private static boolean terminal(net.minecraft.world.entity.Entity actor, Logger logger) {
        net.minecraft.world.entity.Entity.RemovalReason reason = actor.getRemovalReason();
        if (reason == net.minecraft.world.entity.Entity.RemovalReason.DISCARDED
                || reason == net.minecraft.world.entity.Entity.RemovalReason.KILLED) {
            return true;
        }
        UUID id = actor.getUUID();
        logger.warning("Uncommitted entity rollback retired without destruction: " + id + " ("
                + (reason == null ? "unknown" : reason.name()) + "); recovery remains pending on entity load");
        return false;
    }
}
