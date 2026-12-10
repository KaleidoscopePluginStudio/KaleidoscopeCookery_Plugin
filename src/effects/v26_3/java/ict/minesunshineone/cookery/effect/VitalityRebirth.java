package ict.minesunshineone.cookery.effect;

import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.Entity;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.entity.CraftEntityProxy;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Zombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDeathEvent;

/** Source vitality uses the causing living attacker, not only a direct player killer. */
public final class VitalityRebirth implements Listener, AutoCloseable {
    private final Predicate<UUID> active;
    private final Predicate<LivingEntity> villager;
    private volatile boolean closed;

    public VitalityRebirth(Predicate<UUID> active) {
        this(active, victim -> ((Entity) CraftEntityProxy.INSTANCE.getEntity(victim)).level().getRandom().nextInt(20) == 0);
    }

    /** Deterministic test seam for existing source-outcome fixtures. */
    public VitalityRebirth(Predicate<UUID> active, BooleanSupplier villager) {
        this(active, victim -> villager.getAsBoolean());
    }

    private VitalityRebirth(Predicate<UUID> active, Predicate<LivingEntity> villager) {
        this.active = active;
        this.villager = villager;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void death(EntityDeathEvent event) {
        LivingEntity victim = event.getEntity();
        LivingEntity attacker = ict.minesunshineone.addons.util.RangedActors.attacker(event.getDamageSource());
        if (this.closed || !Bukkit.isOwnedByCurrentRegion(victim) || attacker == null
                || !this.active.test(attacker.getUniqueId())) {
            return;
        }
        EntityType type = victim.getType();
        if (CraftEntityProxy.INSTANCE.getEntity(victim) instanceof AgeableMob && victim instanceof Ageable growing) {
            if (!growing.isAdult()) {
                return;
            }
        } else if (victim instanceof Zombie zombie) {
            if (!zombie.isAdult()) {
                return;
            }
            if (this.villager.test(victim)) {
                type = EntityType.VILLAGER;
            }
        } else {
            return;
        }
        Class<? extends org.bukkit.entity.Entity> entityClass = type.getEntityClass();
        if (this.closed || entityClass == null || !LivingEntity.class.isAssignableFrom(entityClass)) {
            return;
        }
        Location at = victim.getLocation();
        Location position = new Location(at.getWorld(), at.getX(), at.getY(), at.getZ());
        @SuppressWarnings("unchecked")
        Class<? extends LivingEntity> childClass = (Class<? extends LivingEntity>) entityClass;
        LivingEntity child = at.getWorld().spawn(position, childClass, CreatureSpawnEvent.SpawnReason.CUSTOM, false, baby -> {
            if (baby instanceof Ageable growing) {
                growing.setBaby();
            }
        });
        if (this.closed && Bukkit.isOwnedByCurrentRegion(child)) {
            child.remove();
        }
    }

    @Override
    public void close() {
        this.closed = true;
        HandlerList.unregisterAll(this);
    }
}
