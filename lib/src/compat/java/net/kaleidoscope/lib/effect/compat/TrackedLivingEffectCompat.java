package net.kaleidoscope.lib.effect.compat;

import java.lang.reflect.Constructor;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.DiscardedPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

/**
 * Multi-version (1.21.1-26.3) native custom-payload sender for {@link net.kaleidoscope.lib.effect.TrackedLivingEffect}.
 */
public final class TrackedLivingEffectCompat {
    private static volatile Constructor<?> discardedCtor;

    private TrackedLivingEffectCompat() { }

    public static void broadcast(Object channelId, LivingEntity actor, byte[] data) {
        Object raw = BukkitAdaptor.adapt(actor).minecraftEntity();
        if (!(raw instanceof net.minecraft.world.entity.LivingEntity nms)) {
            return;
        }
        if (!(nms.level() instanceof ServerLevel level)) {
            return;
        }
        ClientboundCustomPayloadPacket packet = createPacket(channelId, data);
        if (nms instanceof ServerPlayer player && player.connection != null) {
            player.connection.send(packet);
        }
        level.getChunkSource().sendToTrackingPlayers(nms, packet);
    }

    public static void sendToPlayer(Object channelId, Player viewer, byte[] data) {
        Object raw = BukkitAdaptor.adapt(viewer).minecraftEntity();
        if (raw instanceof ServerPlayer player && player.connection != null) {
            player.connection.send(createPacket(channelId, data));
        }
    }

    private static ClientboundCustomPayloadPacket createPacket(Object channelId, byte[] data) {
        try {
            Constructor<?> ctor = discardedCtor;
            if (ctor == null) {
                for (Constructor<?> candidate : DiscardedPayload.class.getDeclaredConstructors()) {
                    Class<?>[] params = candidate.getParameterTypes();
                    if (params.length == 2 && params[1] == byte[].class) {
                        candidate.setAccessible(true);
                        ctor = candidate;
                        discardedCtor = candidate;
                        break;
                    }
                }
            }
            if (ctor == null) {
                throw new IllegalStateException("DiscardedPayload(id, byte[]) constructor not found");
            }
            CustomPacketPayload payload = (CustomPacketPayload) ctor.newInstance(channelId, data);
            return new ClientboundCustomPayloadPacket(payload);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot build custom payload packet", error);
        }
    }
}
