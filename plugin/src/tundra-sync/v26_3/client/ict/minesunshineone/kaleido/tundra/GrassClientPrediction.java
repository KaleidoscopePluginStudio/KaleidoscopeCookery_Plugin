package ict.minesunshineone.kaleido.tundra;

import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.Entity;

/** Uses the owning server region's CE-aware plant match and never removes the native client entity. */
public final class GrassClientPrediction {
    private static final TrackedClientEffect STATE = new TrackedClientEffect();
    private GrassClientPrediction() { }
    public static void receive(ClientPacketListener listener, byte[] data) { STATE.receive(listener, data); }
    public static void forget(ClientPacketListener listener, int id) { STATE.forget(listener, id); }
    public static boolean hidden(Entity actor) {
        return actor instanceof AbstractClientPlayer player && player.isAlive() && player.isShiftKeyDown() && STATE.active(actor, true);
    }
}
