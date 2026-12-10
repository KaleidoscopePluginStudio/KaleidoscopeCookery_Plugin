package net.kaleidoscope.lib.effect;

import io.papermc.paper.event.player.PlayerTrackEntityEvent;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.kaleidoscope.lib.compat.IdentifierCompat;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import org.bukkit.Bukkit;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Projects authoritative custom-effect carrier state to tracking clients on transitions
 * and entity-track pairing across MC 1.21.1-26.3.
 */
public final class TrackedLivingEffect implements Listener, AutoCloseable {
    private static volatile Method broadcastMethod;
    private static volatile Method sendPlayerMethod;

    private final Object channel;
    private final JavaPlugin plugin;
    private final Map<UUID, LivingEntity> carriers = new HashMap<>();
    private boolean closed;

    public TrackedLivingEffect(JavaPlugin plugin, String channelPath) {
        this.plugin = plugin;
        this.channel = IdentifierCompat.of("ict_kaleidoscope", channelPath);
    }

    public void start() {
        Bukkit.getPluginManager().registerEvents(this, this.plugin);
    }

    public synchronized void update(LivingEntity actor, boolean active) {
        if (this.closed || !Bukkit.isOwnedByCurrentRegion(actor)) {
            return;
        }
        if (active) {
            if (this.carriers.put(actor.getUniqueId(), actor) == actor) {
                return;
            }
        } else if (!this.carriers.remove(actor.getUniqueId(), actor)) {
            return;
        }
        broadcast(actor, encode(actor.getEntityId(), actor.getUniqueId(), active));
    }

    public synchronized void departed(LivingEntity actor) {
        this.carriers.remove(actor.getUniqueId(), actor);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void tracking(PlayerTrackEntityEvent event) {
        if (!(event.getEntity() instanceof LivingEntity actor) || !isCarrier(actor)) {
            return;
        }
        Player viewer = event.getPlayer();
        SafeScheduler.runEntity(this.plugin, actor, () -> afterPairing(actor, viewer));
    }

    private synchronized boolean isCarrier(LivingEntity actor) {
        return !this.closed && this.carriers.get(actor.getUniqueId()) == actor;
    }

    private synchronized void afterPairing(LivingEntity actor, Player viewer) {
        if (isCarrier(actor) && actor.getTrackedBy().contains(viewer)) {
            sendPlayer(viewer, encode(actor.getEntityId(), actor.getUniqueId(), true));
        }
    }

    public static byte[] encode(int entityId, UUID identity, boolean active) {
        return ByteBuffer.allocate(Integer.BYTES + 2 * Long.BYTES + 1)
                .putInt(entityId)
                .putLong(identity.getMostSignificantBits())
                .putLong(identity.getLeastSignificantBits())
                .put((byte) (active ? 1 : 0))
                .array();
    }

    private void broadcast(LivingEntity actor, byte[] payload) {
        try {
            ensureCompat();
            broadcastMethod.invoke(null, this.channel, actor, payload);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot broadcast tracked living effect payload", error);
        }
    }

    private void sendPlayer(Player viewer, byte[] payload) {
        try {
            ensureCompat();
            sendPlayerMethod.invoke(null, this.channel, viewer, payload);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot send tracked living effect payload", error);
        }
    }

    private static void ensureCompat() throws ReflectiveOperationException {
        if (broadcastMethod == null) {
            Class<?> compat = Class.forName("net.kaleidoscope.lib.effect.compat.TrackedLivingEffectCompat");
            broadcastMethod = compat.getMethod("broadcast", Object.class, LivingEntity.class, byte[].class);
            sendPlayerMethod = compat.getMethod("sendToPlayer", Object.class, Player.class, byte[].class);
        }
    }

    @Override
    public synchronized void close() {
        this.closed = true;
        HandlerList.unregisterAll(this);
        if (!this.carriers.isEmpty()) {
            byte[] reset = new byte[0];
            for (Player viewer : Bukkit.getOnlinePlayers()) {
                sendPlayer(viewer, reset);
            }
        }
        this.carriers.clear();
    }
}
