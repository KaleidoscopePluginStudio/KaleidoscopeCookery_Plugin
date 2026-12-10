package net.kaleidoscope.lib.util;

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import java.io.IOException;
import java.util.UUID;
import java.util.logging.Logger;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.ItemMergeEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.plugin.Plugin;

/**
 * Recovers failed output item entities on chunk/entity load while preventing pickup or merge.
 */
final class EntityRollbackRecovery implements Listener {
    private final EntityRollbackLedger ledger;
    private final Logger logger;

    EntityRollbackRecovery(EntityRollbackLedger ledger, Logger logger) {
        this.ledger = ledger;
        this.logger = logger;
    }

    void remember(UUID id) throws IOException {
        this.ledger.remember(id);
    }

    boolean blocked(Item item) {
        return this.ledger.contains(item.getUniqueId());
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void pickup(EntityPickupItemEvent event) {
        if (blocked(event.getItem())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void hopper(InventoryPickupItemEvent event) {
        if (blocked(event.getItem())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void merge(ItemMergeEvent event) {
        if (blocked(event.getEntity()) || blocked(event.getTarget())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void loaded(EntitiesLoadEvent event) {
        for (Entity entity : event.getEntities()) {
            recover(entity);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void added(EntityAddToWorldEvent event) {
        Entity entity = event.getEntity();
        if (entity instanceof Item item && blocked(item)) {
            OwnedEntityCleanup.queue(item, this.logger);
        }
    }

    private void recover(Entity entity) {
        if (entity instanceof Item item && blocked(item)) {
            OwnedEntityCleanup.discard(item, this.logger);
        }
    }

    void recoverLoaded(Plugin plugin) {
        if (this.ledger.isEmpty()) {
            return;
        }
        for (World world : Bukkit.getWorlds()) {
            for (Chunk chunk : world.getLoadedChunks()) {
                int x = chunk.getX();
                int z = chunk.getZ();
                SafeScheduler.runRegion(plugin, world, x, z, () -> {
                    if (!plugin.isEnabled()
                            || !world.isChunkLoaded(x, z)
                            || !Bukkit.isOwnedByCurrentRegion(world, x, z)
                            || !chunk.isEntitiesLoaded()) {
                        return;
                    }
                    for (Entity entity : chunk.getEntities()) {
                        recover(entity);
                    }
                });
            }
        }
    }
}
