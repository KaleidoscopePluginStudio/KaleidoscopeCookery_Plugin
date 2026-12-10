package ict.minesunshineone.cookery.effect;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.GameEvent;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityTeleportEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

/** Only collision-triggered work; a completed async teleport resumes on the entity's current owner. */
public final class ProjectileDodge implements AutoCloseable {
    private static final class Flight {
        int pending = 1;
    }

    private final JavaPlugin plugin;
    private final KitchenCompatBridge compat;
    private final Map<UUID, Flight> moving = new ConcurrentHashMap<>();
    private volatile boolean closed;

    public ProjectileDodge(JavaPlugin plugin, KitchenCompatBridge compat) {
        this.plugin = plugin;
        this.compat = compat;
    }

    public void start(LivingEntity actor) {
        if (this.closed || !Bukkit.isOwnedByCurrentRegion(actor) || !actor.isValid()) {
            return;
        }
        Flight active = this.moving.get(actor.getUniqueId());
        if (active != null) {
            active.pending++;
            return;
        }
        Flight flight = new Flight();
        this.moving.put(actor.getUniqueId(), flight);
        try {
            if (actor.isInsideVehicle() && !actor.leaveVehicle()) {
                this.moving.remove(actor.getUniqueId(), flight);
                return;
            }
            if (!Bukkit.isOwnedByCurrentRegion(actor) || !actor.isValid()) {
                this.moving.remove(actor.getUniqueId(), flight);
                return;
            }
            attempt(actor, actor.getLocation(), 0, flight);
        } catch (RuntimeException error) {
            this.moving.remove(actor.getUniqueId(), flight);
            throw error;
        }
    }

    private void attempt(LivingEntity actor, Location origin, int start, Flight flight) {
        if (this.closed || !this.plugin.isEnabled() || !Bukkit.isOwnedByCurrentRegion(actor) || !actor.isValid()
                || actor.getWorld() != origin.getWorld() || actor.getLocation().distanceSquared(origin) > 1e-8
                || this.moving.get(actor.getUniqueId()) != flight) {
            this.moving.remove(actor.getUniqueId(), flight);
            return;
        }
        ThreadLocalRandom random = ThreadLocalRandom.current();
        World world = origin.getWorld();
        for (int i = start; i < 16; i++) {
            Location candidate = origin.clone().add((random.nextDouble() - 0.5) * 3, 0, (random.nextDouble() - 0.5) * 3);
            candidate.setY(Math.clamp(origin.getY() + (random.nextDouble() - 0.5) * 3,
                    world.getMinHeight(), world.getMinHeight() + world.getLogicalHeight() - 1));
            world.sendGameEvent(actor, GameEvent.TELEPORT, origin.toVector());
            if (this.closed || !this.plugin.isEnabled() || !Bukkit.isOwnedByCurrentRegion(actor) || !actor.isValid()
                    || actor.getWorld() != world || actor.getLocation().distanceSquared(origin) > 1e-8) {
                this.moving.remove(actor.getUniqueId(), flight);
                return;
            }
            Location landing = this.compat.findDodgeLanding(actor, candidate);
            if (landing == null) {
                continue;
            }
            boolean allowed;
            if (actor instanceof Player player) {
                PlayerTeleportEvent event = new PlayerTeleportEvent(player, origin.clone(), landing, PlayerTeleportEvent.TeleportCause.PLUGIN);
                allowed = event.callEvent();
                landing = event.getTo();
            } else {
                EntityTeleportEvent event = new EntityTeleportEvent(actor, origin.clone(), landing);
                allowed = event.callEvent();
                landing = event.getTo();
            }
            if (this.closed || !this.plugin.isEnabled() || !Bukkit.isOwnedByCurrentRegion(actor) || !actor.isValid()
                    || actor.getWorld() != world || actor.getLocation().distanceSquared(origin) > 1e-8) {
                this.moving.remove(actor.getUniqueId(), flight);
                return;
            }
            if (!allowed || landing == null || !this.compat.isDodgeLandingSafe(actor, landing)) {
                continue;
            }
            int next = i + 1;
            Vector velocity = actor.getVelocity();
            actor.teleportAsync(landing, PlayerTeleportEvent.TeleportCause.PLUGIN).whenComplete((success, error) -> {
                if (this.closed || !this.plugin.isEnabled()) {
                    this.moving.remove(actor.getUniqueId(), flight);
                    return;
                }
                actor.getScheduler().run(this.plugin, task -> {
                    if (this.closed || !actor.isValid()) {
                        this.moving.remove(actor.getUniqueId(), flight);
                        return;
                    }
                    if (error != null) {
                        this.moving.remove(actor.getUniqueId(), flight);
                        this.plugin.getLogger().log(Level.WARNING, "Dodge teleport failed", error);
                        return;
                    }
                    if (!Boolean.TRUE.equals(success)) {
                        try {
                            attempt(actor, origin, next, flight);
                        } catch (RuntimeException failure) {
                            this.moving.remove(actor.getUniqueId(), flight);
                            this.plugin.getLogger().log(Level.WARNING, "Dodge retry failed", failure);
                        }
                        return;
                    }
                    try {
                        actor.setVelocity(velocity);
                        this.compat.dodgeArrived(actor);
                        Bukkit.getRegionScheduler().execute(this.plugin, origin, () -> {
                            if (world.isChunkLoaded(origin.getBlockX() >> 4, origin.getBlockZ() >> 4)) {
                                world.playSound(origin, Sound.ENTITY_ENDERMAN_TELEPORT, SoundCategory.PLAYERS, 1, 1);
                            }
                        });
                    } finally {
                        complete(actor, flight);
                    }
                }, () -> this.moving.remove(actor.getUniqueId(), flight));
            });
            return;
        }
        complete(actor, flight);
    }

    private void complete(LivingEntity actor, Flight flight) {
        if (this.closed || !this.plugin.isEnabled() || !actor.isValid()
                || this.moving.get(actor.getUniqueId()) != flight || --flight.pending <= 0) {
            this.moving.remove(actor.getUniqueId(), flight);
            return;
        }
        actor.getScheduler().run(this.plugin, task -> attempt(actor, actor.getLocation(), 0, flight),
                () -> this.moving.remove(actor.getUniqueId(), flight));
    }

    @Override
    public void close() {
        this.closed = true;
        this.moving.clear();
    }
}
