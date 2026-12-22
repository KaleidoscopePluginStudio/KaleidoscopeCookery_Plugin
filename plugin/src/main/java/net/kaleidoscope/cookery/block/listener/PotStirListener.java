package net.kaleidoscope.cookery.block.listener;

import net.kaleidoscope.cookery.block.behavior.PotBehavior;
import net.kaleidoscope.cookery.item.KitchenShovel;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.core.world.BlockPos;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;

/** The client sees an iron trapdoor and may also try to raise a shield after a main-hand stir. */
public final class PotStirListener implements Listener {
    @EventHandler(priority = EventPriority.LOWEST)
    public void onOffHand(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.OFF_HAND || event.getAction() != Action.RIGHT_CLICK_BLOCK
                || event.getClickedBlock() == null || event.getPlayer().isSneaking()) return;
        var block = event.getClickedBlock();
        if (!Bukkit.isOwnedByCurrentRegion(block.getLocation())) return;
        var state = CraftEngineBlocks.getCustomBlockState(block);
        if (state == null || state.isEmpty()) return;
        var pot = state.behavior().getFirst(PotBehavior.class);
        if (pot == null || !KitchenShovel.is(BukkitAdaptor.adapt(event.getPlayer().getInventory().getItemInMainHand()), pot.shovelItem)) return;
        var storage = BukkitAdaptor.adapt(block.getWorld()).storageWorld();
        if (storage != null && pot.hasIngredients(storage, new BlockPos(block.getX(), block.getY(), block.getZ()))) {
            event.setCancelled(true);
        }
    }
}
