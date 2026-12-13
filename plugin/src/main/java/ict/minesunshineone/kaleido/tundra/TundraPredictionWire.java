package ict.minesunshineone.kaleido.tundra;

import java.nio.ByteBuffer;
import java.util.UUID;

/** Server-to-client local projection markers and tracked entity transitions. */
public final class TundraPredictionWire {
    private TundraPredictionWire() { }

    public static final String NAMESPACE = "ict_kaleidoscope";
    public static final String ACTIVE_TAG = "tundra_prediction/v1";
    public static final String SYNTHETIC_SNOW_TAG = "tundra_prediction/synthetic_snow_v1";
    public static final String TRACKED_CHANNEL = "tundra_prediction/tracked_v1";
    public static final int TRACKED_BYTES = Integer.BYTES + 2 * Long.BYTES + 1;

    public record Tracked(int entityId, UUID identity, boolean enabled) {
        public byte[] encode() {
            return ByteBuffer.allocate(TRACKED_BYTES)
                    .putInt(this.entityId)
                    .putLong(this.identity.getMostSignificantBits())
                    .putLong(this.identity.getLeastSignificantBits())
                    .put((byte) (this.enabled ? 1 : 0))
                    .array();
        }
    }

    public static float speed(float friction) {
        return 1.1f + Math.max(1 - friction, 0) * 0.5f;
    }
}
