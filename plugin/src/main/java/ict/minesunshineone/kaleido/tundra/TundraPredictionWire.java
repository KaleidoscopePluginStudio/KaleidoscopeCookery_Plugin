package ict.minesunshineone.kaleido.tundra;

/** Server-to-client local projection markers and tracked entity channel constants. */
public final class TundraPredictionWire {
    private TundraPredictionWire() { }

    public static final String NAMESPACE = "ict_kaleidoscope";
    public static final String ACTIVE_TAG = "tundra_prediction/v1";
    public static final String SYNTHETIC_SNOW_TAG = "tundra_prediction/synthetic_snow_v1";
    public static final String TRACKED_CHANNEL = "tundra_prediction/tracked_v1";

    public static float speed(float friction) {
        return 1.1f + Math.max(1 - friction, 0) * 0.5f;
    }
}
