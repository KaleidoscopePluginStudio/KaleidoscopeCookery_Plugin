package net.kaleidoscope.cookery.item.listener;

import net.kaleidoscope.lib.recipe.ItemPolicy;

import net.kaleidoscope.cookery.item.behavior.CandiedSkewerItemBehavior;
import net.momirealms.craftengine.bukkit.item.BukkitItemManager;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.item.ItemDefinition;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.util.ItemUtils;
import org.bukkit.Bukkit;
import org.bukkit.entity.LivingEntity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/**
 * Applies optional melee attack_effect configured on any item using
 * {@code kaleidoscopecookery:candied_skewer_item}.
 */
public final class CandiedSkewerCombatListener implements Listener {

    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
    public void onEntityDamage(EntityDamageByEntityEvent event) {
        EntityDamageEvent.DamageCause cause = event.getCause();
        if (cause != EntityDamageEvent.DamageCause.ENTITY_ATTACK
                && cause != EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK) {
            return;
        }
        if (!(event.getDamager() instanceof LivingEntity attacker)
                || !(event.getEntity() instanceof LivingEntity target)) {
            return;
        }
        if (!Bukkit.isOwnedByCurrentRegion(target) || !target.isValid()) {
            return;
        }
        EntityEquipment equipment = attacker.getEquipment();
        if (equipment == null) {
            return;
        }
        ItemStack held = equipment.getItemInMainHand();
        if (held.getType().isAir()) {
            return;
        }
        Item wrapped = BukkitItemManager.instance().wrap(held);
        if (ItemUtils.isEmpty(wrapped)) {
            return;
        }
        ItemDefinition definition = CraftEngine.instance().itemManager().getItemDefinitionOrNull(wrapped.id());
        if (definition == null) {
            return;
        }
        CandiedSkewerItemBehavior behavior = definition.behavior().getFirst(CandiedSkewerItemBehavior.class);
        if (behavior == null || !ItemPolicy.special(wrapped.id().asString())) {
            return;
        }
        PotionEffectType effect = behavior.attackEffect();
        int duration = behavior.attackEffectDuration();
        if (effect != null && duration > 0) {
            target.addPotionEffect(new PotionEffect(effect, duration, behavior.attackEffectAmplifier()));
        }
    }
}
