package net.kaleidoscope.lib.compat;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.List;
import net.momirealms.craftengine.core.plugin.network.NetWorkUser;

/** Resolve the CE packet ABI once. 26.12.3 removed the immediate flag and changed batches to arrays. */
public final class PacketTransport {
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
}
