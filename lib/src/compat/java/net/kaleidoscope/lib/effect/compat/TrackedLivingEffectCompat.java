package net.kaleidoscope.lib.effect.compat;

import io.netty.buffer.Unpooled;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.proxy.minecraft.network.protocol.common.ClientboundCustomPayloadPacketProxy;
import net.momirealms.craftengine.proxy.minecraft.network.protocol.common.custom.DiscardedPayloadProxy;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

/**
 * Multi-version (1.21.1-26.3) native custom-payload sender for {@link net.kaleidoscope.lib.effect.TrackedLivingEffect}.
 * Handles ServerChunkCache.sendToTrackingPlayers (>=1.21.9) and broadcast (1.21.1-1.21.8),
 * plus Paper 1.21.1-1.21.3 ByteBuf vs >=1.21.4 byte[] DiscardedPayload via CE proxies.
 */
public final class TrackedLivingEffectCompat {
    private static volatile MethodHandle sendTrackingHandle;

    private TrackedLivingEffectCompat() { }

    private static MethodHandle resolveSendTracking() {
        MethodHandle cached = sendTrackingHandle;
        if (cached != null) {
            return cached;
        }
        try {
            Method method;
            try {
                method = ServerChunkCache.class.getMethod("sendToTrackingPlayers", Entity.class, Packet.class);
            } catch (NoSuchMethodException legacy) {
                method = ServerChunkCache.class.getMethod("broadcast", Entity.class, Packet.class);
            }
            MethodHandle handle = MethodHandles.publicLookup().unreflect(method);
            sendTrackingHandle = handle;
            return handle;
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot resolve ServerChunkCache tracking broadcast method", error);
        }
    }

    public static void broadcast(Object channelId, LivingEntity actor, byte[] data) {
        Object raw = BukkitAdaptor.adapt(actor).minecraftEntity();
        if (!(raw instanceof net.minecraft.world.entity.LivingEntity nms)) {
            return;
        }
        if (!(nms.level() instanceof ServerLevel level)) {
            return;
        }
        Packet<?> packet = createPacket(channelId, data);
        if (nms instanceof ServerPlayer player && player.connection != null) {
            player.connection.send(packet);
        }
        try {
            resolveSendTracking().invoke(level.getChunkSource(), nms, packet);
        } catch (Throwable error) {
            throw new IllegalStateException("Cannot broadcast tracked living effect packet", error);
        }
    }

    public static void sendToPlayer(Object channelId, Player viewer, byte[] data) {
        Object raw = BukkitAdaptor.adapt(viewer).minecraftEntity();
        if (raw instanceof ServerPlayer player && player.connection != null) {
            player.connection.send(createPacket(channelId, data));
        }
    }

    private static Packet<?> createPacket(Object channelId, byte[] data) {
        if (DiscardedPayloadProxy.CONSTRUCTOR == null) {
            throw new IllegalStateException("DiscardedPayload constructor proxy unavailable");
        }
        Object payload = DiscardedPayloadProxy.CONSTRUCTOR.newInstance(
                channelId,
                DiscardedPayloadProxy.PAPER_PATCH ? data : Unpooled.wrappedBuffer(data));
        return (Packet<?>) ClientboundCustomPayloadPacketProxy.INSTANCE.newInstance(payload);
    }
}
