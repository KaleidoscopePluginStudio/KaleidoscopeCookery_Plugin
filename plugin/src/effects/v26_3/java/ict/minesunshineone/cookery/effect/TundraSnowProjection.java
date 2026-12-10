package ict.minesunshineone.cookery.effect;

import ict.minesunshineone.kaleido.tundra.TundraPredictionWire;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntList;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.common.ClientboundUpdateTagsPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.tags.TagNetworkSerialization.NetworkPayload;
import net.minecraft.world.entity.EntityType;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;

/** Projects snow walking and a versioned prediction marker to one connection. Never binds server tags. */
final class TundraSnowProjection implements AutoCloseable {
    private static final Identifier SNOW_TAG = EntityTypeTags.POWDER_SNOW_WALKABLE_MOBS.location();
    static final Identifier PREDICTION = Identifier.fromNamespaceAndPath(TundraPredictionWire.NAMESPACE, TundraPredictionWire.ACTIVE_TAG);
    static final Identifier SYNTHETIC_SNOW = Identifier.fromNamespaceAndPath(TundraPredictionWire.NAMESPACE, TundraPredictionWire.SYNTHETIC_SNOW_TAG);
    private final JavaPlugin plugin;
    private final Map<UUID, Binding> active = new ConcurrentHashMap<>();
    private volatile boolean closed;

    TundraSnowProjection(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    void update(Player player, boolean wanted) {
        if (!wanted) {
            stop(player);
            return;
        }
        if (closed || !Bukkit.isOwnedByCurrentRegion(player) || !player.isOnline() || player.isDead()) return;
        var known = active.get(player.getUniqueId());
        if (!(BukkitAdaptor.adapt(player).minecraftEntity() instanceof ServerPlayer nativePlayer) || nativePlayer.connection == null) return;
        var wire = nativePlayer.connection.connection.channel;
        var server = nativePlayer.level().getServer();
        if (wire == null || !wire.isActive() || server == null || (known != null && known.player == player && known.channel == wire)) return;
        var registry = server.registries().compositeAccess().lookupOrThrow(Registries.ENTITY_TYPE);
        int playerTypeId = registry.getId(nativePlayer.getType());
        if (playerTypeId < 0) return;
        Binding binding = new Binding(player, wire, playerTypeId, snapshot(registry));
        synchronized (this) {
            if (closed) return;
            known = active.put(binding.owner, binding);
        }
        if (known != null) known.stop();
        if (!binding.submit(binding::install)) active.remove(binding.owner, binding);
    }

    void stop(Player player) {
        var binding = active.get(player.getUniqueId());
        if (binding != null && binding.player == player && active.remove(binding.owner, binding)) binding.stop();
    }

    @Override public void close() {
        Binding[] bindings;
        synchronized (this) {
            closed = true;
            bindings = active.values().toArray(Binding[]::new);
            active.clear();
        }
        for (var binding : bindings) binding.stop();
    }

    private static NetworkPayload snapshot(Registry<EntityType<?>> registry) {
        var tags = new HashMap<Identifier, IntList>();
        registry.getTags().forEach(tag -> {
            var ids = new IntArrayList(tag.size());
            tag.forEach(holder -> ids.add(registry.getId(holder.value())));
            tags.put(tag.key().location(), IntList.of(ids.toIntArray()));
        });
        return restorable(new NetworkPayload(Map.copyOf(tags)));
    }

    // Clear the two reserved projection keys even if omitted by the original authoritative snapshot.
    static NetworkPayload restorable(NetworkPayload base) {
        var empty = IntList.of();
        if (base.tags().containsKey(SNOW_TAG) && empty.equals(base.tags().get(PREDICTION))
                && empty.equals(base.tags().get(SYNTHETIC_SNOW))) return base;
        var tags = new HashMap<>(base.tags());
        tags.putIfAbsent(SNOW_TAG, empty);
        tags.put(PREDICTION, empty);
        tags.put(SYNTHETIC_SNOW, empty);
        return new NetworkPayload(Map.copyOf(tags));
    }

    static NetworkPayload addLocalPlayer(NetworkPayload base, int playerTypeId) {
        if (playerTypeId < 0) return base;
        var old = base.tags().getOrDefault(SNOW_TAG, IntList.of());
        var signal = IntList.of(playerTypeId);
        if (old.contains(playerTypeId) && signal.equals(base.tags().get(PREDICTION))) return base;
        var tags = new HashMap<>(base.tags());
        if (!old.contains(playerTypeId)) {
            var memberIds = new IntArrayList(old);
            memberIds.add(playerTypeId);
            tags.put(SNOW_TAG, IntList.of(memberIds.toIntArray()));
            tags.put(SYNTHETIC_SNOW, signal);
        }
        tags.put(PREDICTION, signal);
        return new NetworkPayload(Map.copyOf(tags));
    }

    static ClientboundUpdateTagsPacket replaceEntityTypes(ClientboundUpdateTagsPacket original, NetworkPayload replacement) {
        var old = original.tags().get(Registries.ENTITY_TYPE);
        if (old == null || old == replacement) return original;
        var registries = new HashMap<>(original.tags());
        registries.put(Registries.ENTITY_TYPE, replacement);
        return new ClientboundUpdateTagsPacket(Map.copyOf(registries));
    }

    private static ClientboundUpdateTagsPacket singleRegistry(NetworkPayload payload) {
        return new ClientboundUpdateTagsPacket(Map.of(Registries.ENTITY_TYPE, payload));
    }

    private final class Binding extends ChannelOutboundHandlerAdapter {
        private final UUID owner;
        private final Player player;
        private final Channel channel;
        private final int playerTypeId;
        private final String handlerName = "ict_tundra_" + UUID.randomUUID();
        // Handler state is confined to this connection's event loop.
        private NetworkPayload baseline;
        private boolean projected;

        Binding(Player player, Channel channel, int playerTypeId, NetworkPayload baseline) {
            this.owner = player.getUniqueId();
            this.player = player;
            this.channel = channel;
            this.playerTypeId = playerTypeId;
            this.baseline = baseline;
        }

        private boolean desired() { return !closed && active.get(owner) == this; }

        private boolean submit(Runnable work) {
            try {
                channel.eventLoop().execute(work);
                return true;
            } catch (RejectedExecutionException ignored) {
                return false; // Connection's network loop already terminated.
            }
        }

        private void install() {
            if (!desired()) return;
            if (!channel.isActive() || channel.pipeline().context("packet_handler") == null) {
                active.remove(owner, this);
                return;
            }
            try {
                channel.pipeline().addBefore("packet_handler", handlerName, this);
                var payload = addLocalPlayer(baseline, playerTypeId);
                if (payload != baseline) {
                    projected = true;
                    channel.pipeline().context(handlerName).writeAndFlush(singleRegistry(payload));
                }
            } catch (RuntimeException | LinkageError e) {
                active.remove(owner, this);
                restore();
                plugin.getLogger().warning("Cannot project Tundra snow walking to a vanilla connection: " + e);
            }
        }

        @Override public void write(ChannelHandlerContext context, Object message, ChannelPromise promise) {
            if (message instanceof ClientboundUpdateTagsPacket tags) {
                var supplied = tags.tags().get(Registries.ENTITY_TYPE);
                if (supplied != null) {
                    baseline = restorable(supplied);
                    // Keep the authoritative reload snapshot, then layer the active overlay once on this recipient.
                    if (desired()) {
                        var output = addLocalPlayer(baseline, playerTypeId);
                        projected = output != baseline;
                        message = replaceEntityTypes(tags, output);
                    } else if (projected) {
                        message = replaceEntityTypes(tags, baseline);
                        projected = false; // Retire the overlays in this authoritative snapshot instead of a duplicate.
                    }
                }
            }
            context.write(message, promise);
        }

        private void stop() { submit(this::restore); }

        private void restore() {
            var context = channel.pipeline().context(handlerName);
            if (context == null) return;
            if (projected && channel.isActive()) context.writeAndFlush(singleRegistry(baseline));
            projected = false;
            channel.pipeline().remove(this);
        }
    }
}
