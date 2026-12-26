package net.kaleidoscope.cookery.item.listener;

import net.kaleidoscope.lib.compat.ItemCompat;
import net.kaleidoscope.lib.item.Items;
import net.kaleidoscope.lib.recipe.ItemPolicy;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;

public final class HamBat implements Listener {
    private static final String ID = "kaleidoscopecookery:hercules_ham_bat";
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void strike(EntityDamageByEntityEvent event) {
        if (event.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK || event.getFinalDamage() <= 0
                || !(event.getDamager() instanceof Player player) || !(event.getEntity() instanceof LivingEntity target)
                || !Bukkit.isOwnedByCurrentRegion(player) || !Bukkit.isOwnedByCurrentRegion(target)) return;
        var held = player.getInventory().getItemInMainHand();
        if (!ID.equals(Items.id(held)) || !ItemPolicy.special(held) || ItemCompat.hasKeyCooldown(player, ID, held.getType())) return;
        ItemCompat.setKeyCooldown(player, ID, held.getType(), 160);
        double yaw = Math.toRadians(player.getYaw());
        target.knockback(4, Math.sin(yaw), -Math.cos(yaw));
        player.setSaturation(Math.max(0, player.getSaturation() - 5));
        player.setFoodLevel(Math.max(0, player.getFoodLevel() - 5));
        target.getWorld().playSound(target.getLocation(), Sound.ITEM_MACE_SMASH_GROUND, .8f, .85f);
        target.getWorld().playSound(target.getLocation(), Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK, 1, .7f);
    }
}
