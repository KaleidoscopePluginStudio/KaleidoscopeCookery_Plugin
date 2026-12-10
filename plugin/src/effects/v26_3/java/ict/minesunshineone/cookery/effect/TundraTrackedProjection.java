package ict.minesunshineone.cookery.effect;

import ict.minesunshineone.kaleido.tundra.TundraPredictionWire;
import io.papermc.paper.event.player.PlayerTrackEntityEvent;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.DiscardedPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import org.bukkit.Bukkit;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Supplements local prediction with entity-specific state on the native tracking audience. */
final class TundraTrackedProjection implements Listener, AutoCloseable {
    private static final Identifier CHANNEL = Identifier.fromNamespaceAndPath(TundraPredictionWire.NAMESPACE, TundraPredictionWire.TRACKED_CHANNEL);
    private final JavaPlugin plugin;
    private final Map<UUID, LivingEntity> carriers = new HashMap<>();
    private boolean closed;

    TundraTrackedProjection(JavaPlugin plugin) { this.plugin = plugin; }

    void start() { Bukkit.getPluginManager().registerEvents(this, plugin); }

    synchronized void update(LivingEntity actor, boolean enabled) {
        if (closed || !Bukkit.isOwnedByCurrentRegion(actor)) return;
        if (enabled) {
            if (carriers.put(actor.getUniqueId(), actor) == actor) return;
        } else if (!carriers.remove(actor.getUniqueId(), actor)) return;
        if (BukkitAdaptor.adapt(actor).minecraftEntity() instanceof net.minecraft.world.entity.LivingEntity nativeActor
                && nativeActor.level() instanceof ServerLevel world) {
            world.getChunkSource().sendToTrackingPlayers(nativeActor, packet(actor, enabled));
        }
    }

    synchronized void departed(LivingEntity actor) {
        // Client drops the tracked entity on deserialization of the native remove/level change.
        carriers.remove(actor.getUniqueId(), actor);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void tracking(PlayerTrackEntityEvent event) {
        if (!(event.getEntity() instanceof LivingEntity actor) || !isCarrier(actor)) return;
        var viewer = event.getPlayer();
        // Paper fires before the add-entity bundle. Serialize only after pairing has actually happened;
        // use the current effect and tracking set, not the event's potentially cancelled or retired relationship.
        actor.getScheduler().run(plugin, task -> syncAfterPairing(actor, viewer), null);
    }

    private synchronized boolean isCarrier(LivingEntity actor) {
        return !closed && carriers.get(actor.getUniqueId()) == actor;
    }

    private synchronized void syncAfterPairing(LivingEntity actor, Player viewer) {
        if (isCarrier(actor) && actor.getTrackedBy().contains(viewer)) send(viewer, packet(actor, true));
    }

    private static ClientboundCustomPayloadPacket packet(LivingEntity actor, boolean enabled) {
        return payload(new TundraPredictionWire.Tracked(actor.getEntityId(), actor.getUniqueId(), enabled).encode());
    }

    private static ClientboundCustomPayloadPacket payload(byte[] data) {
        // Unmodified clients ignore this opaque unknown payload; no client messages are required.
        return new ClientboundCustomPayloadPacket(new DiscardedPayload(CHANNEL, data));
    }

    private static void send(Player viewer, ClientboundCustomPayloadPacket packet) {
        if (BukkitAdaptor.adapt(viewer).minecraftEntity() instanceof ServerPlayer nativeViewer && nativeViewer.connection != null)
            nativeViewer.connection.send(packet);
    }

    @Override public synchronized void close() {
        closed = true;
        HandlerList.unregisterAll(this);
        if (!carriers.isEmpty()) {
            var reset = payload(new byte[0]);
            for (Player viewer : Bukkit.getOnlinePlayers()) send(viewer, reset);
        }
        carriers.clear();
    }
}
