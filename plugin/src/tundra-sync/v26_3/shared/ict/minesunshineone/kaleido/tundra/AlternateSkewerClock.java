package ict.minesunshineone.kaleido.tundra;

/** Owner-clock transition. A server-issued marker can correct one use, not a later use of a stale stack. */
public final class AlternateSkewerClock {
    public static final int DEFAULT_TICKS=100, ALTERNATE_TICKS=90;
    private static final int OFFSET=DEFAULT_TICKS-ALTERNATE_TICKS;
    private String lastMarker;
    private boolean adjusted;

    public int reconcile(String alternateMarker,int vanillaDuration,int remaining) {
        if(adjusted) {
            if(vanillaDuration==DEFAULT_TICKS && lastMarker.equals(alternateMarker)) return remaining;
            adjusted=false;
            // The native tick is still running, but it no longer holds our confirmed use.
            if(remaining>0) remaining+=OFFSET;
        }
        // A very late or stale update must never produce a second correction or replay use completion.
        if(alternateMarker==null || alternateMarker.equals(lastMarker) || vanillaDuration!=DEFAULT_TICKS ||
                remaining<=OFFSET || remaining>DEFAULT_TICKS) return remaining;
        lastMarker=alternateMarker;
        adjusted=true;
        return remaining-OFFSET;
    }
    public boolean adjusted(){return adjusted;}
    public void stopped(){adjusted=false;}
}
