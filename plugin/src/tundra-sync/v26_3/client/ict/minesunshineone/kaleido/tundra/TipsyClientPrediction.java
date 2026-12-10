package ict.minesunshineone.kaleido.tundra;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;

/** The source event checks the local effect, not the subject currently observed by the camera. */
public final class TipsyClientPrediction {
    private static final TrackedClientEffect STATE = new TrackedClientEffect();
    private TipsyClientPrediction() { }
    public static void receive(ClientPacketListener listener, byte[] data) { STATE.receive(listener, data); }
    public static void forget(ClientPacketListener listener, int id) { STATE.forget(listener, id); }
    public static float roll(float partialTick) {
        var player = Minecraft.getInstance().player;
        return player != null && STATE.active(player) ? TundraPredictionWire.tipsyRoll(player.tickCount + (double) partialTick) : 0;
    }
}
