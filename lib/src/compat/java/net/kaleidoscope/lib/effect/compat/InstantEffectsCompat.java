package net.kaleidoscope.lib.effect.compat;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.Entity;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import org.bukkit.craftbukkit.potion.CraftPotionEffectType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.potion.PotionEffectType;

/**
 * Multi-version (1.21.1-26.3) native MobEffect instantaneous effect adapter:
 * covers 1.21.1 5-arg applyInstantenousEffect, 1.21.2-26.1.x 6-arg applyInstantenousEffect,
 * and 26.2+ 6-arg applyInstantaneousEffect.
 */
public final class InstantEffectsCompat {
    private static volatile MethodHandle applyHandle;
    private static volatile boolean sixArgs;

    private InstantEffectsCompat() { }

    public static void apply(LivingEntity target, PotionEffectType type, int amplifier) {
        net.minecraft.world.entity.LivingEntity entity =
                (net.minecraft.world.entity.LivingEntity) BukkitAdaptor.adapt(target).minecraftEntity();
        MobEffect effect = CraftPotionEffectType.bukkitToMinecraft(type);
        MethodHandle handle = resolveApply();
        try {
            if (sixArgs) {
                handle.invoke(effect, (ServerLevel) ((Entity) entity).level(), entity, entity, entity, amplifier, 1.0);
            } else {
                handle.invoke(effect, entity, entity, entity, amplifier, 1.0);
            }
        } catch (Throwable error) {
            if (error instanceof Error err) {
                throw err;
            }
            throw new IllegalStateException("Cannot apply instantaneous potion effect", error);
        }
    }

    private static MethodHandle resolveApply() {
        MethodHandle cached = applyHandle;
        if (cached != null) {
            return cached;
        }
        synchronized (InstantEffectsCompat.class) {
            if (applyHandle != null) {
                return applyHandle;
            }
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            for (String name : new String[]{"applyInstantaneousEffect", "applyInstantenousEffect"}) {
                try {
                    Method method = MobEffect.class.getMethod(name,
                            ServerLevel.class, Entity.class, Entity.class,
                            net.minecraft.world.entity.LivingEntity.class, int.class, double.class);
                    sixArgs = true;
                    applyHandle = lookup.unreflect(method);
                    return applyHandle;
                } catch (NoSuchMethodException ignored) {
                    // Try next signature
                } catch (IllegalAccessException error) {
                    throw new IllegalStateException("Cannot unreflect MobEffect." + name, error);
                }
            }
            for (String name : new String[]{"applyInstantenousEffect", "applyInstantaneousEffect"}) {
                try {
                    Method method = MobEffect.class.getMethod(name,
                            Entity.class, Entity.class,
                            net.minecraft.world.entity.LivingEntity.class, int.class, double.class);
                    sixArgs = false;
                    applyHandle = lookup.unreflect(method);
                    return applyHandle;
                } catch (NoSuchMethodException ignored) {
                    // Try next signature
                } catch (IllegalAccessException error) {
                    throw new IllegalStateException("Cannot unreflect MobEffect." + name, error);
                }
            }
            throw new IllegalStateException("Cannot locate MobEffect instantaneous effect method");
        }
    }
}
