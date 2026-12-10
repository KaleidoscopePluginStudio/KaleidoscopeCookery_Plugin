package net.kaleidoscope.lib.effect;

import java.lang.reflect.Method;
import org.bukkit.entity.LivingEntity;
import org.bukkit.potion.PotionEffectType;

/**
 * Invokes vanilla instantaneous potion effects directly across MC 1.21.1-26.3.
 */
public final class InstantEffects {
    private static volatile Method applyMethod;

    private InstantEffects() { }

    public static void apply(LivingEntity target, PotionEffectType type, int amplifier) {
        if (target == null || type == null) {
            return;
        }
        try {
            Method method = applyMethod;
            if (method == null) {
                Class<?> compat = Class.forName("net.kaleidoscope.lib.effect.compat.InstantEffectsCompat");
                method = compat.getMethod("apply", LivingEntity.class, PotionEffectType.class, int.class);
                applyMethod = method;
            }
            method.invoke(null, target, type, amplifier);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot apply instantaneous potion effect " + type.getKey(), error);
        }
    }
}
