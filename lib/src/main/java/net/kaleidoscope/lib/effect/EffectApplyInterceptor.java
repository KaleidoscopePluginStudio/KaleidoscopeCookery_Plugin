package net.kaleidoscope.lib.effect;

import net.momirealms.craftengine.core.util.Key;
import org.bukkit.entity.LivingEntity;

/**
 * Interceptor evaluated before a custom status effect is applied. Return {@code false} to block.
 */
@FunctionalInterface
public interface EffectApplyInterceptor {
    boolean allowApply(LivingEntity entity, Key effectId, int ticks, int amplifier);
}
