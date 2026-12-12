package ict.minesunshineone.cookery.effect.compat;

import ict.minesunshineone.cookery.effect.SatiatedShieldRules;
import java.lang.reflect.Method;
import java.util.Optional;
import java.util.Set;
import net.kaleidoscope.lib.compat.IdentifierCompat;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.damage.CraftDamageSourceProxy;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.potion.PotionEffectType;

public final class SatiatedShield implements AutoCloseable {
    private static final TagKey<net.minecraft.world.damagesource.DamageType> WEAKNESS =
            createDamageTypeTag("kaleidoscope_cookery", "satiated_shield_weakness");
    private static final Set<String> WEAK_TYPES = Set.of("minecraft:wither_skull", "minecraft:wither", "minecraft:sonic_boom",
            "minecraft:indirect_magic", "minecraft:in_wall", "minecraft:freeze");
    private static final Method INVULNERABLE_2ARG = findMethod(Entity.class, "isInvulnerableTo", ServerLevel.class, DamageSource.class);
    private static final Method INVULNERABLE_1ARG = findMethod(Entity.class, "isInvulnerableTo", DamageSource.class);
    private static final Method REGISTRY_LOOKUP = findRegistryLookup();
    private static final Method REGISTRY_TAG_LOOKUP = findRegistryTagLookup();

    private volatile SatiatedShieldRules.Settings settings;
    private volatile boolean closed;

    public SatiatedShield(ConfigurationSection config) {
        this.reload(config);
    }

    @SuppressWarnings("unchecked")
    private static TagKey<net.minecraft.world.damagesource.DamageType> createDamageTypeTag(String namespace, String path) {
        try {
            Object id = IdentifierCompat.of(namespace, path);
            Method create = TagKey.class.getMethod("create", ResourceKey.class, IdentifierCompat.nativeClass());
            return (TagKey<net.minecraft.world.damagesource.DamageType>) create.invoke(null, Registries.DAMAGE_TYPE, id);
        } catch (ReflectiveOperationException error) {
            throw new ExceptionInInitializerError(error);
        }
    }

    private static Method findRegistryLookup() {
        for (String name : new String[]{"lookupOrThrow", "registryOrThrow"}) {
            try {
                Method method = RegistryAccess.class.getMethod(name, ResourceKey.class);
                if (Registry.class.isAssignableFrom(method.getReturnType())) {
                    return method;
                }
            } catch (NoSuchMethodException ignored) {
                // Try next candidate
            }
        }
        return null;
    }

    private static Method findRegistryTagLookup() {
        for (String name : new String[]{"get", "getTag"}) {
            try {
                Method method = Registry.class.getMethod(name, TagKey.class);
                if (Optional.class.isAssignableFrom(method.getReturnType())) {
                    return method;
                }
            } catch (NoSuchMethodException ignored) {
                // Try next candidate
            }
        }
        return null;
    }

    private static Method findMethod(Class<?> owner, String name, Class<?>... params) {
        try {
            return owner.getMethod(name, params);
        } catch (NoSuchMethodException absent) {
            return null;
        }
    }

    public void reload(ConfigurationSection config) {
        this.settings = SatiatedShieldRules.load(config);
    }

    public boolean enabled() {
        return !this.closed && this.settings.enabled();
    }

    private static boolean hasWeaknessTag(ServerPlayer nativePlayer) {
        if (REGISTRY_LOOKUP == null || REGISTRY_TAG_LOOKUP == null) {
            return false;
        }
        try {
            RegistryAccess access = ((Entity) nativePlayer).level().registryAccess();
            Object registry = REGISTRY_LOOKUP.invoke(access, Registries.DAMAGE_TYPE);
            return registry != null && ((Optional<?>) REGISTRY_TAG_LOOKUP.invoke(registry, WEAKNESS)).isPresent();
        } catch (ReflectiveOperationException ignored) {
            return false;
        }
    }

    private static boolean isWeakness(ServerPlayer nativePlayer, DamageSource source, EntityDamageEvent event) {
        if (hasWeaknessTag(nativePlayer)) {
            return source.is(WEAKNESS);
        }
        return WEAK_TYPES.contains(event.getDamageSource().getDamageType().getKey().toString())
                || source.is(DamageTypeTags.IS_EXPLOSION)
                || source.is(DamageTypeTags.IS_LIGHTNING);
    }

    private static boolean isInvulnerable(ServerPlayer nativePlayer, DamageSource source) {
        try {
            if (INVULNERABLE_2ARG != null) {
                return (boolean) INVULNERABLE_2ARG.invoke(nativePlayer, ((Entity) nativePlayer).level(), source);
            }
            if (INVULNERABLE_1ARG != null) {
                return (boolean) INVULNERABLE_1ARG.invoke(nativePlayer, source);
            }
            return false;
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot check ServerPlayer invulnerability", error);
        }
    }

    @SuppressWarnings("deprecation")
    public void damage(Object rawPlayer, EntityDamageEvent event) {
        SatiatedShieldRules.Settings policy = this.settings;
        if (this.closed || event.isCancelled() || !(event.getEntity() instanceof Player player) || !Bukkit.isOwnedByCurrentRegion(player)
                || !player.isValid() || player.isDead() || !policy.eligible(player.getFoodLevel(), player.hasPotionEffect(PotionEffectType.HUNGER))
                || !event.isApplicable(EntityDamageEvent.DamageModifier.MAGIC)
                || !event.isApplicable(EntityDamageEvent.DamageModifier.ABSORPTION)) {
            return;
        }
        ServerPlayer nativePlayer = (ServerPlayer) rawPlayer;
        DamageSource source = (DamageSource) CraftDamageSourceProxy.INSTANCE.getHandle(event.getDamageSource());
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY) || isInvulnerable(nativePlayer, source)) {
            return;
        }
        double before = event.getFinalDamage() - event.getDamage(EntityDamageEvent.DamageModifier.ABSORPTION);
        if (!Double.isFinite(before) || before <= 0 || before > Float.MAX_VALUE) {
            return;
        }
        SatiatedShieldRules.Result result = SatiatedShieldRules.calculate(policy, (float) before,
                player.getFoodLevel(), isWeakness(nativePlayer, source, event));
        nativePlayer.causeFoodExhaustion(result.exhaustion());
        if (this.closed || event.isCancelled() || !Bukkit.isOwnedByCurrentRegion(player) || !player.isValid() || player.isDead()) {
            return;
        }
        event.setDamage(EntityDamageEvent.DamageModifier.MAGIC,
                event.getDamage(EntityDamageEvent.DamageModifier.MAGIC) + result.damage() - before);
        event.setDamage(EntityDamageEvent.DamageModifier.ABSORPTION, -Math.min(player.getAbsorptionAmount(), result.damage()));
    }

    @Override
    public void close() {
        this.closed = true;
    }
}
