package ict.minesunshineone.kaleido.tundra;

import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;
import java.util.List;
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

        public static Tracked read(byte[] data) {
            if (data == null || data.length != TRACKED_BYTES || data[TRACKED_BYTES - 1] < 0 || data[TRACKED_BYTES - 1] > 1) {
                return null;
            }
            ByteBuffer input = ByteBuffer.wrap(data);
            return new Tracked(input.getInt(), new UUID(input.getLong(), input.getLong()), input.get() == 1);
        }
    }

    public static float speed(float friction) {
        return 1.1f + Math.max(1 - friction, 0) * 0.5f;
    }

    public static double numbAngle(long nanoTime) {
        return nanoTime * 0.0000000022D;
    }

    public static float numbX(double angle) {
        return (float) (Math.cos(angle) * 24.0D);
    }

    public static float numbY(double angle) {
        return (float) (Math.sin(angle) * 24.0D);
    }

    /** Render-only self state. Both the packet listener and local actor must still be current. */
    public static final class SelfEffect {
        private WeakReference<Object> listener = new WeakReference<>(null);
        private WeakReference<Object> actor = new WeakReference<>(null);

        public void accept(Object from, Object current, Object local, int entityId, UUID id, byte[] payload) {
            if (from == null || from != current || local == null || payload == null) {
                return;
            }
            if (payload.length == 0) {
                this.clear();
                return;
            }
            Tracked tracked = Tracked.read(payload);
            if (tracked == null || tracked.entityId() != entityId || !tracked.identity().equals(id)) {
                return;
            }
            if (!tracked.enabled()) {
                this.clear();
                return;
            }
            this.listener = new WeakReference<>(from);
            this.actor = new WeakReference<>(local);
        }

        public boolean enabled(Object current, Object local) {
            return current != null && local != null && this.listener.get() == current && this.actor.get() == local;
        }

        private void clear() {
            this.listener.clear();
            this.actor.clear();
        }
    }

    public static float tipsyRoll(double tick) {
        return (float) (Math.sin(tick / 19.0) * 0.6 + Math.cos(tick / 13.0) * 0.3 + Math.sin(tick / 9.0) * 0.1);
    }

    public static boolean active(List<Integer> memberIds, int playerType) {
        return playerType >= 0 && memberIds != null && memberIds.size() == 1 && memberIds.getFirst() == playerType;
    }

    /** Main-thread state; an old listener cannot enable movement for a different connection. */
    public static final class Session {
        private WeakReference<Object> enabledListener;
        private boolean syntheticSnow;

        public void accept(Object listener, Object currentListener, boolean hasEntitySnapshot, List<Integer> memberIds, List<Integer> syntheticSnowIds, int playerType) {
            if (listener == null || listener != currentListener || !hasEntitySnapshot) {
                return;
            }
            this.enabledListener = active(memberIds, playerType) ? new WeakReference<>(listener) : null;
            this.syntheticSnow = this.enabledListener != null && active(syntheticSnowIds, playerType);
        }

        public boolean syntheticSnow(Object currentListener) {
            return this.syntheticSnow && this.enabled(currentListener);
        }

        public boolean enabled(Object currentListener) {
            return currentListener != null && this.enabledListener != null && this.enabledListener.get() == currentListener;
        }
    }
}
