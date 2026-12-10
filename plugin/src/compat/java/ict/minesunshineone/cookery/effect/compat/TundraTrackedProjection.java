package ict.minesunshineone.cookery.effect.compat;

import ict.minesunshineone.kaleido.tundra.TundraPredictionWire;
import io.netty.buffer.Unpooled;
import io.papermc.paper.event.player.PlayerTrackEntityEvent;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.proxy.minecraft.network.protocol.common.ClientboundCustomPayloadPacketProxy;
import net.momirealms.craftengine.proxy.minecraft.network.protocol.common.custom.DiscardedPayloadProxy;
import org.bukkit.Bukkit;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

/** Supplements local prediction with entity-specific state on the native tracking audience (1.21.1-26.3 safe). */
public final class TundraTrackedProjection implements Listener, AutoCloseable {
    private static final Object CHANNEL = createChannelId(TundraPredictionWire.NAMESPACE, TundraPredictionWire.TRACKED_CHANNEL);
    private static final MethodHandle BROADCAST = resolveBroadcast();

    private final JavaPlugin plugin;
    private final Map<UUID, LivingEntity> carriers = new ConcurrentHashMap<>();
    private volatile boolean closed;

    public TundraTrackedProjection(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    private static Object createChannelId(String namespace, String path) {
        try {
            Class<?> idClass = findClass("net.minecraft.resources.Identifier", "net.minecraft.resources.ResourceLocation");
            Method factory = idClass.getMethod("fromNamespaceAndPath", String.class, String.class);
            return factory.invoke(null, namespace, path);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot resolve Minecraft resource identifier class", error);
        }
    }

    private static MethodHandle resolveBroadcast() {
        MethodHandles.Lookup lookup = MethodHandles.publicLookup();
        for (String name : new String[]{"sendToTrackingPlayers", "broadcast"}) {
            try {
                return lookup.unreflect(ServerChunkCache.class.getMethod(name, Entity.class, Packet.class));
            } catch (NoSuchMethodException ignored) {
                // try next
            } catch (IllegalAccessException error) {
                throw new IllegalStateException("Cannot unreflect ServerChunkCache tracking broadcast method", error);
            }
        }
        throw new IllegalStateException("Cannot resolve ServerChunkCache tracking broadcast method");
    }

    private static Class<?> findClass(String... names) throws ClassNotFoundException {
        for (String name : names) {
            try {
                return Class.forName(name);
            } catch (ClassNotFoundException ignored) {
                // try next
            }
        }
        throw new ClassNotFoundException(names[0]);
    }

    public void start() {
        Bukkit.getPluginManager().registerEvents(this, this.plugin);
    }

    public void update(LivingEntity actor, boolean enabled) {
        if (this.closed || !Bukkit.isOwnedByCurrentRegion(actor)) {
            return;
        }
        if (enabled) {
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
        if (BukkitAdaptor.adapt(actor).minecraftEntity() instanceof net.minecraft.world.entity.LivingEntity nativeActor
                && nativeActor.level() instanceof ServerLevel world) {
            try {
                BROADCAST.invoke(world.getChunkSource(), nativeActor, packet(actor, enabled));
            } catch (Throwable error) {
                if (error instanceof Error err) {
                    throw err;
                }
                throw new IllegalStateException("Cannot broadcast Tundra tracked projection", error);
            }
        }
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
        actor.getScheduler().run(this.plugin, task -> syncAfterPairing(actor, viewer), null);
    }

    private boolean isCarrier(LivingEntity actor) {
        return !this.closed && this.carriers.get(actor.getUniqueId()) == actor;
    }

    private void syncAfterPairing(LivingEntity actor, Player viewer) {
        if (isCarrier(actor) && actor.getTrackedBy().contains(viewer)) {
            send(viewer, packet(actor, true));
        }
    }

    private static Packet<?> packet(LivingEntity actor, boolean enabled) {
        return payload(new TundraPredictionWire.Tracked(actor.getEntityId(), actor.getUniqueId(), enabled).encode());
    }

    private static Packet<?> payload(byte[] data) {
        if (DiscardedPayloadProxy.CONSTRUCTOR == null) {
            throw new IllegalStateException("DiscardedPayload constructor proxy unavailable");
        }
        Object discarded = DiscardedPayloadProxy.CONSTRUCTOR.newInstance(
                CHANNEL,
                DiscardedPayloadProxy.PAPER_PATCH ? data : Unpooled.wrappedBuffer(data));
        return (Packet<?>) ClientboundCustomPayloadPacketProxy.INSTANCE.newInstance(discarded);
    }

    private static void send(Player viewer, Packet<?> packet) {
        if (BukkitAdaptor.adapt(viewer).minecraftEntity() instanceof ServerPlayer nativeViewer && nativeViewer.connection != null) {
            nativeViewer.connection.send(packet);
        }
    }

    @Override
    public void close() {
        this.closed = true;
        HandlerList.unregisterAll(this);
        boolean hadCarriers = !this.carriers.isEmpty();
        this.carriers.clear();
        if (hadCarriers) {
            Packet<?> reset = payload(new byte[0]);
            for (Player viewer : Bukkit.getOnlinePlayers()) {
                send(viewer, reset);
            }
        }
    }
}
