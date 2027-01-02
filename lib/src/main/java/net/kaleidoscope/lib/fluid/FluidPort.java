package net.kaleidoscope.lib.fluid;

/**
 * Region-local CE capability, amounts in mB. Call only on the owning region, never cache a controller.
 * A rejected or simulated operation must not change state. Exact operations never accept partial batches.
 * Callers remain responsible for protection checks and for committing the other side of a transfer.
 */
public interface FluidPort {
    int BUCKET = 1000;
    String fluid(); // empty string when empty
    int amount();
    int capacity();
    boolean insertExact(String fluid, int amount, boolean simulate);
    boolean extractExact(String fluid, int amount, boolean simulate);

    /** Valid batch size for hand-held transfers. Larger machine batches must still be exact. */
    default int serving() { return BUCKET; }

    /** Opt in to passive delivery from nearby machinery. Process vessels are not generic sinks. */
    interface Storage extends FluidPort { }
}
