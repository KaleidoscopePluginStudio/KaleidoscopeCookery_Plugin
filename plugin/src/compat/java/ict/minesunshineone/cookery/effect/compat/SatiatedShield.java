package ict.minesunshineone.cookery.effect.compat;

import ict.minesunshineone.cookery.effect.SatiatedShieldRules;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import io.papermc.paper.registry.TypedKey;
import io.papermc.paper.registry.keys.tags.DamageTypeTagKeys;
import io.papermc.paper.registry.tag.TagKey;
import java.lang.reflect.Method;
import java.util.Set;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.damage.CraftDamageSourceProxy;
import org.bukkit.Bukkit;
import org.bukkit.Registry;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.potion.PotionEffectType;

public final class SatiatedShield implements AutoCloseable {
    private static final TagKey<DamageType> WEAKNESS = TagKey.create(RegistryKey.DAMAGE_TYPE, "kaleidoscope_cookery:satiated_shield_weakness");
    private static final Set<String> WEAK_TYPES = Set.of("minecraft:wither_skull", "minecraft:wither", "minecraft:sonic_boom",
            "minecraft:indirect_magic", "minecraft:in_wall", "minecraft:freeze");
    private static final Method INVULNERABLE_2ARG = findMethod(Entity.class, "isInvulnerableTo", ServerLevel.class, DamageSource.class);
    private static final Method INVULNERABLE_1ARG = findMethod(Entity.class, "isInvulnerableTo", DamageSource.class);

    private volatile SatiatedShieldRules.Settings settings;
    private volatile boolean closed;

    public SatiatedShield(ConfigurationSection config) {
        this.reload(config);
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

    public static boolean bypass(DamageType type) {
        return tagged(type, DamageTypeTagKeys.BYPASSES_INVULNERABILITY);
    }

    public static boolean weakness(DamageType type) {
        Registry<DamageType> registry = RegistryAccess.registryAccess().getRegistry(RegistryKey.DAMAGE_TYPE);
        if (registry.hasTag(WEAKNESS)) {
            return tagged(type, WEAKNESS);
        }
        return WEAK_TYPES.contains(type.getKey().toString())
                || tagged(type, DamageTypeTagKeys.IS_EXPLOSION)
                || tagged(type, DamageTypeTagKeys.IS_LIGHTNING);
    }

    private static boolean tagged(DamageType type, TagKey<DamageType> tag) {
        return RegistryAccess.registryAccess().getRegistry(RegistryKey.DAMAGE_TYPE)
                .getTag(tag).contains(TypedKey.create(RegistryKey.DAMAGE_TYPE, type.getKey()));
    }

    private static boolean isInvulnerable(ServerPlayer nativePlayer, DamageSource source) {
        try {
            if (INVULNERABLE_2ARG != null) {
                return (boolean) INVULNERABLE_2ARG.invoke(nativePlayer, nativePlayer.level(), source);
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
                || bypass(event.getDamageSource().getDamageType()) || !event.isApplicable(EntityDamageEvent.DamageModifier.MAGIC)
                || !event.isApplicable(EntityDamageEvent.DamageModifier.ABSORPTION)) {
            return;
        }
        ServerPlayer nativePlayer = (ServerPlayer) rawPlayer;
        DamageSource source = (DamageSource) CraftDamageSourceProxy.INSTANCE.getHandle(event.getDamageSource());
        if (isInvulnerable(nativePlayer, source)) {
            return;
        }
        double before = event.getFinalDamage() - event.getDamage(EntityDamageEvent.DamageModifier.ABSORPTION);
        if (!Double.isFinite(before) || before <= 0 || before > Float.MAX_VALUE) {
            return;
        }
        SatiatedShieldRules.Result result = SatiatedShieldRules.calculate(policy, (float) before,
                player.getFoodLevel(), weakness(event.getDamageSource().getDamageType()));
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
