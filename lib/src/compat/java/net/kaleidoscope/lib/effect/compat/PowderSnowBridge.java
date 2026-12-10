package net.kaleidoscope.lib.effect.compat;

import net.minecraft.world.entity.Entity;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;

/**
 * Single-class server-loader bridge for powder snow walking physics (0 inner classes).
 */
public final class PowderSnowBridge {
    private static final NamespacedKey WALK = new NamespacedKey("kaleidoscope_addons", "tundra_walk");

    public static volatile boolean active;

    private PowderSnowBridge() { }

    public static void setActive(boolean value) {
        active = value;
    }

    public static boolean canWalk(Object entity) {
        if (!active) {
            return false;
        }
        org.bukkit.entity.Entity bukkit = ((Entity) entity).getBukkitEntity();
        if (bukkit instanceof LivingEntity living && Bukkit.isOwnedByCurrentRegion(living)) {
            return living.getPersistentDataContainer().getOrDefault(WALK, PersistentDataType.BYTE, (byte) 0) == 1;
        }
        return false;
    }

    public static float speedFactor(Object entity, float original) {
        if (!active) {
            return original;
        }
        org.bukkit.entity.Entity bukkit = ((Entity) entity).getBukkitEntity();
        if (!(bukkit instanceof LivingEntity living) || bukkit instanceof Player || !Bukkit.isOwnedByCurrentRegion(living)) {
            return original;
        }
        if (living.getPersistentDataContainer().getOrDefault(WALK, PersistentDataType.BYTE, (byte) 0) != 1) {
            return original;
        }
        Material ground = living.getLocation().subtract(0, 0.5000001, 0).getBlock().getType();
        if (ground == Material.SNOW || ground == Material.SNOW_BLOCK || ground == Material.POWDER_SNOW
                || ground == Material.ICE || ground == Material.PACKED_ICE
                || ground == Material.FROSTED_ICE || ground == Material.BLUE_ICE) {
            return 1.1f + Math.max(1.0f - ground.getSlipperiness(), 0.0f) * 0.5f;
        }
        return original;
    }
}
