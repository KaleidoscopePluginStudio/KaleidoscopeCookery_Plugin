package net.kaleidoscope.lib.util;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import net.kaleidoscope.lib.plugin.AddonPlugin;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;

/**
 * Returns food containers on the next owner-region tick with durable crash recovery via {@link ItemReturnLedger}.
 */
public final class DeferredItemReturns implements Listener {
    private final AddonPlugin plugin;
    private final ItemReturnLedger ledger;
    private final long activation;
    private final Map<UUID, Object> scheduled = new ConcurrentHashMap<>();

    public DeferredItemReturns(AddonPlugin plugin, Path file) {
        this.plugin = plugin;
        this.activation = plugin.activation();
        try {
            this.ledger = new ItemReturnLedger(file);
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot load pending food containers; original file retained", failure);
        }
        Bukkit.getPluginManager().registerEvents(this, plugin);
        for (Player player : Bukkit.getOnlinePlayers()) {
            retry(player);
        }
    }

    public void remember(UUID ticket, UUID player, byte[] item) {
        if (ticket == null || player == null || item == null || item.length == 0) {
            return;
        }
        try {
            this.ledger.remember(ticket, player, item);
        } catch (IOException failure) {
            this.plugin.getLogger().log(Level.SEVERE,
                    "Deferred item remains in memory but could not be saved for " + player, failure);
        }
    }

    public void defer(Player player, ItemStack item) {
        if (item == null || item.isEmpty()) {
            return;
        }
        remember(UUID.randomUUID(), player.getUniqueId(), item.serializeAsBytes());
        retry(player);
    }

    private boolean active() {
        return this.plugin.isEnabled() && this.plugin.activation() == this.activation;
    }

    public void retry(Player player) {
        UUID id = player.getUniqueId();
        if (!active() || !this.ledger.hasPending(id)) {
            return;
        }
        // A late retirement callback must not clear a newer submission for the same player.
        Object task = new Object();
        if (this.scheduled.putIfAbsent(id, task) != null) {
            return;
        }
        boolean submitted = false;
        try {
            submitted = SafeScheduler.runEntity(this.plugin, player, () -> {
                boolean delivered = false;
                try {
                    delivered = this.scheduled.get(id) == task && claim(player);
                } finally {
                    if (this.scheduled.remove(id, task) && delivered) {
                        retry(player); // Only tickets added after the snapshot can still be pending.
                    }
                }
            }, () -> this.scheduled.remove(id, task));
        } finally {
            if (!submitted) {
                this.scheduled.remove(id, task);
            }
        }
    }

    private boolean claim(Player player) {
        if (!active() || !Bukkit.isOwnedByCurrentRegion(player)) {
            return false;
        }
        try {
            List<ItemReturnLedger.Entry> entries = this.ledger.prepareDelivery(player.getUniqueId());
            if (entries.isEmpty()) {
                return false;
            }
            List<ItemStack> outputs = entries.stream().map(entry -> {
                ItemStack stack = ItemStack.deserializeBytes(entry.item());
                if (stack.isEmpty()) {
                    throw new IllegalArgumentException("Empty saved food container");
                }
                return stack;
            }).toList();
            return PreparedPlayerOutput.claim(
                    player, outputs, this.plugin,
                    () -> active() && this.ledger.containsAll(entries),
                    () -> {
                        try {
                            return active() && this.ledger.acknowledgeAll(entries);
                        } catch (IOException failure) {
                            throw new IllegalStateException("Cannot commit food container delivery", failure);
                        }
                    });
        } catch (IOException | RuntimeException failure) {
            this.plugin.getLogger().log(Level.WARNING, "Food containers retained for " + player.getUniqueId(), failure);
            return false;
        }
    }

    @EventHandler
    public void join(PlayerJoinEvent event) {
        retry(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void interact(PlayerInteractEvent event) {
        retry(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void held(PlayerItemHeldEvent event) {
        retry(event.getPlayer());
    }
}
