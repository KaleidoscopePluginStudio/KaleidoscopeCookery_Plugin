package ict.minesunshineone.cookery.enchant;

import net.kaleidoscope.cookery.util.InventoryUtils;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Repairable;
import net.momirealms.craftengine.bukkit.item.BukkitItemManager;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Upgrades only the old CE-minted sickle when carried by an online player. */
public final class LegacySickleMigration implements Listener, AutoCloseable {
    static final Key ID = Key.of("kaleidoscopecookery:sickle");
    private static final int OLD_MAX = 250, SOURCE_MAX = 2000, SOURCE_ENCHANT = 5;
    private final JavaPlugin owner;
    private final Set<Player> scheduled = ConcurrentHashMap.newKeySet();
    private volatile boolean closed;

    public LegacySickleMigration(JavaPlugin owner) {
        this.owner = owner;
        Bukkit.getPluginManager().registerEvents(this, owner);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void join(PlayerJoinEvent e) { enqueue(e.getPlayer()); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void click(InventoryClickEvent e) {
        if (e.getWhoClicked() instanceof Player player) enqueue(player);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void drag(InventoryDragEvent e) {
        if (e.getWhoClicked() instanceof Player player) enqueue(player);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void pickup(EntityPickupItemEvent e) {
        if (e.getEntity() instanceof Player player) enqueue(player);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void select(PlayerItemHeldEvent e) { enqueue(e.getPlayer()); }

    private void enqueue(Player player) {
        if (closed || !owner.isEnabled() || !scheduled.add(player)) return;
        if (player.getScheduler().run(owner, task -> {
            try {
                if (!closed && Bukkit.isOwnedByCurrentRegion(player) && player.isOnline() && player.isValid()) migrateCarried(player);
            } finally {
                scheduled.remove(player);
            }
        }, () -> scheduled.remove(player)) == null) scheduled.remove(player);
    }

    void migrateCarried(Player player) {
        var inventory = player.getInventory();
        ItemStack canonical = null;
        boolean changed = false;
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            var source = inventory.getItem(slot);
            if (source == null || source.getType() != org.bukkit.Material.IRON_HOE || source.getAmount() != 1) continue;
            var old = CraftItemStack.asNMSCopy(source);
            if (!isLegacyShape(old) || !ID.equals(BukkitItemManager.instance().customId(source))) continue;
            if (canonical == null) {
                var item = InventoryUtils.createOrEmpty(ID);
                if (item.isEmpty()) return;
                canonical = CraftItemStack.asNMSCopy(ItemStackUtils.getBukkitStack(item));
            }
            ItemStack upgraded = upgrade(old, ID, canonical);
            if (upgraded != null && source.equals(inventory.getItem(slot))) {
                inventory.setItem(slot, CraftItemStack.asBukkitCopy(upgraded));
                changed = true;
            }
        }
        if (changed) player.updateInventory();
    }

    private static boolean isLegacyShape(ItemStack stack) {
        // The old CE definition inherited the vanilla iron-hoe enchantability and repair tag.
        var vanilla = Items.IRON_HOE.components();
        int damage = stack.getOrDefault(DataComponents.DAMAGE, 0);
        return stack.is(Items.IRON_HOE) && stack.getCount() == 1 && stack.getOrDefault(DataComponents.MAX_DAMAGE, 0) == OLD_MAX
                && damage >= 0 && damage < OLD_MAX && stack.get(DataComponents.REPAIRABLE) != null
                && stack.get(DataComponents.REPAIRABLE).equals(vanilla.get(DataComponents.REPAIRABLE))
                && java.util.Objects.equals(stack.get(DataComponents.ENCHANTABLE), vanilla.get(DataComponents.ENCHANTABLE));
    }

    /** The caller has read the authoritative CE identity. The input patch is never modified. */
    static ItemStack upgrade(ItemStack old, Key id, ItemStack canonical) {
        if (!ID.equals(id) || !isLegacyShape(old) || !canonical.is(Items.IRON_HOE)
                || canonical.getOrDefault(DataComponents.MAX_DAMAGE, 0) != SOURCE_MAX) return null;
        var enchant = canonical.get(DataComponents.ENCHANTABLE);
        Repairable repair = canonical.get(DataComponents.REPAIRABLE);
        if (enchant == null || enchant.value() != SOURCE_ENCHANT || repair == null || repair.items().size() != 1
                || !repair.items().contains(Items.FLINT.builtInRegistryHolder())) return null;
        var out = old.copy();
        out.set(DataComponents.MAX_DAMAGE, SOURCE_MAX);
        out.set(DataComponents.ENCHANTABLE, enchant);
        out.set(DataComponents.REPAIRABLE, repair);
        return out;
    }

    @Override public void close() {
        closed = true;
        HandlerList.unregisterAll(this);
        scheduled.clear();
    }
}
