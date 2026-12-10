package ict.minesunshineone.cookery.effect;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.*;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityTeleportEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.java.JavaPlugin;

/** Only collision-triggered work; a completed async teleport resumes on the entity's current owner. */
public final class ProjectileDodge implements AutoCloseable {
    private final JavaPlugin plugin;
    private final DodgeLanding landings = new DodgeLanding();
    private static final class Flight { int pending = 1; }
    private final Map<UUID, Flight> moving = new ConcurrentHashMap<>();
    private volatile boolean closed;
    public ProjectileDodge(JavaPlugin plugin) { this.plugin = plugin; }
    public void start(LivingEntity actor) {
        if (closed || !Bukkit.isOwnedByCurrentRegion(actor) || !actor.isValid()) return;
        // Serialize paid impacts with one counter per entity rather than overlapping async position changes.
        Flight active = moving.get(actor.getUniqueId());
        if (active != null) { active.pending++; return; }
        Flight flight = new Flight(); moving.put(actor.getUniqueId(), flight);
        try {
            if (actor.isInsideVehicle() && !actor.leaveVehicle()) { moving.remove(actor.getUniqueId(), flight); return; }
            if (!Bukkit.isOwnedByCurrentRegion(actor) || !actor.isValid()) { moving.remove(actor.getUniqueId(), flight); return; }
            attempt(actor, actor.getLocation(), 0, flight);
        } catch (RuntimeException error) { moving.remove(actor.getUniqueId(), flight); throw error; }
    }
    private void attempt(LivingEntity actor, Location origin, int start, Flight flight) {
        if (closed || !plugin.isEnabled() || !Bukkit.isOwnedByCurrentRegion(actor) || !actor.isValid()
                || actor.getWorld() != origin.getWorld() || actor.getLocation().distanceSquared(origin) > 1e-8
                || moving.get(actor.getUniqueId()) != flight) {
            moving.remove(actor.getUniqueId(), flight); return;
        }
        var random = ThreadLocalRandom.current(); var world = origin.getWorld();
        for (int i = start; i < 16; i++) {
            var candidate = origin.clone().add((random.nextDouble() - .5) * 3, 0, (random.nextDouble() - .5) * 3);
            candidate.setY(Math.clamp(origin.getY() + (random.nextDouble() - .5) * 3,
                    world.getMinHeight(), world.getMinHeight() + world.getLogicalHeight() - 1));
            world.sendGameEvent(actor, GameEvent.TELEPORT, origin.toVector());
            if (closed || !plugin.isEnabled() || !Bukkit.isOwnedByCurrentRegion(actor) || !actor.isValid() || actor.getWorld() != world
                    || actor.getLocation().distanceSquared(origin) > 1e-8) { moving.remove(actor.getUniqueId(), flight); return; }
            Location landing = landings.find(actor, candidate); if (landing == null) continue;
            // The supplied Folia async path does not emit the natural-teleport events used by randomTeleport.
            boolean allowed;
            if (actor instanceof Player player) {
                var event = new PlayerTeleportEvent(player, origin.clone(), landing, PlayerTeleportEvent.TeleportCause.PLUGIN);
                allowed = event.callEvent(); landing = event.getTo();
            } else {
                var event = new EntityTeleportEvent(actor, origin.clone(), landing);
                allowed = event.callEvent(); landing = event.getTo();
            }
            if (closed || !plugin.isEnabled() || !Bukkit.isOwnedByCurrentRegion(actor) || !actor.isValid() || actor.getWorld() != world
                    || actor.getLocation().distanceSquared(origin) > 1e-8) { moving.remove(actor.getUniqueId(), flight); return; }
            if (!allowed || landing == null || !landings.safe(actor, landing)) continue;
            int next = i + 1; var velocity = actor.getVelocity();
            actor.teleportAsync(landing, PlayerTeleportEvent.TeleportCause.PLUGIN).whenComplete((success, error) -> {
                if (closed || !plugin.isEnabled()) { moving.remove(actor.getUniqueId(), flight); return; }
                actor.getScheduler().run(plugin, task -> {
                    if (closed || !actor.isValid()) { moving.remove(actor.getUniqueId(), flight); return; }
                    if (error != null) {
                        moving.remove(actor.getUniqueId(), flight); plugin.getLogger().log(java.util.logging.Level.WARNING, "Dodge teleport failed", error); return;
                    }
                    if (!Boolean.TRUE.equals(success)) {
                        try { attempt(actor, origin, next, flight); }
                        catch (RuntimeException failure) { moving.remove(actor.getUniqueId(), flight); plugin.getLogger().log(java.util.logging.Level.WARNING, "Dodge retry failed", failure); }
                        return;
                    }
                    try {
                        actor.setVelocity(velocity);
                        landings.arrived(actor);
                        Bukkit.getRegionScheduler().execute(plugin, origin, () -> {
                            if (world.isChunkLoaded(origin.getBlockX() >> 4, origin.getBlockZ() >> 4))
                                world.playSound(origin, Sound.ENTITY_ENDERMAN_TELEPORT, SoundCategory.PLAYERS, 1, 1);
                        });
                    } finally { complete(actor, flight); }
                }, () -> moving.remove(actor.getUniqueId(), flight));
            });
            return;
        }
        complete(actor, flight);
    }
    private void complete(LivingEntity actor, Flight flight) {
        if (closed || !plugin.isEnabled() || !actor.isValid() || moving.get(actor.getUniqueId()) != flight || --flight.pending <= 0) {
            moving.remove(actor.getUniqueId(), flight); return;
        }
        actor.getScheduler().run(plugin, task -> attempt(actor, actor.getLocation(), 0, flight), () -> moving.remove(actor.getUniqueId(), flight));
    }
    @Override public void close() { closed = true; moving.clear(); }
}
