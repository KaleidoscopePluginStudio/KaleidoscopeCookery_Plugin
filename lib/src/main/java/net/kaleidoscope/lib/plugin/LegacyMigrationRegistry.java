package net.kaleidoscope.lib.plugin;

import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.LivingEntity;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.plugin.Plugin;

/**
 * Shared registry of legacy PDC data migration hooks executed during entity effect restoration.
 */
public final class LegacyMigrationRegistry {
    private record Entry(Plugin owner, NamespacedKey legacyKey, LegacyMigrationHook hook) { }

    private static final LegacyMigrationRegistry INSTANCE = new LegacyMigrationRegistry();
    private final CopyOnWriteArrayList<Entry> entries = new CopyOnWriteArrayList<>();

    private LegacyMigrationRegistry() { }

    public static LegacyMigrationRegistry instance() {
        return INSTANCE;
    }

    public void register(Plugin owner, NamespacedKey legacyKey, LegacyMigrationHook hook) {
        Objects.requireNonNull(legacyKey, "legacyKey");
        Objects.requireNonNull(hook, "hook");
        this.entries.add(new Entry(owner, legacyKey, hook));
    }

    public void unregisterAll(Plugin owner) {
        if (owner != null) {
            this.entries.removeIf(entry -> entry.owner() == owner);
        }
    }

    public boolean hasLegacy(LivingEntity entity) {
        if (entity == null || this.entries.isEmpty()) {
            return false;
        }
        PersistentDataContainer pdc = entity.getPersistentDataContainer();
        for (Entry entry : this.entries) {
            if (entry.owner() != null && !entry.owner().isEnabled()) {
                continue;
            }
            if (pdc.has(entry.legacyKey())) {
                return true;
            }
        }
        return false;
    }

    public void migrateAll(LivingEntity entity) {
        if (entity == null || this.entries.isEmpty()) {
            return;
        }
        PersistentDataContainer pdc = entity.getPersistentDataContainer();
        for (Entry entry : this.entries) {
            if (entry.owner() != null && !entry.owner().isEnabled()) {
                continue;
            }
            if (pdc.has(entry.legacyKey())) {
                entry.hook().migrate(entity);
            }
        }
    }
}
