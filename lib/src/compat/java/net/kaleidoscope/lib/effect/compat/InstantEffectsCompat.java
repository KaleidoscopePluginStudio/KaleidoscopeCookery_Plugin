package net.kaleidoscope.lib.effect.compat;

import java.lang.reflect.Method;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.Entity;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.core.util.VersionHelper;
import org.bukkit.craftbukkit.potion.CraftPotionEffectType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.potion.PotionEffectType;

/**
 * Multi-version (1.21.1-26.3) native MobEffect.applyInstantaneousEffect adapter.
 */
public final class InstantEffectsCompat {
    private static volatile Method legacyApply;

    private InstantEffectsCompat() { }

    public static void apply(LivingEntity target, PotionEffectType type, int amplifier) {
        net.minecraft.world.entity.LivingEntity entity =
                (net.minecraft.world.entity.LivingEntity) BukkitAdaptor.adapt(target).minecraftEntity();
        MobEffect effect = CraftPotionEffectType.bukkitToMinecraft(type);
        if (VersionHelper.isOrAbove1_21_2) {
            effect.applyInstantaneousEffect((ServerLevel) entity.level(), entity, entity, entity, amplifier, 1.0);
            return;
        }
        try {
            Method method = legacyApply;
            if (method == null) {
                method = MobEffect.class.getMethod("applyInstantaneousEffect",
                        Entity.class, Entity.class, net.minecraft.world.entity.LivingEntity.class, int.class, double.class);
                legacyApply = method;
            }
            method.invoke(effect, entity, entity, entity, amplifier, 1.0);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot apply legacy instantaneous potion effect", error);
        }
    }
}
