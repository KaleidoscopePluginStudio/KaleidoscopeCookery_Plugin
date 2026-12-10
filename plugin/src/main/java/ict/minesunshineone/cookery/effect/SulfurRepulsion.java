package ict.minesunshineone.cookery.effect;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.momirealms.craftengine.proxy.minecraft.world.entity.EntityProxy;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Phantom;
import org.bukkit.util.BoundingBox;

/** Index committed targets, including silent native changes, instead of scanning living entities every pulse. */
public final class SulfurRepulsion implements AutoCloseable {
    private final KitchenCompatBridge compat;
    private final Map<UUID, UUID> targets = new ConcurrentHashMap<>();
    private final Map<UUID, Map<UUID, Phantom>> hunters = new ConcurrentHashMap<>();
    private volatile boolean closed;

    public SulfurRepulsion(KitchenCompatBridge compat) {
        this.compat = compat;
    }

    public void nativeTarget(Object actor, Object target) {
        if (!this.closed && actor != null && EntityProxy.INSTANCE.getBukkitEntity(actor) instanceof Phantom phantom) {
            this.update(phantom, target == null ? null : EntityProxy.INSTANCE.getUUID(target));
        }
    }

    public void loaded(LivingEntity actor) {
        if (actor instanceof Phantom phantom && Bukkit.isOwnedByCurrentRegion(phantom)) {
            LivingEntity target = phantom.getTarget();
            this.update(phantom, target == null ? null : target.getUniqueId());
        }
    }

    public void syncNearbyPhantoms(LivingEntity holder) {
        if (this.closed || !Bukkit.isOwnedByCurrentRegion(holder) || !holder.isValid()) {
            return;
        }
        for (Entity nearby : holder.getNearbyEntities(16.0, 24.0, 16.0)) {
            if (nearby instanceof Phantom phantom && Bukkit.isOwnedByCurrentRegion(phantom) && phantom.isValid()) {
                LivingEntity target = phantom.getTarget();
                if (target != null) {
                    this.update(phantom, target.getUniqueId());
                }
            }
        }
    }

    private void update(Phantom phantom, UUID target) {
        if (this.closed) {
            return;
        }
        UUID id = phantom.getUniqueId();
        UUID previous = target == null ? this.targets.remove(id) : this.targets.put(id, target);
        if (previous != null && !previous.equals(target)) {
            this.hunters.computeIfPresent(previous, (key, group) -> {
                group.remove(id);
                return group.isEmpty() ? null : group;
            });
        }
        if (target != null) {
            this.hunters.compute(target, (key, group) -> {
                if (group == null) {
                    group = new ConcurrentHashMap<>();
                }
                group.put(id, phantom);
                return group;
            });
        }
    }

    public void departed(LivingEntity actor) {
        if (actor instanceof Phantom phantom) {
            this.update(phantom, null);
        }
    }

    public void pulse(LivingEntity holder) {
        if (this.closed || !Bukkit.isOwnedByCurrentRegion(holder) || !holder.isValid()) {
            return;
        }
        Map<UUID, Phantom> group = this.hunters.get(holder.getUniqueId());
        if (group == null) {
            return;
        }
        Location point = holder.getLocation();
        int x = point.getBlockX();
        int y = point.getBlockY();
        int z = point.getBlockZ();
        BoundingBox bounds = new BoundingBox(x - 8, y - 16, z - 8, x + 9, y + 17, z + 9);
        for (Phantom phantom : group.values()) {
            if (this.closed || !Bukkit.isOwnedByCurrentRegion(holder) || !holder.isValid()) {
                return;
            }
            if (!Bukkit.isOwnedByCurrentRegion(phantom) || !phantom.isValid()) {
                continue;
            }
            LivingEntity target = phantom.getTarget();
            if (target != holder) {
                this.update(phantom, target == null ? null : target.getUniqueId());
                continue;
            }
            if (phantom.getWorld() == holder.getWorld() && phantom.getBoundingBox().overlaps(bounds)) {
                this.compat.clearPhantomTarget(phantom);
            }
        }
    }

    @Override
    public void close() {
        this.closed = true;
        this.targets.clear();
        this.hunters.clear();
    }
}
