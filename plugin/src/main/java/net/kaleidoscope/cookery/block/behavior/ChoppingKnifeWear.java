package net.kaleidoscope.cookery.block.behavior;

import java.util.function.DoubleSupplier;

/** Survival wear for a successful use-on click; not used by dispenser cutting. */
final class ChoppingKnifeWear {
    private static final double DURABILITY_COST_PROBABILITY = 0.25;

    private ChoppingKnifeWear() {}

    static boolean shouldDamage(boolean instabuild, DoubleSupplier nextRoll) {
        return !instabuild && nextRoll.getAsDouble() < DURABILITY_COST_PROBABILITY;
    }
}
