package net.kaleidoscope.cookery.block.listener;

import net.kaleidoscope.cookery.block.entity.MillstoneController;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;

import java.util.UUID;

// 受伤后的解绑与原 Mod 一致，不再切换到骡子的速度。
public class MillstoneDamageListener implements Listener {

    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
    public void onPullerDamage(EntityDamageEvent event) {
        UUID damaged = event.getEntity().getUniqueId();
        MillstoneController ctrl = MillstoneController.ACTIVE_ANIMAL_PULLERS.get(damaged);
        if (ctrl == null) {
            return;
        }
        ctrl.onPullerDamaged(damaged);
    }
}
