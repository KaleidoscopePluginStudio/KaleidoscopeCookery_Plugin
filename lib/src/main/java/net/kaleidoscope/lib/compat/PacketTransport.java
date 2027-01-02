package net.kaleidoscope.lib.compat;

import io.netty.buffer.Unpooled;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.List;
import net.momirealms.craftengine.core.plugin.network.NetWorkUser;
import net.momirealms.craftengine.proxy.minecraft.network.protocol.common.ClientboundCustomPayloadPacketProxy;
import net.momirealms.craftengine.proxy.minecraft.network.protocol.common.custom.DiscardedPayloadProxy;

/** Resolve the CE packet ABI once. 26.12.3 removed the immediate flag and changed batches to arrays. */
public final class PacketTransport {
    private static final byte[] EMPTY = new byte[0];
    private static final MethodHandle SINGLE;
    private static final MethodHandle BATCH;

    static {
        MethodHandles.Lookup lookup = MethodHandles.publicLookup();
        try {
            MethodHandle single, batch;
            try {
                single = lookup.findVirtual(NetWorkUser.class, "sendPacket", MethodType.methodType(void.class, Object.class));
                batch = lookup.findVirtual(NetWorkUser.class, "sendPackets", MethodType.methodType(void.class, Object[].class));
                batch = MethodHandles.filterArguments(batch, 1,
                        lookup.findVirtual(List.class, "toArray", MethodType.methodType(Object[].class)));
            } catch (NoSuchMethodException legacy) {
                single = legacy(lookup, "sendPacket", Object.class);
                batch = legacy(lookup, "sendPackets", List.class);
            }
            SINGLE = single;
            BATCH = batch;
        } catch (ReflectiveOperationException incompatible) {
            throw new ExceptionInInitializerError(incompatible);
        }
    }

    private PacketTransport() { }

    private static MethodHandle legacy(MethodHandles.Lookup lookup, String name, Class<?> type) throws ReflectiveOperationException {
        var method = lookup.findVirtual(NetWorkUser.class, name, MethodType.methodType(void.class, type, boolean.class));
        return MethodHandles.insertArguments(method, 2, false);
    }

    public static void send(NetWorkUser user, Object packet) {
        try {
            SINGLE.invokeExact(user, packet);
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Throwable failure) {
            throw new IllegalStateException("Cannot send CE packet", failure);
        }
    }

    public static void sendAll(NetWorkUser user, List<?> packets) {
        if (packets.isEmpty()) return;
        if (packets.size() == 1) {
            send(user, packets.getFirst());
            return;
        }
        try {
            BATCH.invokeExact(user, packets);
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Throwable failure) {
            throw new IllegalStateException("Cannot send CE packets", failure);
        }
    }

    /**
     * Builds a native {@code ClientboundCustomPayloadPacket} across MC 1.21.1-26.3,
     * or returns {@code null} when the DiscardedPayload proxy is unavailable.
     */
    public static Object customPayloadPacket(Object channelId, byte[] bytes) {
        if (channelId == null || DiscardedPayloadProxy.CONSTRUCTOR == null) {
            return null;
        }
        byte[] data = bytes == null ? EMPTY : bytes;
        Object body = DiscardedPayloadProxy.PAPER_PATCH ? data : Unpooled.wrappedBuffer(data);
        Object payload = DiscardedPayloadProxy.CONSTRUCTOR.newInstance(channelId, body);
        return ClientboundCustomPayloadPacketProxy.INSTANCE.newInstance(payload);
    }

    /**
     * Sends a custom payload packet to a CraftEngine {@link NetWorkUser} across MC 1.21.1-26.3.
     */
    public static boolean sendCustomPayload(NetWorkUser user, Object channelId, byte[] bytes) {
        if (user == null) {
            return false;
        }
        Object packet = customPayloadPacket(channelId, bytes);
        if (packet == null) {
            return false;
        }
        send(user, packet);
        return true;
    }
}
