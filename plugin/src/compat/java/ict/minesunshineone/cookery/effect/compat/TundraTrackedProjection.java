package ict.minesunshineone.cookery.effect.compat;

import ict.minesunshineone.kaleido.tundra.TundraPredictionWire;
import io.papermc.paper.event.player.PlayerTrackEntityEvent;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.DiscardedPayload;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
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
    private static final Constructor<DiscardedPayload> DISCARDED_CTOR = resolveDiscardedCtor();
    private static final Method BROADCAST = resolveBroadcast();

    private final JavaPlugin plugin;
    private final Map<UUID, LivingEntity> carriers = new HashMap<>();
    private boolean closed;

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

    private static Constructor<DiscardedPayload> resolveDiscardedCtor() {
        try {
            return DiscardedPayload.class.getConstructor(CHANNEL.getClass(), byte[].class);
        } catch (NoSuchMethodException error) {
            throw new IllegalStateException("Cannot resolve DiscardedPayload constructor", error);
        }
    }

    private static Method resolveBroadcast() {
        for (String name : new String[]{"sendToTrackingPlayers", "broadcast"}) {
            try {
                return ServerChunkCache.class.getMethod(name, Entity.class, Packet.class);
            } catch (NoSuchMethodException ignored) {
                // try next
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

    public synchronized void update(LivingEntity actor, boolean enabled) {
        if (this.closed || !Bukkit.isOwnedByCurrentRegion(actor)) {
            return;
        }
        if (enabled) {
            if (this.carriers.put(actor.getUniqueId(), actor) == actor) {
                return;
            }
        } else if (!this.carriers.remove(actor.getUniqueId(), actor)) {
            return;
        }
        if (BukkitAdaptor.adapt(actor).minecraftEntity() instanceof net.minecraft.world.entity.LivingEntity nativeActor
                && nativeActor.level() instanceof ServerLevel world) {
            try {
                BROADCAST.invoke(world.getChunkSource(), nativeActor, packet(actor, enabled));
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException("Cannot broadcast Tundra tracked projection", error);
            }
        }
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
        actor.getScheduler().run(this.plugin, task -> syncAfterPairing(actor, viewer), null);
    }

    private synchronized boolean isCarrier(LivingEntity actor) {
        return !this.closed && this.carriers.get(actor.getUniqueId()) == actor;
    }

    private synchronized void syncAfterPairing(LivingEntity actor, Player viewer) {
        if (isCarrier(actor) && actor.getTrackedBy().contains(viewer)) {
            send(viewer, packet(actor, true));
        }
    }

    private static ClientboundCustomPayloadPacket packet(LivingEntity actor, boolean enabled) {
        return payload(new TundraPredictionWire.Tracked(actor.getEntityId(), actor.getUniqueId(), enabled).encode());
    }

    private static ClientboundCustomPayloadPacket payload(byte[] data) {
        try {
            CustomPacketPayload discarded = DISCARDED_CTOR.newInstance(CHANNEL, data);
            return new ClientboundCustomPayloadPacket(discarded);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot create Tundra payload packet", error);
        }
    }

    private static void send(Player viewer, ClientboundCustomPayloadPacket packet) {
        if (BukkitAdaptor.adapt(viewer).minecraftEntity() instanceof ServerPlayer nativeViewer && nativeViewer.connection != null) {
            nativeViewer.connection.send(packet);
        }
    }

    @Override
    public synchronized void close() {
        this.closed = true;
        HandlerList.unregisterAll(this);
        if (!this.carriers.isEmpty()) {
            ClientboundCustomPayloadPacket reset = payload(new byte[0]);
            for (Player viewer : Bukkit.getOnlinePlayers()) {
                send(viewer, reset);
            }
        }
        this.carriers.clear();
    }
}
