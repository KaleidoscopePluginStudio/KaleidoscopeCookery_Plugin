package net.kaleidoscope.lib.compat;

import net.momirealms.craftengine.core.util.MiscUtils;
import net.momirealms.craftengine.core.util.VersionHelper;
import net.momirealms.craftengine.proxy.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacketProxy;
import net.momirealms.craftengine.proxy.minecraft.network.protocol.game.ClientboundTeleportEntityPacketProxy;
import net.momirealms.craftengine.proxy.minecraft.world.entity.PositionMoveRotationProxy;
import net.momirealms.craftengine.proxy.minecraft.world.entity.PositionPathProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.Vec3Proxy;

/**
 * Cross-version entity position sync packet builder covering MC 1.21.1 through 26.4.
 */
public final class EntityPositionPackets {
    private EntityPositionPackets() { }

    public static Object sync(int entityId, double x, double y, double z) {
        return sync(entityId, x, y, z, 0.0f, 0.0f, false);
    }

    public static Object sync(int entityId, double x, double y, double z, float yaw, float pitch, boolean onGround) {
        if (VersionHelper.isOrAbove26_3) {
            Object path = PositionPathProxy.INSTANCE.of(Vec3Proxy.INSTANCE.newInstance(x, y, z));
            if (VersionHelper.version >= 260400) {
                return ClientboundEntityPositionSyncPacketProxy.INSTANCE.newInstance(entityId, path, yaw, pitch, yaw, onGround);
            }
            return ClientboundEntityPositionSyncPacketProxy.INSTANCE.newInstance(entityId, path, yaw, pitch, onGround);
        }
        if (VersionHelper.isOrAbove1_21_2) {
            Object position = Vec3Proxy.INSTANCE.newInstance(x, y, z);
            Object values = PositionMoveRotationProxy.INSTANCE.newInstance(position, Vec3Proxy.ZERO, yaw, pitch);
            return ClientboundEntityPositionSyncPacketProxy.INSTANCE.newInstance(entityId, values, onGround);
        }
        Object packet = ClientboundTeleportEntityPacketProxy.UNSAFE_CONSTRUCTOR.newInstance();
        ClientboundTeleportEntityPacketProxy.INSTANCE.setId(packet, entityId);
        ClientboundTeleportEntityPacketProxy.INSTANCE.setX(packet, x);
        ClientboundTeleportEntityPacketProxy.INSTANCE.setY(packet, y);
        ClientboundTeleportEntityPacketProxy.INSTANCE.setZ(packet, z);
        ClientboundTeleportEntityPacketProxy.INSTANCE.setYRot(packet, MiscUtils.packDegrees(yaw));
        ClientboundTeleportEntityPacketProxy.INSTANCE.setXRot(packet, MiscUtils.packDegrees(pitch));
        ClientboundTeleportEntityPacketProxy.INSTANCE.setOnGround(packet, onGround);
        return packet;
    }
}
