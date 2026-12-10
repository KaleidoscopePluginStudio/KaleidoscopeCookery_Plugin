package net.kaleidoscope.lib.effect;

import io.papermc.paper.event.player.PlayerTrackEntityEvent;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.nio.ByteBuffer;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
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
    private static final class CompatHolder {
        static final MethodHandle SEND_PLAYER;
        static final MethodHandle BROADCAST;

        static {
            try {
                Class<?> compat = Class.forName("net.kaleidoscope.lib.effect.compat.TrackedLivingEffectCompat");
                MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                SEND_PLAYER = lookup.unreflect(compat.getMethod("sendToPlayer", Object.class, Player.class, byte[].class));
                BROADCAST = lookup.unreflect(compat.getMethod("broadcast", Object.class, LivingEntity.class, byte[].class));
            } catch (ReflectiveOperationException error) {
                throw new ExceptionInInitializerError(error);
            }
        }
    }

    private final Object channel;
    private final JavaPlugin plugin;
    private final Map<UUID, LivingEntity> carriers = new ConcurrentHashMap<>();
    private volatile boolean closed;

    public TrackedLivingEffect(JavaPlugin plugin, String channelPath) {
        this.plugin = plugin;
        this.channel = IdentifierCompat.of("ict_kaleidoscope", channelPath);
    }

    public void start() {
        Bukkit.getPluginManager().registerEvents(this, this.plugin);
    }

    public void update(LivingEntity actor, boolean active) {
        if (this.closed || !Bukkit.isOwnedByCurrentRegion(actor)) {
            return;
        }
        if (active) {
            if (this.carriers.put(actor.getUniqueId(), actor) == actor) {
                return;
            }
            if (this.closed) {
                this.carriers.remove(actor.getUniqueId(), actor);
                return;
            }
        } else if (!this.carriers.remove(actor.getUniqueId(), actor)) {
            return;
        }
        broadcast(actor, encode(actor.getEntityId(), actor.getUniqueId(), active));
    }

    public void departed(LivingEntity actor) {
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

    private boolean isCarrier(LivingEntity actor) {
        return !this.closed && this.carriers.get(actor.getUniqueId()) == actor;
    }

    private void afterPairing(LivingEntity actor, Player viewer) {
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
            CompatHolder.BROADCAST.invokeExact(this.channel, actor, payload);
        } catch (Throwable error) {
            if (error instanceof Error err) {
                throw err;
            }
            throw new IllegalStateException("Cannot broadcast tracked living effect payload", error);
        }
    }

    private void sendPlayer(Player viewer, byte[] payload) {
        try {
            CompatHolder.SEND_PLAYER.invokeExact(this.channel, viewer, payload);
        } catch (Throwable error) {
            if (error instanceof Error err) {
                throw err;
            }
            throw new IllegalStateException("Cannot send tracked living effect payload", error);
        }
    }

    @Override
    public void close() {
        this.closed = true;
        HandlerList.unregisterAll(this);
        boolean hadCarriers = !this.carriers.isEmpty();
        this.carriers.clear();
        if (hadCarriers) {
            byte[] reset = new byte[0];
            for (Player viewer : Bukkit.getOnlinePlayers()) {
                sendPlayer(viewer, reset);
            }
        }
    }
}
