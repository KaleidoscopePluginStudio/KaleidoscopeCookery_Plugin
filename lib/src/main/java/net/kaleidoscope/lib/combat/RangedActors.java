package net.kaleidoscope.lib.combat;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.entity.CraftEntityProxy;
import net.momirealms.craftengine.proxy.minecraft.world.entity.EntityProxy;
import org.bukkit.Bukkit;
import org.bukkit.damage.DamageSource;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Projectile;

/**
 * Resolves projectile owners safely on the projectile's owning region (Folia getOwnerRaw with Paper fallback).
 */
public final class RangedActors {
    private static volatile MethodHandle ownerHandle;

    private RangedActors() { }

    private static MethodHandle resolveOwnerHandle() {
        MethodHandle cached = ownerHandle;
        if (cached != null) {
            return cached;
        }
        try {
            Class<?> projectile = Class.forName("net.minecraft.world.entity.projectile.Projectile");
            Class<?> entity = Class.forName("net.minecraft.world.entity.Entity");
            MethodHandle method;
            try {
                method = MethodHandles.publicLookup().findVirtual(projectile, "getOwnerRaw", MethodType.methodType(entity));
            } catch (NoSuchMethodException ordinaryPaper) {
                method = MethodHandles.publicLookup().findVirtual(projectile, "getOwner", MethodType.methodType(entity));
            }
            MethodHandle adapted = method.asType(MethodType.methodType(Object.class, Object.class));
            ownerHandle = adapted;
            return adapted;
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Projectile owner binding unavailable", error);
        }
    }

    public static Object nativeOwner(Projectile projectile) {
        if (projectile == null || !Bukkit.isOwnedByCurrentRegion(projectile)) {
            return null;
        }
        try {
            return (Object) resolveOwnerHandle().invokeExact(CraftEntityProxy.INSTANCE.getEntity(projectile));
        } catch (Throwable error) {
            throw new IllegalStateException("Cannot resolve local projectile owner", error);
        }
    }

    public static LivingEntity owner(Projectile projectile) {
        Object raw = nativeOwner(projectile);
        if (raw == null) {
            return null;
        }
        Entity bukkit = EntityProxy.INSTANCE.getBukkitEntity(raw);
        return bukkit instanceof LivingEntity living ? living : null;
    }

    public static LivingEntity attacker(DamageSource source) {
        Entity causing = source.getCausingEntity();
        Entity direct = source.getDirectEntity();
        if (causing instanceof LivingEntity living) {
            return living;
        }
        if (direct instanceof Projectile projectile && (causing == null || causing == direct)) {
            return foreignOwner(projectile);
        }
        return null;
    }

    public static LivingEntity foreignOwner(Projectile projectile) {
        LivingEntity owner = owner(projectile);
        return owner != null && !Bukkit.isOwnedByCurrentRegion(owner) ? owner : null;
    }
}
