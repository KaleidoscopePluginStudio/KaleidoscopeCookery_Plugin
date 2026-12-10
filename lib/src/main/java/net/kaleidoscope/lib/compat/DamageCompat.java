package net.kaleidoscope.lib.compat;

import net.momirealms.craftengine.core.util.VersionHelper;
import org.bukkit.event.entity.EntityDamageEvent;

/**
 * Multi-version (1.21.1-26.3) damage helper covering hurt/hurtServer, fallDamage float/double,
 * and safe Bukkit DamageModifier adjustments (MAGIC -> BASE fallback).
 */
public final class DamageCompat {
    private DamageCompat() { }

    public static String entityHurtMethodName() {
        return VersionHelper.isOrAbove1_21_2 ? "hurtServer" : "hurt";
    }

    public static Class<?> fallDamageDistanceType() {
        return VersionHelper.isOrAbove1_21_5 ? double.class : float.class;
    }

    /**
     * Adjusts final damage by delta using MAGIC when applicable, falling back to BASE
     * so effects never silently skip damage types lacking MAGIC/ABSORPTION modifiers.
     */
    @SuppressWarnings("deprecation")
    public static boolean adjustDamage(EntityDamageEvent event, double delta, double absorptionAmount) {
        EntityDamageEvent.DamageModifier modifier = event.isApplicable(EntityDamageEvent.DamageModifier.MAGIC)
                ? EntityDamageEvent.DamageModifier.MAGIC
                : EntityDamageEvent.DamageModifier.BASE;
        if (!event.isApplicable(modifier)) {
            return false;
        }
        event.setDamage(modifier, event.getDamage(modifier) + delta);
        if (event.isApplicable(EntityDamageEvent.DamageModifier.ABSORPTION) && absorptionAmount >= 0.0) {
            double remaining = Math.max(0.0, event.getFinalDamage() - event.getDamage(EntityDamageEvent.DamageModifier.ABSORPTION));
            event.setDamage(EntityDamageEvent.DamageModifier.ABSORPTION, -Math.min(absorptionAmount, remaining));
        }
        return true;
    }
}
