package net.kaleidoscope.lib.recipe;

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.kaleidoscope.lib.compat.EquipmentChangeCompat;
import net.kaleidoscope.lib.item.Items;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import net.momirealms.craftengine.bukkit.api.event.CraftEngineReloadEvent;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.event.world.EntitiesUnloadEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Publishes owner-region equipment snapshots so foreign loot callbacks never read live cross-region inventories.
 */
public final class LootEquipment implements Listener, AutoCloseable {
    public record Gear(LivingEntity actor, String hand, String head, int looting) { }

    private final JavaPlugin plugin;
    private final Map<UUID, Gear> snapshots = new ConcurrentHashMap<>();
    private final Listener equipmentListener;
    private volatile boolean closed;

    public LootEquipment(JavaPlugin plugin) {
        this.plugin = plugin;
        Bukkit.getPluginManager().registerEvents(this, plugin);
        this.equipmentListener = EquipmentChangeCompat.register(plugin, null, this::capture);
        seedLoaded();
    }

    private void seedLoaded() {
        if (this.closed) {
            return;
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            SafeScheduler.runEntity(this.plugin, player, () -> capture(player));
        }
        for (World world : Bukkit.getWorlds()) {
            for (Chunk chunk : world.getLoadedChunks()) {
                int x = chunk.getX();
                int z = chunk.getZ();
                SafeScheduler.runRegion(this.plugin, world, x, z, () -> {
                    if (this.closed || !world.isChunkLoaded(x, z)) {
                        return;
                    }
                    for (Entity entity : world.getChunkAt(x, z).getEntities()) {
                        if (entity instanceof LivingEntity living) {
                            capture(living);
                        }
                    }
                });
            }
        }
    }

    private Gear capture(LivingEntity actor) {
        if (this.closed || !Bukkit.isOwnedByCurrentRegion(actor)) {
            return null;
        }
        EntityEquipment equipment = actor.getEquipment();
        ItemStack hand = equipment == null ? null : equipment.getItemInMainHand();
        Gear value = new Gear(
                actor,
                Items.id(hand),
                Items.id(equipment == null ? null : equipment.getHelmet()),
                hand == null ? 0 : hand.getEnchantmentLevel(Enchantment.LOOTING)
        );
        if ("minecraft:air".equals(value.hand()) && "minecraft:air".equals(value.head()) && value.looting() == 0) {
            this.snapshots.remove(actor.getUniqueId());
        } else {
            this.snapshots.put(actor.getUniqueId(), value);
        }
        return value;
    }

    public Gear read(LivingEntity actor) {
        if (this.closed || actor == null) {
            return null;
        }
        if (Bukkit.isOwnedByCurrentRegion(actor)) {
            return capture(actor);
        }
        Gear value = this.snapshots.get(actor.getUniqueId());
        return value != null && value.actor() == actor ? value : null;
    }

    private void forget(Entity entity) {
        this.snapshots.computeIfPresent(entity.getUniqueId(), (id, value) -> value.actor() == entity ? null : value);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void added(EntityAddToWorldEvent event) {
        if (event.getEntity() instanceof LivingEntity actor) {
            capture(actor);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void loaded(EntitiesLoadEvent event) {
        for (Entity entity : event.getEntities()) {
            if (entity instanceof LivingEntity actor) {
                capture(actor);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void unloaded(EntitiesUnloadEvent event) {
        for (Entity entity : event.getEntities()) {
            if (Bukkit.isOwnedByCurrentRegion(entity)) {
                forget(entity);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void removed(EntityRemoveFromWorldEvent event) {
        if (Bukkit.isOwnedByCurrentRegion(event.getEntity())) {
            forget(event.getEntity());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void joined(PlayerJoinEvent event) {
        capture(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void world(PlayerChangedWorldEvent event) {
        capture(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void quit(PlayerQuitEvent event) {
        forget(event.getPlayer());
    }

    @EventHandler
    public void reload(CraftEngineReloadEvent event) {
        seedLoaded();
    }

    @Override
    public void close() {
        this.closed = true;
        EquipmentChangeCompat.unregister(this.equipmentListener);
        HandlerList.unregisterAll(this);
        this.snapshots.clear();
    }
}
