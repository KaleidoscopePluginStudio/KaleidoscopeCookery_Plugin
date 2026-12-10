package ict.minesunshineone.kaleido.tundra;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Entity;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Tracks authoritative carrier identities without mixing local and remote entity lifetimes. */
final class TrackedClientEffect {
    private final Map<Integer, UUID> remote = new HashMap<>();
    private WeakReference<ClientLevel> trackedWorld = new WeakReference<>(null);
    private WeakReference<ClientPacketListener> ownListener = new WeakReference<>(null);
    private UUID ownCarrier;
    private WeakReference<Entity> ownActor = new WeakReference<>(null);

    void receive(ClientPacketListener listener, byte[] data) {
        var mc = Minecraft.getInstance();
        if (data == null || mc.getConnection() != listener || mc.level == null) return;
        if (trackedWorld.get() != mc.level) {
            remote.clear();
            trackedWorld = new WeakReference<>(mc.level);
        }
        if (data.length == 0) {
            remote.clear();
            ownCarrier = null;
            ownListener.clear();
            ownActor.clear();
            return;
        }
        var update = TundraPredictionWire.Tracked.read(data);
        if (update == null) return;
        var own = mc.player;
        if (own != null && own.getId() == update.entityId() && own.getUUID().equals(update.identity())) {
            ownCarrier = update.enabled() ? update.identity() : null;
            ownListener = new WeakReference<>(listener);
            ownActor = new WeakReference<>(own);
        } else if (mc.level.getEntity(update.entityId()) instanceof LivingEntity actor && actor.getUUID().equals(update.identity())) {
            if (update.enabled()) remote.put(update.entityId(), update.identity());
            else remote.remove(update.entityId(), update.identity());
        }
    }

    void forget(ClientPacketListener listener, int id) {
        var mc = Minecraft.getInstance();
        if (mc.getConnection() == listener && mc.level != null && trackedWorld.get() == mc.level) remote.remove(id);
    }

    boolean active(Entity actor) { return active(actor, false); }

    boolean active(Entity actor, boolean requireExactLocalActor) {
        if (!(actor instanceof LivingEntity) || !actor.level().isClientSide()) return false;
        var mc = Minecraft.getInstance();
        if (actor.level() != mc.level) return false;
        return actor == mc.player
                ? (!requireExactLocalActor || ownActor.get() == actor) && mc.getConnection() != null && ownListener.get() == mc.getConnection() && actor.getUUID().equals(ownCarrier)
                : trackedWorld.get() == mc.level && actor.getUUID().equals(remote.get(actor.getId()));
    }
}
