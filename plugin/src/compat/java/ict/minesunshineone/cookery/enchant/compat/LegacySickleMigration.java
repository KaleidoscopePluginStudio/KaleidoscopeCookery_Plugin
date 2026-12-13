package ict.minesunshineone.cookery.enchant.compat;

import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.kaleidoscope.cookery.util.InventoryUtils;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantable;
import net.minecraft.world.item.enchantment.Repairable;
import net.momirealms.craftengine.bukkit.item.BukkitItemManager;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.util.VersionHelper;
import org.bukkit.Bukkit;
import org.bukkit.Material;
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
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.java.JavaPlugin;

/** Upgrades only the old CE-minted sickle when carried by an online player (1.21.2+ only). */
public final class LegacySickleMigration implements Listener, AutoCloseable {
    static final Key ID = Key.of("kaleidoscopecookery:sickle");
    private static final int OLD_MAX = 250;
    private static final int SOURCE_MAX = 2000;
    private static final int SOURCE_ENCHANT = 5;

    private final JavaPlugin owner;
    private final Set<Player> scheduled = ConcurrentHashMap.newKeySet();
    private volatile boolean closed;

    public LegacySickleMigration(JavaPlugin owner) {
        this.owner = owner;
        if (VersionHelper.isOrAbove1_21_2) {
            Bukkit.getPluginManager().registerEvents(this, owner);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void join(PlayerJoinEvent e) {
        enqueue(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void click(InventoryClickEvent e) {
        if (e.getWhoClicked() instanceof Player player
                && (isCandidate(e.getCurrentItem()) || isCandidate(e.getCursor()))) {
            enqueue(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void drag(InventoryDragEvent e) {
        if (e.getWhoClicked() instanceof Player player
                && (isCandidate(e.getOldCursor()) || isCandidate(e.getCursor()))) {
            enqueue(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void pickup(EntityPickupItemEvent e) {
        if (e.getEntity() instanceof Player player && isCandidate(e.getItem().getItemStack())) {
            enqueue(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void select(PlayerItemHeldEvent e) {
        Player player = e.getPlayer();
        if (isCandidate(player.getInventory().getItem(e.getNewSlot()))) {
            enqueue(player);
        }
    }

    private static boolean isCandidate(org.bukkit.inventory.ItemStack stack) {
        return stack != null && stack.getType() == Material.IRON_HOE && stack.getAmount() == 1;
    }

    private void enqueue(Player player) {
        if (this.closed || !this.owner.isEnabled() || !this.scheduled.add(player)) {
            return;
        }
        if (player.getScheduler().run(this.owner, task -> {
            try {
                if (!this.closed && Bukkit.isOwnedByCurrentRegion(player) && player.isOnline() && player.isValid()) {
                    migrateCarried(player);
                }
            } finally {
                this.scheduled.remove(player);
            }
        }, () -> this.scheduled.remove(player)) == null) {
            this.scheduled.remove(player);
        }
    }

    void migrateCarried(Player player) {
        PlayerInventory inventory = player.getInventory();
        ItemStack canonical = null;
        boolean changed = false;
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            org.bukkit.inventory.ItemStack source = inventory.getItem(slot);
            if (source == null || source.getType() != Material.IRON_HOE || source.getAmount() != 1) {
                continue;
            }
            ItemStack old = ((ItemStack) ItemStackUtils.unwrap(source)).copy();
            if (!isLegacyShape(old) || !ID.equals(BukkitItemManager.instance().customId(source))) {
                continue;
            }
            if (canonical == null) {
                Item item = InventoryUtils.createOrEmpty(ID);
                if (item.isEmpty()) {
                    return;
                }
                canonical = ((ItemStack) item.minecraftItem()).copy();
            }
            ItemStack upgraded = upgrade(old, ID, canonical);
            if (upgraded != null && source.equals(inventory.getItem(slot))) {
                inventory.setItem(slot, ItemStackUtils.getBukkitStack(upgraded).clone());
                changed = true;
            }
        }
        if (changed) {
            player.updateInventory();
        }
    }

    private static boolean isLegacyShape(ItemStack stack) {
        net.minecraft.core.component.DataComponentMap vanilla = Items.IRON_HOE.components();
        int damage = stack.getOrDefault(DataComponents.DAMAGE, 0);
        return stack.getItem() == Items.IRON_HOE && stack.getCount() == 1
                && stack.getOrDefault(DataComponents.MAX_DAMAGE, 0) == OLD_MAX
                && damage >= 0 && damage < OLD_MAX
                && stack.get(DataComponents.REPAIRABLE) != null
                && stack.get(DataComponents.REPAIRABLE).equals(vanilla.get(DataComponents.REPAIRABLE))
                && Objects.equals(stack.get(DataComponents.ENCHANTABLE), vanilla.get(DataComponents.ENCHANTABLE));
    }

    static ItemStack upgrade(ItemStack old, Key id, ItemStack canonical) {
        if (!ID.equals(id) || !isLegacyShape(old) || canonical.getItem() != Items.IRON_HOE
                || canonical.getOrDefault(DataComponents.MAX_DAMAGE, 0) != SOURCE_MAX) {
            return null;
        }
        Enchantable enchant = canonical.get(DataComponents.ENCHANTABLE);
        Repairable repair = canonical.get(DataComponents.REPAIRABLE);
        if (enchant == null || enchant.value() != SOURCE_ENCHANT || repair == null || repair.items().size() != 1
                || !repair.items().contains(Items.FLINT.builtInRegistryHolder())) {
            return null;
        }
        ItemStack out = old.copy();
        out.set(DataComponents.MAX_DAMAGE, SOURCE_MAX);
        out.set(DataComponents.ENCHANTABLE, enchant);
        out.set(DataComponents.REPAIRABLE, repair);
        return out;
    }

    @Override
    public void close() {
        this.closed = true;
        HandlerList.unregisterAll(this);
        this.scheduled.clear();
    }
}
