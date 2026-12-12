package ict.minesunshineone.cookery.effect.compat;

import ict.minesunshineone.kaleido.tundra.TundraPredictionWire;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntList;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.common.ClientboundUpdateTagsPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.tags.TagNetworkSerialization.NetworkPayload;
import net.minecraft.world.entity.EntityType;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.core.util.VersionHelper;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/** Projects snow walking and a versioned prediction marker to one 26.1+ connection. Never binds server tags. */
public final class TundraSnowProjection implements AutoCloseable {
    private static final Identifier SNOW_TAG = EntityTypeTags.POWDER_SNOW_WALKABLE_MOBS.location();
    public static final Identifier PREDICTION = Identifier.fromNamespaceAndPath(TundraPredictionWire.NAMESPACE, TundraPredictionWire.ACTIVE_TAG);
    public static final Identifier SYNTHETIC_SNOW = Identifier.fromNamespaceAndPath(TundraPredictionWire.NAMESPACE, TundraPredictionWire.SYNTHETIC_SNOW_TAG);
    private static final MethodHandle PACKET_TAGS = resolvePacketTags();
    private static final MethodHandle PAYLOAD_TAGS = resolvePayloadTags();
    private static final MethodHandle PAYLOAD_CTOR = resolvePayloadCtor();

    private final JavaPlugin plugin;
    private final Map<UUID, Binding> active = new ConcurrentHashMap<>();
    private volatile boolean closed;

    public TundraSnowProjection(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    public void update(Player player, boolean wanted) {
        if (!VersionHelper.isOrAbove26_1) {
            return;
        }
        if (!wanted) {
            stop(player);
            return;
        }
        if (this.closed || !Bukkit.isOwnedByCurrentRegion(player) || !player.isOnline() || player.isDead()) {
            return;
        }
        Binding known = this.active.get(player.getUniqueId());
        if (!(BukkitAdaptor.adapt(player).minecraftEntity() instanceof ServerPlayer nativePlayer) || nativePlayer.connection == null) {
            return;
        }
        Channel wire = nativePlayer.connection.connection.channel;
        MinecraftServer server = ((net.minecraft.world.entity.Entity) nativePlayer).level().getServer();
        if (wire == null || !wire.isActive() || server == null || (known != null && known.player == player && known.channel == wire)) {
            return;
        }
        Registry<EntityType<?>> registry = server.registries().compositeAccess().lookupOrThrow(Registries.ENTITY_TYPE);
        int playerTypeId = registry.getId(nativePlayer.getType());
        if (playerTypeId < 0) {
            return;
        }
        Binding binding = new Binding(player, wire, playerTypeId, snapshot(registry));
        synchronized (this) {
            if (this.closed) {
                return;
            }
            known = this.active.put(binding.owner, binding);
        }
        if (known != null) {
            known.stop();
        }
        if (!binding.submit(binding::install)) {
            this.active.remove(binding.owner, binding);
        }
    }

    public void stop(Player player) {
        Binding binding = this.active.get(player.getUniqueId());
        if (binding != null && binding.player == player && this.active.remove(binding.owner, binding)) {
            binding.stop();
        }
    }

    @Override
    public void close() {
        Binding[] bindings;
        synchronized (this) {
            this.closed = true;
            bindings = this.active.values().toArray(Binding[]::new);
            this.active.clear();
        }
        for (Binding binding : bindings) {
            binding.stop();
        }
    }

    private static MethodHandle resolvePacketTags() {
        MethodHandles.Lookup lookup = MethodHandles.publicLookup();
        for (String name : new String[]{"tags", "getTags"}) {
            try {
                return lookup.unreflect(ClientboundUpdateTagsPacket.class.getMethod(name));
            } catch (NoSuchMethodException ignored) {
                // Try next candidate
            } catch (IllegalAccessException error) {
                throw new ExceptionInInitializerError(error);
            }
        }
        throw new ExceptionInInitializerError("Cannot locate ClientboundUpdateTagsPacket.tags/getTags");
    }

    private static MethodHandle resolvePayloadTags() {
        try {
            return MethodHandles.publicLookup().unreflect(NetworkPayload.class.getMethod("tags"));
        } catch (NoSuchMethodException legacyField) {
            try {
                Field field = NetworkPayload.class.getDeclaredField("tags");
                field.setAccessible(true);
                return MethodHandles.lookup().unreflectGetter(field);
            } catch (ReflectiveOperationException error) {
                throw new ExceptionInInitializerError(error);
            }
        } catch (IllegalAccessException error) {
            throw new ExceptionInInitializerError(error);
        }
    }

    private static MethodHandle resolvePayloadCtor() {
        try {
            Constructor<NetworkPayload> ctor = NetworkPayload.class.getDeclaredConstructor(Map.class);
            ctor.setAccessible(true);
            return MethodHandles.lookup().unreflectConstructor(ctor);
        } catch (ReflectiveOperationException error) {
            throw new ExceptionInInitializerError(error);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<net.minecraft.resources.ResourceKey<? extends Registry<?>>, NetworkPayload> packetTags(
            ClientboundUpdateTagsPacket packet) {
        try {
            return (Map<net.minecraft.resources.ResourceKey<? extends Registry<?>>, NetworkPayload>) PACKET_TAGS.invoke(packet);
        } catch (Throwable error) {
            if (error instanceof Error err) {
                throw err;
            }
            throw new IllegalStateException("Cannot read ClientboundUpdateTagsPacket tags", error);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<Identifier, IntList> payloadTags(NetworkPayload payload) {
        try {
            return (Map<Identifier, IntList>) PAYLOAD_TAGS.invoke(payload);
        } catch (Throwable error) {
            if (error instanceof Error err) {
                throw err;
            }
            throw new IllegalStateException("Cannot read NetworkPayload tags", error);
        }
    }

    private static NetworkPayload newPayload(Map<Identifier, IntList> tags) {
        try {
            return (NetworkPayload) PAYLOAD_CTOR.invoke(tags);
        } catch (Throwable error) {
            if (error instanceof Error err) {
                throw err;
            }
            throw new IllegalStateException("Cannot construct NetworkPayload", error);
        }
    }

    private static NetworkPayload snapshot(Registry<EntityType<?>> registry) {
        Map<Identifier, IntList> tags = new HashMap<>();
        registry.getTags().forEach(tag -> {
            IntArrayList ids = new IntArrayList(tag.size());
            tag.forEach(holder -> ids.add(registry.getId(holder.value())));
            tags.put(tag.key().location(), IntList.of(ids.toIntArray()));
        });
        return restorable(newPayload(Map.copyOf(tags)));
    }

    public static NetworkPayload restorable(NetworkPayload base) {
        IntList empty = IntList.of();
        Map<Identifier, IntList> current = payloadTags(base);
        if (current.containsKey(SNOW_TAG) && empty.equals(current.get(PREDICTION))
                && empty.equals(current.get(SYNTHETIC_SNOW))) {
            return base;
        }
        Map<Identifier, IntList> tags = new HashMap<>(current);
        tags.putIfAbsent(SNOW_TAG, empty);
        tags.put(PREDICTION, empty);
        tags.put(SYNTHETIC_SNOW, empty);
        return newPayload(Map.copyOf(tags));
    }

    public static NetworkPayload addLocalPlayer(NetworkPayload base, int playerTypeId) {
        if (playerTypeId < 0) {
            return base;
        }
        Map<Identifier, IntList> current = payloadTags(base);
        IntList old = current.getOrDefault(SNOW_TAG, IntList.of());
        IntList signal = IntList.of(playerTypeId);
        if (old.contains(playerTypeId) && signal.equals(current.get(PREDICTION))) {
            return base;
        }
        Map<Identifier, IntList> tags = new HashMap<>(current);
        if (!old.contains(playerTypeId)) {
            IntArrayList memberIds = new IntArrayList(old);
            memberIds.add(playerTypeId);
            tags.put(SNOW_TAG, IntList.of(memberIds.toIntArray()));
            tags.put(SYNTHETIC_SNOW, signal);
        }
        tags.put(PREDICTION, signal);
        return newPayload(Map.copyOf(tags));
    }

    public static ClientboundUpdateTagsPacket replaceEntityTypes(ClientboundUpdateTagsPacket original, NetworkPayload replacement) {
        Map<net.minecraft.resources.ResourceKey<? extends Registry<?>>, NetworkPayload> current = packetTags(original);
        NetworkPayload old = current.get(Registries.ENTITY_TYPE);
        if (old == null || old == replacement) {
            return original;
        }
        Map<net.minecraft.resources.ResourceKey<? extends Registry<?>>, NetworkPayload> registries = new HashMap<>(current);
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
        private final String handlerName = "kaleido_tundra_" + UUID.randomUUID();
        private NetworkPayload baseline;
        private boolean projected;

        Binding(Player player, Channel channel, int playerTypeId, NetworkPayload baseline) {
            this.owner = player.getUniqueId();
            this.player = player;
            this.channel = channel;
            this.playerTypeId = playerTypeId;
            this.baseline = baseline;
        }

        private boolean desired() {
            return !TundraSnowProjection.this.closed && TundraSnowProjection.this.active.get(this.owner) == this;
        }

        private boolean submit(Runnable work) {
            try {
                this.channel.eventLoop().execute(work);
                return true;
            } catch (RejectedExecutionException ignored) {
                return false;
            }
        }

        private void install() {
            if (!desired()) {
                return;
            }
            if (!this.channel.isActive() || this.channel.pipeline().context("packet_handler") == null) {
                TundraSnowProjection.this.active.remove(this.owner, this);
                return;
            }
            try {
                this.channel.pipeline().addBefore("packet_handler", this.handlerName, this);
                NetworkPayload payload = addLocalPlayer(this.baseline, this.playerTypeId);
                if (payload != this.baseline) {
                    this.projected = true;
                    this.channel.pipeline().context(this.handlerName).writeAndFlush(singleRegistry(payload));
                }
            } catch (RuntimeException | LinkageError error) {
                TundraSnowProjection.this.active.remove(this.owner, this);
                restore();
                TundraSnowProjection.this.plugin.getLogger().warning("Cannot project Tundra snow walking to a vanilla connection: " + error);
            }
        }

        @Override
        public void write(ChannelHandlerContext context, Object message, ChannelPromise promise) {
            if (message instanceof ClientboundUpdateTagsPacket tags) {
                NetworkPayload supplied = packetTags(tags).get(Registries.ENTITY_TYPE);
                if (supplied != null) {
                    this.baseline = restorable(supplied);
                    if (desired()) {
                        NetworkPayload output = addLocalPlayer(this.baseline, this.playerTypeId);
                        this.projected = output != this.baseline;
                        message = replaceEntityTypes(tags, output);
                    } else if (this.projected) {
                        message = replaceEntityTypes(tags, this.baseline);
                        this.projected = false;
                    }
                }
            }
            context.write(message, promise);
        }

        private void stop() {
            submit(this::restore);
        }

        private void restore() {
            ChannelHandlerContext context = this.channel.pipeline().context(this.handlerName);
            if (context == null) {
                return;
            }
            if (this.projected && this.channel.isActive()) {
                context.writeAndFlush(singleRegistry(this.baseline));
            }
            this.projected = false;
            this.channel.pipeline().remove(this);
        }
    }
}
