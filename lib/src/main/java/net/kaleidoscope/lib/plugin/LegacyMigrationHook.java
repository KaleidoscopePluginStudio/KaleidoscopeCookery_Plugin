package net.kaleidoscope.lib.plugin;

import org.bukkit.entity.LivingEntity;

/**
 * Extension hook for migrating legacy PDC status/item data formats on entity restore.
 */
@FunctionalInterface
public interface LegacyMigrationHook {
    void migrate(LivingEntity entity);
}
