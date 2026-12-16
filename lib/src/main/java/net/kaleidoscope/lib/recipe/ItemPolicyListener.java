package net.kaleidoscope.lib.recipe;

import net.momirealms.craftengine.bukkit.api.event.CustomBlockAttemptPlaceEvent;
import net.momirealms.craftengine.bukkit.api.event.FurnitureAttemptPlaceEvent;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import org.bukkit.entity.Player;
import org.bukkit.event.EventPriority;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.inventory.EquipmentSlot;

/** One registration owned by the core. No inventory scans or stack decoding on the unrestricted path. */
public final class ItemPolicyListener implements Listener {
    @EventHandler(priority = EventPriority.LOWEST)
    public void interact(PlayerInteractEvent event) {
        if (!ItemPolicy.checks(ItemPolicy.Action.USE)) return;
        if ((event.getAction() == Action.RIGHT_CLICK_BLOCK || event.getAction() == Action.RIGHT_CLICK_AIR)
                && !ItemPolicy.usable(event.getItem())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void entity(PlayerInteractEntityEvent event) {
        if (ItemPolicy.checks(ItemPolicy.Action.USE)
                && !ItemPolicy.usable(event.getPlayer().getInventory().getItem(event.getHand()))) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void entityAt(PlayerInteractAtEntityEvent event) { entity(event); }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void consume(PlayerItemConsumeEvent event) {
        if (ItemPolicy.checks(ItemPolicy.Action.CONSUME) && !ItemPolicy.consumable(event.getItem())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void vanilla(BlockPlaceEvent event) {
        if (ItemPolicy.checks(ItemPolicy.Action.PLACE) && !ItemPolicy.placeable(event.getItemInHand())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void block(CustomBlockAttemptPlaceEvent event) {
        if (!CropSettings.of(event.customBlock()).planting() || !canPlace(event.player(), event.hand())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void furniture(FurnitureAttemptPlaceEvent event) {
        if (!canPlace(event.player(), event.hand())) event.setCancelled(true);
    }

    private static boolean canPlace(Player player, InteractionHand hand) {
        if (!ItemPolicy.checks(ItemPolicy.Action.PLACE)) return true;
        var slot = hand == InteractionHand.MAIN_HAND ? EquipmentSlot.HAND : EquipmentSlot.OFF_HAND;
        return ItemPolicy.placeable(player.getInventory().getItem(slot));
    }
}
