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
     * Returns the pre-absorption damage amount ({@code finalDamage - absorptionModifier}) for a damage event,
     * or {@code Double.NaN} if the value is not finite or negative.
     */
    @SuppressWarnings("deprecation")
    public static double preDamageAmount(EntityDamageEvent event) {
        boolean hasAbsorption = event.isApplicable(EntityDamageEvent.DamageModifier.ABSORPTION);
        double before = event.getFinalDamage()
                - (hasAbsorption ? event.getDamage(EntityDamageEvent.DamageModifier.ABSORPTION) : 0.0);
        return Double.isFinite(before) && before >= 0.0 ? before : Double.NaN;
    }

    /**
     * Applies a pre-absorption damage reduction and updated absorption spend without recalculating armor.
     * Modifies {@code MAGIC} when applicable, falling back to {@code BASE}.
     */
    @SuppressWarnings("deprecation")
    public static boolean applyPreDamage(EntityDamageEvent event, double reduced, double absorbed) {
        boolean hasAbsorption = event.isApplicable(EntityDamageEvent.DamageModifier.ABSORPTION);
        double before = event.getFinalDamage()
                - (hasAbsorption ? event.getDamage(EntityDamageEvent.DamageModifier.ABSORPTION) : 0.0);
        if (!Double.isFinite(before) || before < 0.0) {
            return false;
        }
        EntityDamageEvent.DamageModifier modifier = event.isApplicable(EntityDamageEvent.DamageModifier.MAGIC)
                ? EntityDamageEvent.DamageModifier.MAGIC
                : EntityDamageEvent.DamageModifier.BASE;
        if (!event.isApplicable(modifier)) {
            return false;
        }
        event.setDamage(modifier, event.getDamage(modifier) + reduced - before);
        if (hasAbsorption) {
            event.setDamage(EntityDamageEvent.DamageModifier.ABSORPTION, -Math.max(0.0, absorbed));
        }
        return true;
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
