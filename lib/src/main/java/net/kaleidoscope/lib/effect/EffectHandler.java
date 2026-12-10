package net.kaleidoscope.lib.effect;

import org.bukkit.entity.LivingEntity;

/**
 * Lifecycle callback handler for a custom status effect registered with {@link EffectService}.
 */
public interface EffectHandler {
    EffectHandler NOOP = new EffectHandler() { };

    default boolean supports(LivingEntity entity) {
        return true;
    }

    default void onApply(LivingEntity entity, int amplifier, boolean first) { }

    default void onTick(LivingEntity entity, int tick, int amplifier) { }

    default void onChanged(LivingEntity entity) { }

    default void onRemove(LivingEntity entity, boolean expired) { }

    default void onRestore(LivingEntity entity) { }

    default void onDepart(LivingEntity entity) { }

    default void onLoaded(LivingEntity entity) { }

    default void onInstant(LivingEntity entity, int amplifier) { }
}
