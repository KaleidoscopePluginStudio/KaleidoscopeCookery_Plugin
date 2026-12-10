package ict.minesunshineone.kaleido.tundra;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;

/** Only the server-announced local player can acquire this first-person render state. */
public final class NumbClientPrediction {
    private static final TundraPredictionWire.SelfEffect STATE = new TundraPredictionWire.SelfEffect();

    private NumbClientPrediction() { }

    public static void receive(ClientPacketListener listener, byte[] payload) {
        var mc = Minecraft.getInstance();
        var actor = mc.player;
        if (actor != null && actor.level() == mc.level)
            STATE.accept(listener, mc.getConnection(), actor, actor.getId(), actor.getUUID(), payload);
    }

    public static boolean active(Minecraft mc) {
        var actor = mc.player;
        return actor != null && actor.level() == mc.level && STATE.enabled(mc.getConnection(), actor);
    }
}
