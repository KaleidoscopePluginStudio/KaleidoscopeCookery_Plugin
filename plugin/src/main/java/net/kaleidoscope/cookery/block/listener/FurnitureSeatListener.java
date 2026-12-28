package net.kaleidoscope.cookery.block.listener;

import net.kaleidoscope.cookery.item.ItemKeys;
import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import net.momirealms.craftengine.bukkit.entity.furniture.BukkitFurnitureManager;
import net.momirealms.craftengine.bukkit.entity.seat.BukkitSeatManager;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityMountEvent;
import org.bukkit.persistence.PersistentDataType;

/** CE seats are a fallback after furniture interactions. Do not cancel carpet changes or placement. */
public final class FurnitureSeatListener implements Listener {
    @EventHandler(ignoreCancelled = true)
    public void onMount(EntityMountEvent event) {
        if (!(event.getEntity() instanceof Player)) return;
        var mount = event.getMount();
        if (!(mount instanceof ArmorStand || mount instanceof ItemDisplay)) return;
        var data = mount.getPersistentDataContainer();
        if (!data.has(BukkitSeatManager.SEAT_KEY)
                || !data.has(BukkitSeatManager.SEAT_EXTRA_DATA_KEY, PersistentDataType.BYTE_ARRAY)) return;
        var seat = BukkitSeatManager.instance().getSeatExtraData(mount);
        if (!"furniture".equals(seat.getString("type", ""))) return;
        var furniture = BukkitFurnitureManager.instance().loadedFurnitureByMetaEntityId(seat.getInt("entity_id", -1));
        if (furniture == null || !ItemKeys.NAMESPACE.equals(furniture.id().namespace())) return;
        String id = furniture.id().value();
        if (!id.startsWith("chair_") && !id.startsWith("cook_stool_")) return;
        if (!KaleidoscopeCookeryPlugin.instance().features().enabled("furniture-seating")) {
            event.setCancelled(true);
            return;
        }
        var pos = furniture.position();
        net.kaleidoscope.lib.block.BenchExitListener.track(mount,
                (int) Math.floor(pos.x), (int) Math.floor(pos.y), (int) Math.floor(pos.z));
    }
}
